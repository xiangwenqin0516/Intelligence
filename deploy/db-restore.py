#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Restore a dump produced by db-backup.py back into dev_db.

The dump is plain SQL (DROP TABLE + CREATE TABLE + INSERT).  Restoring runs
those statements over the existing pymysql connection; the connection closes
afterwards, so the session SETs in the dump (FOREIGN_KEY_CHECKS=0, time_zone,
SQL_MODE=NO_AUTO_VALUE_ON_ZERO) never leak anywhere else.

Safety rails
------------
* Before a real restore the current database is snapshotted with db-backup.py
  (``dev_db_prerestore_<ts>.sql.gz``), unless ``--no-safety-backup``.
* A real restore asks you to type the database name unless ``--yes`` is given.
* ``--rehearse`` proves the dump restores cleanly WITHOUT touching the real
  tables: every table is created under the prefix ``__rst_test_``, rows are
  inserted, row counts are compared against the dump's own metadata, and the
  shadow tables are dropped again.  Safe to run any time, even with the
  backend live.  Use it before trusting a backup.
* ``--stop-backend`` stops the treasure-backend container through the UGOS
  OpenCLI API while the restore runs and starts it again afterwards (token
  from ``--token`` or ``UG_TOKEN``; the same OpenCli helper used by
  nas-deploy.py).

Usage
-----
    python deploy/db-restore.py deploy/db-backups/dev_db_20261225-191500.sql.gz --dry-run
    python deploy/db-restore.py deploy/db-backups/dev_db_20261225-191500.sql.gz --rehearse
    python deploy/db-restore.py deploy/db-backups/dev_db_20261225-191500.sql.gz
    python deploy/db-restore.py <file> --yes --stop-backend --token ugpoa_v1...
