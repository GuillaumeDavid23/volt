#!/usr/bin/env python3
"""A fake online search service for the emulator (online.sh): the app's side of every way the relay can fail.

    python3 online_mock.py MODE_FILE [PORT]      # 8787; the emulator reaches it at http://10.0.2.2:8787/v1/search

GET /healthz always answers {"ok": true}. The first line of MODE_FILE is read at each POST /v1/search:

    ok      one row, « Témoin en ligne », at once: proves the online path works on this install
    504     the IGN was too slow           429   over the per-device limit
    slow    the « Témoin en ligne » row, 3.5 s later (past the app's 2 s budget)
    drop    the connection is closed without an answer
    hang    nothing ever comes back (the app's 2 s budget must end it)

Prints one line per request: method, path, mode. Never the body.
"""

import json
import socket
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

WITNESS = "Témoin en ligne"


def mode(path):
    try:
        with open(path, encoding="utf-8") as f:
            return (f.readline().strip() or "ok").split()[0]
    except OSError:
        return "ok"


def make_handler(mode_file):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            pass

        def send_json(self, status, body):
            data = json.dumps(body, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            if self.path == "/healthz":
                return self.send_json(200, {"ok": True, "provider": "mock"})
            self.send_json(404, {"error": "not found"})

        def do_POST(self):
            m = mode(mode_file)
            print(f"POST {self.path} {m}", flush=True)
            length = int(self.headers.get("Content-Length") or 0)
            req = json.loads(self.rfile.read(length) or b"{}")
            lat, lon = req.get("lat") or 50.1, req.get("lon") or 1.83
            row = {"results": [{"name": WITNESS, "address": "Service d'essai", "lat": lat, "lon": lon,
                                "kind": "place", "exact": False, "source": "essai", "source_date": None}]}
            if m == "ok":
                return self.send_json(200, row)
            if m in ("504", "429"):
                return self.send_json(int(m), {"error": m})
            if m == "slow":
                time.sleep(3.5)
                return self.send_json(200, row)
            if m == "drop":
                self.connection.shutdown(socket.SHUT_RDWR)
                return None
            if m == "hang":
                time.sleep(30)
                return None
            raise ValueError("unknown mode: %s" % m)

    return Handler


def main():
    mode_file = sys.argv[1]
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 8787
    server = ThreadingHTTPServer(("0.0.0.0", port), make_handler(mode_file))
    server.daemon_threads = True
    server.serve_forever()


if __name__ == "__main__":
    main()
