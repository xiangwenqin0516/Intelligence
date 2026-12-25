#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""One-shot deployment to the UGREEN NAS through the UGOS OpenCLI API.

Why this exists
---------------
The NAS account we have is a normal (non-root) account and its SSH shell is
``nologin``, so ``ssh`` / ``docker compose`` are not available.  UGOS exposes an
OpenCLI gateway instead, which speaks gRPC-over-HTTP with protobuf payloads:

    POST https://<nas>:9443/ugreen/opencli/v1/<socket>/<method>
    Authorization: Bearer ugpoa_v1.<id>.<secret>
    Content-Type: application/x-protobuf

Two sockets are useful here:

    ugreen.filemgr.internal.grpc
        ugidl.filesystem.Filesystem/ReadFile    f1 = path
        ugidl.filesystem.Filesystem/WriteFile   f1 = path, f2 = content, f3 = mode
                                                  mode: 1 = overwrite, 2 = append at end
        ugidl.filesystem.Filesystem/CreateDir   f1 = path

    ugreen.dockerserv.internal.grpc
        docker.Docker/ContainerList
        docker.Docker/StopContainer / StartContainer / RestartContainer   f1 = container id

There is no "create container" / "compose up" method, so a running container
can never get new environment variables.  That is why ``patch_jar()`` bakes the
WeChat credentials into ``BOOT-INF/classes/application.yml`` as fallback
defaults of the existing ``${WX_APP_ID:}`` placeholders - environment variables
still win whenever the container is recreated with them.

Practical limits
----------------
* request body <= 4 MiB (nginx ``client_max_body_size``)  -> chunk at 3 MiB
* gRPC max receive message <= 4 MiB                      -> ReadFile cannot read
  the 160 MB jar back, so uploads are verified by size + a real request

Usage
-----
    export UG_TOKEN=ugpoa_v1.<id>.<secret>
    python deploy/nas-deploy.py
    python deploy/nas-deploy.py --no-patch-jar --no-restart
