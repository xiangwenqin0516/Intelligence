#!/usr/bin/env python3
# -*- coding: utf-8 -*-
r"""Logical backup for the Treasure Box MySQL database (dev_db).

Why not mysqldump
-----------------
The NAS account is a non-root UGOS account with a ``nologin`` shell and the
OpenCLI gateway has no exec/ssh channel; the local Windows box has no mysql
client either.  The ``dev`` MySQL account does have ALL PRIVILEGES on
``dev_db`` and is reachable over TCP from this machine, so this script reads
the schema + rows through pymysql and writes a mysqldump-equivalent plain SQL
dump: DROP TABLE + CREATE TABLE + batched INSERTs, wrapped in a consistent
InnoDB snapshot.

Output: ``D:\data\db_backup\<db>_<YYYYMMDD-HHMMSS>.sql.gz`` by default
(gzip; ``--no-gzip`` writes plain .sql; ``--out`` overrides the directory).
The dump contains user data and vault ciphertext, so keep it out of git.

Usage
-----
    python deploy/db-backup.py
    python deploy/db-backup.py --keep-days 10          # 每日定时任务用：保留最近 10 天
    python deploy/db-backup.py --out D:/backups --keep 14
    python deploy/db-backup.py --no-gzip --tag manual
"""

import argparse
import gzip
import hashlib
import io
import math
import os
import re
import sys
from datetime import date, datetime, time, timedelta
from decimal import Decimal
from time import perf_counter

import pymysql

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_ENV = os.path.join(HERE, ".env")
# 备份落地目录（仓库外，避免混进 git；可用 --out 覆盖）
DEFAULT_OUT = r"D:\data\db_backup"
HEADER_MARK = "-- Treasure Box SQL dump v1"
FOOTER_MARK = "-- Dump completed"
ROWS_PER_INSERT = 50
MAX_INSERT_BYTES = 512 * 1024


# --------------------------------------------------------------------------
# .env / connection helpers (also imported by db-restore.py)
# --------------------------------------------------------------------------
def read_env(path):
    """Parse KEY=VALUE lines; values are returned verbatim (quotes stripped)."""
    vals = {}
    with open(path, "r", encoding="utf-8-sig") as fh:
        for line in fh:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            v = v.strip()
            if len(v) >= 2 and v[0] == v[-1] and v[0] in "\"'":
                v = v[1:-1]
            vals[k.strip()] = v
    return vals


def db_settings(env):
    """DB connection settings from deploy/.env; password is never echoed."""
    missing = [k for k in ("DB_HOST", "DB_PORT", "DB_NAME", "DB_USER", "DB_PASSWORD") if not env.get(k)]
    if missing:
        raise SystemExit("missing in .env: " + ", ".join(missing))
    return {
        "host": env["DB_HOST"],
        "port": int(env["DB_PORT"]),
        "user": env["DB_USER"],
        "password": env["DB_PASSWORD"],
        "database": env["DB_NAME"],
    }


def connect(settings):
    return pymysql.connect(
        host=settings["host"], port=settings["port"], user=settings["user"],
        password=settings["password"], database=settings["database"],
        charset="utf8mb4", connect_timeout=15, autocommit=False,
    )


# --------------------------------------------------------------------------
# SQL literal encoding
# --------------------------------------------------------------------------
_ESC = {
    "\\": "\\\\",
    "\0": "\\0",
    "\n": "\\n",
    "\r": "\\r",
    "\x1a": "\\Z",
    "'": "\\'",
    '"': '\\"',
}


def _esc_string(s):
    return "".join(_ESC.get(ch, ch) for ch in s)


def _fmt_timedelta(td):
    neg = td.total_seconds() < 0
    if neg:
        td = -td
    total = td.days * 86400 + td.seconds
    h, rem = divmod(total, 3600)
    m, s = divmod(rem, 60)
    out = "%02d:%02d:%02d" % (h, m, s)
    if td.microseconds:
        out += ".%06d" % td.microseconds
    return ("-" + out) if neg else out


def sql_literal(v):
    """Encode one Python value (as returned by pymysql) as a MySQL literal."""
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "1" if v else "0"
    if isinstance(v, int):
        return str(v)
    if isinstance(v, float):
        if math.isnan(v) or math.isinf(v):
            raise ValueError("NaN/Inf float cannot be dumped")
        return repr(v)
    if isinstance(v, Decimal):
        return str(v)
    if isinstance(v, datetime):
        fmt = "%Y-%m-%d %H:%M:%S.%f" if v.microsecond else "%Y-%m-%d %H:%M:%S"
        return "'" + v.strftime(fmt) + "'"
    if isinstance(v, date):
        return "'" + v.isoformat() + "'"
    if isinstance(v, (time, timedelta)):
        return "'" + _fmt_timedelta(v) + "'" if isinstance(v, timedelta) else "'" + v.isoformat() + "'"
    if isinstance(v, (bytes, bytearray)):  # BIT / BINARY / BLOB
        b = bytes(v)
        return "X'" + b.hex().upper() + "'" if b else "X''"
    if isinstance(v, str):
        return "'" + _esc_string(v) + "'"
    raise TypeError("unsupported value type: %r" % type(v))