"""

import argparse
import gzip
import importlib.util
import os
import re
import sys
import time
from time import perf_counter

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_ENV = os.path.join(HERE, ".env")
DEFAULT_BACKUP_DIR = os.path.join(HERE, "db-backups")
REHEARSE_PREFIX = "__rst_test_"
HEADER_MARK = "-- Treasure Box SQL dump"
FOOTER_MARK = "-- Dump completed"


def _load(name, filename):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, filename))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def read_dump(path):
    """Return the dump text (transparently handles .gz)."""
    with open(path, "rb") as fh:
        magic = fh.read(2)
    if magic == b"\x1f\x8b":
        with gzip.open(path, "rt", encoding="utf-8", newline="") as fh:
            return fh.read()
    with open(path, "r", encoding="utf-8", newline="") as fh:
        return fh.read()


def parse_meta(text):
    """Validate the dump envelope and pull the footer metadata out."""
    head = text[:4000]
    if HEADER_MARK not in head:
        raise ValueError("not a db-backup.py dump (header marker missing)")
    if FOOTER_MARK not in text:
        raise ValueError("dump looks truncated: footer marker missing")
    meta = {}
    m = re.search(r"^-- DUMP-META: (.+)$", text, re.M)
    if m:
        for kv in m.group(1).split():
            if "=" in kv:
                k, v = kv.split("=", 1)
                meta[k] = v
    counts = {}
    m = re.search(r"^-- DUMP-ROWCOUNTS: (.+)$", text, re.M)
    if m:
        for kv in m.group(1).split(","):
            kv = kv.strip()
            if "=" in kv:
                k, v = kv.rsplit("=", 1)
                counts[k] = int(v)
    return meta, counts


def iter_statements(text):
    """Split a dump into SQL statements.

    Handles single-quoted strings with backslash escapes, backtick identifiers,
    ``--`` line comments and ``/* ... */`` block comments.  (Strings written by
    db-backup.py never contain raw newlines: they are escaped as \\n.)
    """
    buf = []
    i, n = 0, len(text)
    in_s = False
    in_bt = False
    while i < n:
        ch = text[i]
        if in_s:
            buf.append(ch)
            if ch == "\\" and i + 1 < n:
                buf.append(text[i + 1])
                i += 2
                continue
            if ch == "'":
                in_s = False
            i += 1
            continue
        if in_bt:
            buf.append(ch)
            if ch == "`":
                in_bt = False
            i += 1
            continue
        if ch == "'":
            in_s = True
            buf.append(ch)
            i += 1
            continue
        if ch == "`":
            in_bt = True
            buf.append(ch)
            i += 1
            continue
        if ch == "-" and text.startswith("--", i) and (i + 2 >= n or text[i + 2] in " \t\r\n"):
            j = text.find("\n", i)
            i = n if j < 0 else j + 1
            continue
        if ch == "/" and text.startswith("/*", i):
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if ch == ";":
            stmt = "".join(buf).strip()
            if stmt:
                yield stmt
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1
    tail = "".join(buf).strip()
    if tail and not tail.startswith("--"):
        raise ValueError("dump ends with an unterminated statement: %r" % tail[:80])


_TABLE_STMT = re.compile(r"^(DROP TABLE IF EXISTS|CREATE TABLE|INSERT INTO)\s+`([A-Za-z0-9_]+)`")


def table_of(stmt):
    m = _TABLE_STMT.match(stmt)
    return m.group(2) if m else None


def rewrite_table(stmt, prefix):
    m = _TABLE_STMT.match(stmt)
    if not m:
        return stmt
    old = m.group(0)
    return m.group(1) + " `" + prefix + m.group(2) + "`" + stmt[len(old):]


def main():
    ap = argparse.ArgumentParser(description="Restore a db-backup.py dump into dev_db")
    ap.add_argument("file", help="dump file (.sql or .sql.gz) from db-backup.py")
    ap.add_argument("--env", default=DEFAULT_ENV, help="path to deploy/.env")
    ap.add_argument("--backup-dir", default=DEFAULT_BACKUP_DIR, help="where the safety snapshot goes")
    ap.add_argument("--rehearse", action="store_true",
                    help="prove the dump restores into __rst_test_* shadow tables, then drop them (no real change)")
    ap.add_argument("--dry-run", action="store_true", help="parse the dump and print stats only (no DB access)")
    ap.add_argument("--yes", action="store_true", help="skip the interactive confirmation for a real restore")
    ap.add_argument("--no-safety-backup", action="store_true", help="skip the pre-restore snapshot")
    ap.add_argument("--stop-backend", action="store_true",
                    help="stop treasure-backend through OpenCLI while restoring, start it afterwards")
    ap.add_argument("--token", default=os.environ.get("UG_TOKEN", ""), help="UGOS OpenCLI token (or env UG_TOKEN)")
    ap.add_argument("--nas", default="192.168.31.215")
    ap.add_argument("--backend", default="treasure-backend")
    args = ap.parse_args()

    if not os.path.isfile(args.file):
        print("dump file not found: %s" % args.file, file=sys.stderr)
        return 2

    try:
        text = read_dump(args.file)
        meta, counts = parse_meta(text)
        stmts = list(iter_statements(text))
    except Exception as e:
        print("cannot read dump: %s: %s" % (type(e).__name__, e), file=sys.stderr)
        return 2

    n_tables = sum(1 for s in stmts if s.startswith(("CREATE TABLE", "DROP TABLE")))
    n_insert = sum(1 for s in stmts if s.startswith("INSERT INTO"))
    print("dump : %s" % os.path.abspath(args.file))
    print("meta : db=%s tables=%s rows=%s time_zone=%s" % (
        meta.get("db"), meta.get("tables"), meta.get("rows"), meta.get("time_zone")))
    print("found: %d statements (%d ddl, %d insert), %d tables in row-count metadata"
          % (len(stmts), n_tables, n_insert, len(counts)))
    if args.dry_run:
        print("dry-run: nothing executed")
        return 0

    dbmod = _load("dbbackup", "db-backup.py")
    env = dbmod.read_env(args.env)
    st = dbmod.db_settings(env)
    db = st["database"]

    if not args.rehearse:
        if not args.yes:
            typed = input("Type the database name (%s) to restore it from this dump: " % db)
            if typed.strip() != db:
                print("aborted: confirmation did not match")
                return 1

    cli = None
    cid = None
    if args.stop_backend and not args.rehearse:
        if not args.token:
            print("--stop-backend needs --token or UG_TOKEN", file=sys.stderr)
            return 2
        nd = _load("nasdeploy", "nas-deploy.py")
        cli = nd.OpenCli(args.nas, args.token)
        cid = cli.container_id(args.backend)
        print("stopping %s (%s)" % (args.backend, cid))
        cli.container_action("StopContainer", cid)
        time.sleep(3)

    t0 = perf_counter()
    rc = 0
    conn = None
    stopped = bool(cid)
    try:
        if not args.rehearse and not args.no_safety_backup:
            print("safety snapshot of current %s ..." % db)
            snap = dbmod.dump_database(args.env, args.backup_dir, gz=True, tag="prerestore",
                                       keep=0, on_log=print)
            print("  -> %s" % snap["path"])

        conn = dbmod.connect(st)
        cur = conn.cursor()
        prefix = REHEARSE_PREFIX if args.rehearse else ""
        done = {"ddl": 0, "insert": 0, "other": 0}
        try:
            for s in stmts:
                tag = table_of(s)
                if tag and prefix:
                    s = rewrite_table(s, prefix)
                cur.execute(s)
                if tag:
                    done["insert" if s.startswith("INSERT INTO") else "ddl"] += 1
                else:
                    done["other"] += 1
            conn.commit()
        except Exception as e:
            try:
                conn.rollback()
            except Exception:
                pass
            print("restore FAILED: %s: %s" % (type(e).__name__, e), file=sys.stderr)
            if args.rehearse:
                _cleanup_shadow(conn, counts, prefix)
            raise SystemExit(1)

        # ---- verify row counts against the dump's own metadata ----
        mismatches = []
        for t in sorted(counts):
            name = (prefix + t) if prefix else t
            cur.execute("SELECT COUNT(*) FROM `%s`" % name)
            actual = cur.fetchone()[0]
            if actual != counts[t]:
                mismatches.append((t, counts[t], actual))

        if args.rehearse:
            cur.execute("SHOW FULL TABLES WHERE Table_type = 'BASE TABLE'")
            real_now = sorted(r[0] for r in cur.fetchall())
            expected_real = sorted(t for t in counts)
            extra_real = [t for t in real_now if t not in expected_real and not t.startswith(REHEARSE_PREFIX)]
            _cleanup_shadow(conn, counts, prefix)
            conn.close()
            conn = None
            ok = not mismatches
            print("rehearsal %s: %d tables restored into %s* shadow tables and dropped again, %d rows matched"
                  % ("PASS" if ok else "FAIL", len(counts), prefix, sum(counts.values())))
            if mismatches:
                for t, want, got in mismatches:
                    print("  MISMATCH %s: dump=%d actual=%d" % (t, want, got))
            if extra_real:
                print("  note: live db has tables not in this dump (untouched): %s" % ", ".join(extra_real))
            print("  %.2fs" % (perf_counter() - t0))
            return 0 if ok else 1

        cur.execute("SHOW FULL TABLES WHERE Table_type = 'BASE TABLE'")
        now_tables = sorted(r[0] for r in cur.fetchall())
        extra = [t for t in now_tables if t not in counts]
        conn.close()
        conn = None

        print("restore %s: %d tables (%d ddl, %d insert, %d set), %d rows verified, %.2fs"
              % ("OK" if not mismatches else "MISMATCH", len(counts), done["ddl"], done["insert"],
                 done["other"], sum(counts.values()), perf_counter() - t0))
        if mismatches:
            for t, want, got in mismatches:
                print("  MISMATCH %s: dump=%d actual=%d" % (t, want, got))
            rc = 1
        if extra:
            print("  note: tables in %s that are not in the dump (left untouched): %s" % (db, ", ".join(extra)))
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
        if stopped and cli is not None and cid is not None:
            print("starting %s" % args.backend)
            cli.container_action("StartContainer", cid)
            nd = _load("nasdeploy", "nas-deploy.py")
            deadline = time.time() + 180
            body = None
            st_code = 0
            while time.time() < deadline:
                st_code, body = nd.http_json("http://%s:8080/api/auth/wx-login" % args.nas,
                                             payload='{"code":"restore-probe"}')
                if st_code == 200 and "1030" not in body:
                    break
                time.sleep(5)
            print("  health: wx-login -> HTTP %s %s" % (st_code, (body or "")[:120]))
    return rc


def _cleanup_shadow(conn, counts, prefix):
    try:
        cur = conn.cursor()
        for t in sorted(counts):
            cur.execute("DROP TABLE IF EXISTS `%s`" % (prefix + t))
        conn.commit()
    except Exception as e:
        print("warning: could not drop shadow tables: %s" % e, file=sys.stderr)


if __name__ == "__main__":
    sys.exit(main())
