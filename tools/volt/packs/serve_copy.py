#!/usr/bin/env python3
"""Serves an exact copy of the signed data files to the Android emulator (docs/volt/DATA_PACKS.md, local test).

Nothing is signed or rewritten here. Usage: serve_copy.py FOLDER [--port 8788] [--rate BYTES_PER_SECOND]
"""

import argparse
import hashlib
import http.server
import json
import re
import sys
import time
import urllib.parse
from pathlib import Path

CHUNK = 16 * 1024


def check(root: Path) -> list[str]:
    """Problems that would make the app refuse the copy."""
    problems = []

    def read(name: str, sha256: str | None = None) -> dict:
        path = root / name
        if not path.is_file() or not Path(f"{path}.sig").is_file():
            problems.append(f"{name} or its .sig is missing")
            return {}
        data = path.read_bytes()
        if sha256 and hashlib.sha256(data).hexdigest() != sha256:
            problems.append(f"{name} is not the one of the catalog")
        return json.loads(data)

    def local(url: str) -> str:
        return urllib.parse.urlsplit(url).path.lstrip("/")

    for country in read("catalog.json").get("packs", []):
        for f in read(local(country["url"]), country["sha256"]).get("files", []):
            path = root / local(f["url"])
            if not path.is_file():
                print(f"not in the copy, will answer 404: {f['id']}")
            elif hashlib.sha256(path.read_bytes()).hexdigest() != f["sha256"]:
                problems.append(f"{f['id']} is not the file of the manifest")
    return problems


def handler(root: Path, rate: int):
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            name = urllib.parse.unquote(urllib.parse.urlsplit(self.path).path).lstrip("/")
            path = (root / name).resolve()
            if (root / "refuse").exists():
                return self.send_error(401)
            if not path.is_relative_to(root) or not path.is_file():
                return self.send_error(404)
            size = path.stat().st_size
            asked = re.fullmatch(r"bytes=(\d+)-", self.headers.get("Range", ""))
            start = int(asked[1]) if asked else 0
            if start >= size > 0:
                return self.send_error(416)
            self.send_response(206 if asked else 200)
            if asked:
                self.send_header("Content-Range", f"bytes {start}-{size - 1}/{size}")
            self.send_header("Content-Length", str(size - start))
            self.end_headers()
            with path.open("rb") as f:
                f.seek(start)
                while data := f.read(CHUNK):
                    self.wfile.write(data)
                    if rate:
                        time.sleep(len(data) / rate)

    return Handler


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument("folder", type=Path)
    p.add_argument("--port", type=int, default=8788)
    p.add_argument("--rate", type=int, default=0)
    a = p.parse_args()
    root = a.folder.resolve()
    if problems := check(root):
        print("\n".join(problems), file=sys.stderr)
        return 1
    print(f"Catalog: http://10.0.2.2:{a.port}/catalog.json", flush=True)
    http.server.ThreadingHTTPServer(("127.0.0.1", a.port), handler(root, a.rate)).serve_forever()
    return 0


if __name__ == "__main__":
    sys.exit(main())