# --------------------------------------------------------------------------
# dump
# --------------------------------------------------------------------------
def _open_out(path, gz):
    if gz:
        raw = open(path, "wb")
        gzf = gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=6, mtime=0)
        return _GzWriter(raw, gzf)
    return _PlainWriter(open(path, "w", encoding="utf-8", newline="\n"))


class _PlainWriter(object):
    def __init__(self, fh):
        self.fh = fh

    def write(self, s):
        self.fh.write(s)

    def close(self):
        self.fh.close()


class _GzWriter(object):
    def __init__(self, raw, gz):
        self.raw = raw
        self.gz = gz
        self.txt = io.TextIOWrapper(gz, encoding="utf-8", newline="\n")

    def write(self, s):
        self.txt.write(s)

    def close(self):
        self.txt.flush()
        self.txt.detach()
        self.gz.close()
        self.raw.close()


def dump_database(env_path=DEFAULT_ENV, out_dir=DEFAULT_OUT, gz=True, tag=None,
                  keep=0, keep_days=0, on_log=print):
    """Dump the whole database to a SQL file.  Returns a summary dict."""
    t0 = perf_counter()
    env = read_env(env_path)
    st = db_settings(env)
    db = st["database"]
    out_dir = os.path.abspath(out_dir)
    os.makedirs(out_dir, exist_ok=True)
    ts = datetime.now()
    stem = db + ("_" + tag if tag else "") + "_" + ts.strftime("%Y%m%d-%H%M%S")
    path = os.path.join(out_dir, stem + (".sql.gz" if gz else ".sql"))

    conn = connect(st)
    try:
        cur = conn.cursor()
        cur.execute("SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ")
        cur.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT")
        cur.execute("SELECT VERSION(), @@hostname, @@session.time_zone")
        version, hostname, tz = cur.fetchone()
        cur.execute("SHOW FULL TABLES WHERE Table_type = 'BASE TABLE'")
        tables = sorted(r[0] for r in cur.fetchall())
        cur.execute("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=%s AND table_type='VIEW'", (db,))
        n_views = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=%s", (db,))
        n_triggers = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=%s", (db,))
        n_routines = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM information_schema.events WHERE event_schema=%s", (db,))
        n_events = cur.fetchone()[0]

        w = _open_out(path, gz)
        row_counts = {}
        total_rows = 0
        try:
            w.write(HEADER_MARK + "\n")
            w.write("-- Generated: %s\n" % ts.isoformat(timespec="seconds"))
            w.write("-- Server: version=%s host=%s port=%s db=%s user=%s\n"
                    % (version, hostname, st["port"], db, st["user"]))
            w.write("-- Session time_zone: %s\n" % tz)
            w.write("-- Tables: %d\n" % len(tables))
            w.write("-- NOT dumped: views=%d triggers=%d routines=%d events=%d\n"
                    % (n_views, n_triggers, n_routines, n_events))
            w.write("SET NAMES utf8mb4;\n")
            w.write("SET time_zone = '%s';\n" % tz.replace("'", "''"))
            w.write("SET FOREIGN_KEY_CHECKS = 0;\n")
            w.write("SET UNIQUE_CHECKS = 0;\n")
            w.write("SET SQL_MODE = 'NO_AUTO_VALUE_ON_ZERO';\n")
            w.write("\n")

            for t in tables:
                cur.execute("SHOW CREATE TABLE `%s`" % t)
                ddl = cur.fetchone()[1]
                w.write("-- TABLE: %s\n" % t)
                w.write("DROP TABLE IF EXISTS `%s`;\n" % t)
                w.write(ddl + ";\n")

                cur.execute("SELECT * FROM `%s`" % t)
                cols = [d[0] for d in cur.description]
                col_sql = ",".join("`%s`" % c for c in cols)
                n = 0
                batch, batch_bytes = [], 0

                def flush():
                    nonlocal batch, batch_bytes
                    if not batch:
                        return
                    w.write("INSERT INTO `%s` (%s) VALUES %s;\n" % (t, col_sql, ",".join(batch)))
                    batch, batch_bytes = [], 0

                while True:
                    rows = cur.fetchmany(200)
                    if not rows:
                        break
                    for row in rows:
                        lit = "(" + ",".join(sql_literal(v) for v in row) + ")"
                        batch.append(lit)
                        batch_bytes += len(lit)
                        n += 1
                        if len(batch) >= ROWS_PER_INSERT or batch_bytes >= MAX_INSERT_BYTES:
                            flush()
                flush()
                row_counts[t] = n
                total_rows += n

            w.write("\n")
            w.write("-- DUMP-META: db=%s tables=%d rows=%d time_zone=%s\n"
                    % (db, len(tables), total_rows, tz))
            w.write("-- DUMP-ROWCOUNTS: %s\n"
                    % ",".join("%s=%d" % (k, row_counts[k]) for k in sorted(row_counts)))
            if n_views or n_triggers or n_routines or n_events:
                w.write("-- WARNING: views/triggers/routines/events were NOT included\n")
            w.write("%s on %s (db-backup.py)\n" % (FOOTER_MARK, datetime.now().isoformat(timespec="seconds")))
        finally:
            w.close()
        conn.rollback()
    finally:
        conn.close()

    size = os.path.getsize(path)
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    pruned = []
    if keep and keep > 0:
        pat = re.compile(r"^" + re.escape(db) + r"_.*\.sql(\.gz)?$")
        old = sorted((f for f in os.listdir(out_dir) if pat.match(f)), reverse=True)
        for f in old[keep:]:
            os.remove(os.path.join(out_dir, f))
            pruned.append(f)
    pruned_by_age = []
    if keep_days and keep_days > 0:
        # 只按「自动备份」的文件名时间戳计算保留期；带 tag（manual / prerestore）的不动
        auto_pat = re.compile(r"^" + re.escape(db) + r"_(\d{8}-\d{6})\.sql(?:\.gz)?$")
        cutoff = ts - timedelta(days=keep_days)
        for f in sorted(os.listdir(out_dir)):
            m = auto_pat.match(f)
            if not m:
                continue
            try:
                fts = datetime.strptime(m.group(1), "%Y%m%d-%H%M%S")
            except ValueError:
                continue
            if fts < cutoff:
                os.remove(os.path.join(out_dir, f))
                pruned_by_age.append(f)

    summary = {
        "path": path, "bytes": size, "sha256": h.hexdigest(), "db": db,
        "tables": len(tables), "rows": total_rows, "row_counts": row_counts,
        "not_dumped": {"views": n_views, "triggers": n_triggers,
                       "routines": n_routines, "events": n_events},
        "pruned": pruned, "pruned_by_age": pruned_by_age,
        "seconds": round(perf_counter() - t0, 2),
    }
    if on_log:
        on_log("backup OK: %s" % path)
        on_log("  db=%s tables=%d rows=%d size=%d bytes sha256=%s"
               % (db, len(tables), total_rows, size, h.hexdigest()[:16] + "…"))
        if n_views or n_triggers or n_routines or n_events:
            on_log("  WARNING: views=%d triggers=%d routines=%d events=%d NOT included"
                   % (n_views, n_triggers, n_routines, n_events))
        if pruned:
            on_log("  pruned %d old backup(s): %s" % (len(pruned), ", ".join(pruned)))
        if pruned_by_age:
            on_log("  pruned %d backup(s) older than %d day(s): %s"
                   % (len(pruned_by_age), keep_days, ", ".join(pruned_by_age)))
        on_log("  %.2fs" % summary["seconds"])
    return summary