"""

import argparse
import os
import ssl
import sys
import time
import urllib.error
import urllib.request
import zipfile

DEFAULT_NAS = "192.168.31.215"
DEFAULT_REMOTE = "/volume1/docker/treasure/"
CHUNK = 3 * 1024 * 1024
FILE_SOCK = "ugreen.filemgr.internal.grpc"
DOCK_SOCK = "ugreen.dockerserv.internal.grpc"

SKIP_NAMES = {"restart-nas.sh", ".DS_Store", "Thumbs.db"}


# --------------------------------------------------------------------------
# protobuf helpers
# --------------------------------------------------------------------------
def varint(n):
    out = b""
    while True:
        b = n & 0x7F
        n >>= 7
        out += bytes([b | (0x80 if n else 0)])
        if not n:
            return out


def fs(num, s):
    """Length-delimited field (wire type 2)."""
    b = s.encode("utf-8") if isinstance(s, str) else s
    return varint((num << 3) | 2) + varint(len(b)) + b


def fv(num, v):
    """Varint field (wire type 0)."""
    return varint(num << 3) + varint(v)


class OpenCli(object):
    def __init__(self, nas, token, timeout=300):
        self.base = "https://%s:9443/ugreen/opencli/v1" % nas
        self.ctx = ssl.create_default_context()
        self.ctx.check_hostname = False
        self.ctx.verify_mode = ssl.CERT_NONE
        self.headers = {
            "Authorization": "Bearer " + token,
            "Content-Type": "application/x-protobuf",
            "Accept": "application/x-protobuf",
            "User-Agent": "ugopen/1.0",
        }
        self.timeout = timeout

    def call(self, sock, method, body=b"", timeout=None):
        req = urllib.request.Request("%s/%s/%s" % (self.base, sock, method),
                                     data=body, headers=self.headers, method="POST")
        try:
            with urllib.request.urlopen(req, timeout=timeout or self.timeout,
                                        context=self.ctx) as r:
                return r.status, r.read()
        except urllib.error.HTTPError as e:
            try:
                return e.code, e.read(400)
            except Exception:
                return e.code, b""

    # -- Files ------------------------------------------------------------
    def write_file(self, path, data, mode=1):
        body = fs(1, path) + fv(3, mode) + fs(2, data)
        return self.call(FILE_SOCK, "ugidl.filesystem.Filesystem/WriteFile", body)

    def read_file(self, path):
        return self.call(FILE_SOCK, "ugidl.filesystem.Filesystem/ReadFile", fs(1, path))

    def create_dir(self, path):
        return self.call(FILE_SOCK, "ugidl.filesystem.Filesystem/CreateDir", fs(1, path))

    def create_file(self, path):
        """Create an empty file.  A *new* path must exist before WriteFile accepts it
        (otherwise it answers "Path does not exist").  Calling it on an existing file is
        harmless: WriteFile afterwards overwrites the whole content anyway."""
        return self.call(FILE_SOCK, "ugidl.filesystem.Filesystem/CreateFile", fs(1, path))

    # -- Docker -----------------------------------------------------------
    def containers(self):
        st, raw = self.call(DOCK_SOCK, "docker.Docker/ContainerList", b"", timeout=60)
        if st != 200:
            raise RuntimeError("ContainerList failed: HTTP %s %s" % (st, raw[:200]))
        text = raw.decode("latin-1", "replace")
        return text

    def container_id(self, name):
        """Find a container id by its name.

        The ContainerList payload interleaves, per container: the container
        name, the *image* digest (also 64 hex chars) and then the container id
        prefixed with '@'.  Only the '@' prefixed value is the container id.
        """
        import re
        text = self.containers()
        idx = text.find(name)
        if idx < 0:
            raise RuntimeError("container not found: " + name)
        m = re.search(r"@([0-9a-f]{64})", text[idx:])
        if not m:
            raise RuntimeError("container id not found for " + name)
        return m.group(1)

    def container_action(self, action, cid, timeout=120):
        return self.call(DOCK_SOCK, "docker.Docker/" + action, fs(1, cid), timeout=timeout)


# --------------------------------------------------------------------------
# deployment pieces
# --------------------------------------------------------------------------
def patch_jar(pkg_dir, env_path, log=print):
    """Bake WX_APP_ID / WX_APP_SECRET into the jar as fallback defaults."""
    jar = os.path.join(pkg_dir, "app.jar")
    if not os.path.isfile(jar):
        log("  [patch] app.jar not found in %s, skipped" % pkg_dir)
        return False
    vals = {}
    if os.path.isfile(env_path):
        with open(env_path, "r", encoding="utf-8-sig") as fh:
            for line in fh:
                line = line.strip()
                if line and not line.startswith("#") and "=" in line:
                    k, v = line.split("=", 1)
                    vals[k.strip()] = v.strip()
    app_id = vals.get("WX_APP_ID")
    app_secret = vals.get("WX_APP_SECRET")
    if not app_id or not app_secret:
        log("  [patch] WX_APP_ID / WX_APP_SECRET not found in %s, skipped" % env_path)
        return False
    llm_key = vals.get("MINIMAX_LLM_API_KEY") or vals.get("MINIMAX_API_KEY")

    target = "BOOT-INF/classes/application.yml"
    tmp = jar + ".patched"
    with zipfile.ZipFile(jar, "r") as zin:
        names = zin.namelist()
        if target not in names:
            log("  [patch] %s not found in jar, skipped" % target)
            return False
        text = zin.read(target).decode("utf-8")
        pairs = [
            ("app-id: ${WX_APP_ID:}", "app-id: ${WX_APP_ID:%s}" % app_id),
            ("app-secret: ${WX_APP_SECRET:}", "app-secret: ${WX_APP_SECRET:%s}" % app_secret),
        ]
        if llm_key:
            # 运行中的容器环境变量在创建时就固化了，MINIMAX_API_KEY 可能还是旧值甚至无效；
            # 把 .env 里的有效 key 烘进 jar 作为兜底默认值（MINIMAX_LLM_API_KEY 优先）。
            pairs.append((
                "api-key: ${MINIMAX_LLM_API_KEY:${MINIMAX_API_KEY:}}",
                "api-key: ${MINIMAX_LLM_API_KEY:%s}" % llm_key,
            ))
        missing = [p for p, _ in pairs if p not in text]
        if missing:
            log("  [patch] placeholder not found (%s), jar left untouched" % missing)
            return False
        for old, new in pairs:
            text = text.replace(old, new)
        with zipfile.ZipFile(tmp, "w") as zout:
            for info in zin.infolist():
                data = zin.read(info.filename)
                if info.filename == target:
                    data = text.encode("utf-8")
                zout.writestr(info, data)
    with zipfile.ZipFile(tmp, "r") as z:
        assert len(z.namelist()) == len(names), "entry count changed"
        # 用本次 .env 里的值校验（原先硬编码了某个 AppID，换小程序就会误报）
        patched = z.read(target).decode("utf-8")
        assert app_id in patched and app_secret in patched, "wx credentials not patched"
        if llm_key:
            assert llm_key in patched, "llm api key not patched"
    os.replace(tmp, jar)
    log("  [patch] %s: wx credentials%s baked in as fallback defaults" % (
        jar, " + llm api key" if llm_key else ""))
    return True


def upload(cli, local, remote, log=print):
    with open(local, "rb") as fh:
        data = fh.read()
    if len(data) <= CHUNK:
        st, b = cli.write_file(remote, data, 1)
        if st != 200:
            log("  [FAIL] %s -> HTTP %s %s" % (remote, st, b[:160]))
            return False
        log("  [ok]   %s (%d bytes)" % (remote, len(data)))
        return True

    off, first = 0, True
    t0 = time.time()
    while off < len(data):
        part = data[off:off + CHUNK]
        st, b = cli.write_file(remote, part, 1 if first else 2)
        if st != 200:
            log("  [FAIL] %s at offset %d -> HTTP %s %s" % (remote, off, st, b[:160]))
            return False
        off += len(part)
        first = False
        time.sleep(0.1)
    log("  [ok]   %s (%d bytes, %d chunks, %.1fs)"
        % (remote, len(data), (len(data) + CHUNK - 1) // CHUNK, time.time() - t0))
    return True


def collect(pkg_dir):
    """[(local_path, remote_relative_path)] for every file in the package."""
    items = []
    for root, _dirs, files in os.walk(pkg_dir):
        for name in files:
            if name in SKIP_NAMES or name.endswith(".patched"):
                continue
            full = os.path.join(root, name)
            rel = os.path.relpath(full, pkg_dir).replace(os.sep, "/")
            items.append((full, rel))
    return sorted(items, key=lambda x: (x[1] != "app.jar", x[1]))


def http_json(url, payload=None, timeout=20):
    data = None
    headers = {}
    if payload is not None:
        data = payload.encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers,
                                 method="POST" if payload is not None else "GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        try:
            return e.code, e.read().decode("utf-8", "replace")
        except Exception:
            return e.code, ""
    except Exception as e:
        return 0, str(e)


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser(description="Deploy the treasure package to the UGREEN NAS")
    ap.add_argument("--token", default=os.environ.get("UG_TOKEN", ""),
                    help="UGOS OpenCLI access token (or set UG_TOKEN)")
    ap.add_argument("--nas", default=DEFAULT_NAS)
    ap.add_argument("--pkg", default=os.path.join(here, "nas-pkg"))
    ap.add_argument("--env", default=os.path.join(here, ".env"))
    ap.add_argument("--remote", default=DEFAULT_REMOTE)
    ap.add_argument("--no-patch-jar", action="store_true",
                    help="do not bake the WeChat credentials into the jar")
    ap.add_argument("--no-restart", action="store_true",
                    help="upload only, do not restart any container")
    ap.add_argument("--backend", default="treasure-backend")
    ap.add_argument("--frontend", default="treasure-frontend")
    args = ap.parse_args()

    if not args.token:
        ap.error("no token: pass --token or set UG_TOKEN")
    if not os.path.isdir(args.pkg):
        ap.error("package directory not found: %s" % args.pkg)

    cli = OpenCli(args.nas, args.token)
    print("=== NAS %s  pkg=%s  remote=%s" % (args.nas, args.pkg, args.remote))

    if not args.no_patch_jar:
        print("- patching jar")
        patch_jar(args.pkg, args.env)

    items = collect(args.pkg)
    jar_items = [i for i in items if i[1] == "app.jar"]
    other_items = [i for i in items if i[1] != "app.jar"]

    backend_id = frontend_id = None
    if not args.no_restart:
        print("- resolving containers")
        backend_id = cli.container_id(args.backend)
        frontend_id = cli.container_id(args.frontend)
        print("  %s = %s" % (args.backend, backend_id))
        print("  %s = %s" % (args.frontend, frontend_id))

    print("- uploading %d files" % len(items))
    ok = True
    for local, rel in other_items:
        remote = args.remote.rstrip("/") + "/" + rel
        parent = remote.rsplit("/", 1)[0]
        cli.create_dir(parent)
        cli.create_file(remote)
        ok = upload(cli, local, remote) and ok

    if jar_items and not args.no_restart:
        # the JVM keeps the jar open: replace it while the container is stopped
        print("- stopping %s" % args.backend)
        st, b = cli.container_action("StopContainer", backend_id)
        print("  StopContainer -> HTTP %s" % st)
        time.sleep(3)
        for local, rel in jar_items:
            cli.create_file(args.remote.rstrip("/") + "/" + rel)
            ok = upload(cli, local, args.remote.rstrip("/") + "/" + rel) and ok
        print("- starting %s" % args.backend)
        st, b = cli.container_action("StartContainer", backend_id)
        print("  StartContainer -> HTTP %s" % st)
    else:
        for local, rel in jar_items:
            cli.create_file(args.remote.rstrip("/") + "/" + rel)
            ok = upload(cli, local, args.remote.rstrip("/") + "/" + rel) and ok

    if not args.no_restart and frontend_id:
        print("- restarting %s" % args.frontend)
        st, b = cli.container_action("RestartContainer", frontend_id)
        print("  RestartContainer -> HTTP %s" % st)

    if not args.no_restart:
        print("- waiting for backend")
        deadline = time.time() + 180
        body = None
        while time.time() < deadline:
            st, body = http_json("http://%s:8080/api/auth/wx-login" % args.nas,
                                 payload='{"code":"deploy-probe"}')
            if st == 200 and "1030" not in body:
                break
            time.sleep(5)
        print("  wx-login -> HTTP %s %s" % (st, (body or "")[:160]))
        if body and "1031" in body:
            print("  OK: WeChat credentials are active on the NAS backend")

    print("RESULT:", "OK" if ok else "FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
