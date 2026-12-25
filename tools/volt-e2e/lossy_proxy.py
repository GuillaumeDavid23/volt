#!/usr/bin/env python3
"""A bad network between the app of an emulator and the invented servers of tools/volt/testers/demo.py.

    python3 lossy_proxy.py MODE_FILE [PORT [TARGET]]     # 8291 and 8292 in front of 8191 and 8192

The APK is built with -Pvolt.testServer=8291. The first line of MODE_FILE is read at each request:

    ok              everything passes (also when the file is missing)
    down            the connection is closed before the server sees anything: no network
    lose METHOD /path   the server does the work, its answer never comes back; other requests pass

Prints one line per request: method, path, what became of it. Never a header, a body nor a code.
"""

import http.client
import re
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DROPPED = {"connection", "transfer-encoding", "content-length", "host", "date", "server"}


def fate(mode, method, path):
    """What becomes of a request: ok, down or lose."""
    word, *rest = mode.split() or ["ok"]
    if word == "lose":
        return "lose" if rest and rest[0] == method and "".join(rest[1:]) in path else "ok"
    if word not in ("ok", "down"):
        raise ValueError("unknown mode: %s" % word)
    return word


def read_mode(path):
    try:
        with open(path, encoding="utf-8") as f:
            return f.readline().strip()
    except FileNotFoundError:
        return "ok"


def make_handler(mode_file, target_port, out=sys.stdout):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def relay(self):
            path = self.path.split("?")[0]
            what = fate(read_mode(mode_file), self.command, path)
            # Codes and long ids stay out of a log that may be shown.
            print(self.command, re.sub(r"[0-9A-Za-z_-]{20,}", "*", path), what, file=out, flush=True)
            self.close_connection = what != "ok"
            if what == "down":
                return
            body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
            link = http.client.HTTPConnection("127.0.0.1", target_port, timeout=60)
            try:
                headers = {k: v for k, v in self.headers.items() if k.lower() not in DROPPED}
                link.request(self.command, self.path, body, headers)
                answer = link.getresponse()
                data = answer.read()
            finally:
                link.close()
            if what == "lose":
                return
            self.send_response_only(answer.status)
            for k, v in answer.getheaders():
                if k.lower() not in DROPPED:
                    self.send_header(k, v)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        do_GET = do_POST = do_PUT = do_PATCH = do_DELETE = relay

        def log_message(self, *args):
            pass

    return Handler


def main(mode_file, port=8291, target=8191):
    # The app finds the telemetry on the port after the one of the testers.
    servers = [ThreadingHTTPServer(("127.0.0.1", port + k), make_handler(mode_file, target + k)) for k in (0, 1)]
    for s in servers[1:]:
        threading.Thread(target=s.serve_forever, daemon=True).start()
    servers[0].serve_forever()


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1], *map(int, sys.argv[2:4]))