def main():
    ap = argparse.ArgumentParser(description="Logical backup of the Treasure Box MySQL database")
    ap.add_argument("--env", default=DEFAULT_ENV, help="path to deploy/.env (default: next to this script)")
    ap.add_argument("--out", default=DEFAULT_OUT, help="backup directory (default: D:\\data\\db_backup)")
    ap.add_argument("--no-gzip", action="store_true", help="write plain .sql instead of .sql.gz")
    ap.add_argument("--tag", default=None, help="optional tag in the file name, e.g. manual / prerestore")
    ap.add_argument("--keep", type=int, default=0, help="keep only the newest N backups (0 = keep all)")
    ap.add_argument("--keep-days", type=int, default=0, metavar="DAYS",
                    help="delete automatic backups older than DAYS days (tagged manual/prerestore files are kept)")
    ap.add_argument("--log", default=None, metavar="FILE",
                    help="also append the log lines (with timestamps) to FILE")
    ap.add_argument("--quiet", action="store_true")
    args = ap.parse_args()

    log_fh = None

    def emit(msg):
        if args.quiet and log_fh is None:
            return
        print(msg)
        if log_fh is not None:
            log_fh.write("[%s] %s\n" % (datetime.now().strftime("%Y-%m-%d %H:%M:%S"), msg))
            log_fh.flush()

    try:
        if args.log:
            os.makedirs(os.path.dirname(os.path.abspath(args.log)), exist_ok=True)
            log_fh = open(args.log, "a", encoding="utf-8")
        dump_database(args.env, args.out, gz=not args.no_gzip, tag=args.tag,
                      keep=args.keep, keep_days=args.keep_days, on_log=emit)
    except SystemExit:
        raise
    except Exception as e:
        msg = "backup FAILED: %s: %s" % (type(e).__name__, e)
        print(msg, file=sys.stderr)
        if log_fh is not None:
            log_fh.write("[%s] %s\n" % (datetime.now().strftime("%Y-%m-%d %H:%M:%S"), msg))
        return 1
    finally:
        if log_fh is not None:
            log_fh.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
