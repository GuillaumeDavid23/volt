#!/usr/bin/env python3
"""Local map server for an Android test of a VoltNav release (emulator: http://10.0.2.2:PORT/).

Serves what the app's map storage asks for, like the VPS (vps/voltnav-data.Caddyfile), without copying the maps:

  /meta.json                       {"servers": [<this server>], "terrainServers": [Organic Maps CDN]}
  /data_version.json               [{"0": <newest --release version>}]
  /maps/<v>/countries.json, *.mwm  files of --release <v>=<dir>, with HTTP Range (the app downloads
                                   512 KB chunks and requires 206: python -m http.server does not do it)
  /maps/<v>/<Region>.mwm absent    302 to the Organic Maps CDN of the base version when <dir>/fallback.json
                                   lists it (catalog_countries.py); the app still checks size and hash
  --auth user:password             optional HTTP Basic check, to test the private distribution

  serve_maps.py --release 261220=$HOME/voltmaps/work/staging/261220 [--release 261110=<dir>] --port 8080

Standard library only. Read-only: the release directories are never written.
"""

import argparse
import base64
import json
import os
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote, unquote

TERRAIN = "https://cdn.organicmaps.app/"


class Handler(BaseHTTPRequestHandler):
    releases = {}  # version -> (dir, fallback dict)
    base_url = ""
    auth = None
    data_version = None

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.log_date_time_string(), fmt % args))

    def _send(self, code, body=b"", ctype="application/json", extra=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-cache")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _authorized(self):
        if not self.auth:
            return True
        want = "Basic " + base64.b64encode(self.auth.encode()).decode()
        if self.headers.get("Authorization") == want:
            return True
        self._send(401, b"", extra={"WWW-Authenticate": 'Basic realm="voltnav"'})
        return False

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        if not self._authorized():
            return
        path = unquote(self.path.split("?", 1)[0])
        if path == "/meta.json":
            return self._send(200, json.dumps({"servers": [self.base_url], "terrainServers": [TERRAIN]}).encode())
        if path == "/data_version.json":
            return self._send(200, json.dumps([{"0": self.data_version}]).encode())
        m = re.fullmatch(r"/maps/(\d{6})/([^/]+\.(?:mwm|json))", path)
        if not m or int(m.group(1)) not in self.releases:
            return self._send(404)
        rel_dir, fallback = self.releases[int(m.group(1))]
        name = m.group(2)
        if name in ("fallback.json", "countries.generated.json"):
            return self._send(404)
        full = os.path.join(rel_dir, name)
        if not os.path.isfile(full):
            if name in fallback.get("files_set", ()):
                return self._send(302, extra={"Location": fallback["fallback_url"] + quote(name)})
            return self._send(404)
        self._file(full)

    def _file(self, full):
        size = os.path.getsize(full)
        start, end = 0, size - 1
        rng = self.headers.get("Range")
        if rng:
            m = re.fullmatch(r"bytes=(\d*)-(\d*)", rng.strip())
            if not m or (not m.group(1) and not m.group(2)):
                return self._send(416, extra={"Content-Range": f"bytes */{size}"})
            if m.group(1):
                start = int(m.group(1))
                end = min(int(m.group(2)), size - 1) if m.group(2) else size - 1
            else:
                start = max(0, size - int(m.group(2)))
            if start > end or start >= size:
                return self._send(416, extra={"Content-Range": f"bytes */{size}"})
        length = end - start + 1
        self.send_response(206 if rng else 200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(length))
        self.send_header("Accept-Ranges", "bytes")
        if rng:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        if self.command == "HEAD":
            return
        with open(full, "rb") as f:
            f.seek(start)
            left = length
            while left > 0:
                chunk = f.read(min(1 << 20, left))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)


def make_server(releases, host, port, base_url, auth=None):
    rel = {}
    for version, path in releases.items():
        fb_path = os.path.join(path, "fallback.json")
        fb = json.load(open(fb_path)) if os.path.exists(fb_path) else {}
        fb["files_set"] = set(fb.get("files", []))
        rel[version] = (path, fb)
    handler = type("H", (Handler,), {"releases": rel, "base_url": base_url, "auth": auth,
                                     "data_version": max(rel)})
    return ThreadingHTTPServer((host, port), handler)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--release", action="append", required=True, help="<version>=<directory>")
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--port", type=int, default=8080)
    ap.add_argument("--base_url", default="", help="URL the app uses (default http://10.0.2.2:<port>/)")
    ap.add_argument("--auth", default=os.environ.get("VOLT_MAPS_AUTH"), help="user:password (or VOLT_MAPS_AUTH)")
    args = ap.parse_args()
    releases = {}
    for r in args.release:
        v, _, d = r.partition("=")
        if not (v.isdigit() and len(v) == 6 and os.path.isfile(os.path.join(d, "countries.json"))):
            ap.error(f"--release {r}: expected YYMMDD=<directory with countries.json>")
        releases[int(v)] = d
    base = args.base_url or f"http://10.0.2.2:{args.port}/"
    srv = make_server(releases, args.host, args.port, base, args.auth)
    print(f"serving {sorted(releases)} on {args.host}:{args.port} as {base}", file=sys.stderr)
    srv.serve_forever()


if __name__ == "__main__":
    main()
