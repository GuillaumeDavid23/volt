#!/usr/bin/env python3
"""A fake relay of charger states (tools/volt/chargers_live) for the emulator: every way the real one can fail.

    python3 chargers_mock.py MODE_FILE IRVE_PACK [PORT]     # 8788; the emulator reaches it at http://10.0.2.2:8788/bornes/

MODE_FILE is read at each request. Its first line is one of:

    free      every station: 2 fast points free of 4, network heard a minute ago
    out LAT LON     as free, but the stations within 100 m of that place are out of service
    busy LAT LON    as out, but the points there are occupied, for two minutes
    stale     as free, made three hours ago: the relay runs but nothing new reached it
    unmoved   free, unchanged for three days on a network that reports: proves nothing any more
    clash     free and out of service at once, more fast points than points, made an hour from now
    broken    the file does not match its index        garbage   neither JSON nor a table
    503       the server is down                       hang      no answer
    drip      one byte a second, for ever: no silence long enough for a read to give up

Prints one line per request: time, path, mode.
"""

import gzip
import hashlib
import json
import math
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

COLUMNS = ("station free occupied out unknown fast_free fast_occupied fast_out fast_unknown changed_min network_min "
           "fast_changed_min").split()
NEAR_M = 100
FREE = (2, 2, 0, 0, 2, 2, 0, 0)
THERE = {"out": (0, 0, 4, 0, 0, 0, 4, 0), "busy": (0, 4, 0, 0, 0, 4, 0, 0)}


def stations(pack):
    """(id, latitude, longitude) of each one the app knows."""
    with gzip.open(pack, "rt", encoding="utf-8") as lines:
        rows = (line.split("\t") for line in lines if not line.startswith("#"))
        return [(f[0], float(f[1]), float(f[2])) for f in rows if len(f) > 3]


def table(known, mode, now):
    """The file the relay would have made, as text, and when it was made."""
    kind, *place = mode.split()
    made, ages = int(now), (30, 1, 30)
    if kind == "stale":
        made -= 3 * 3600
    if kind == "unmoved":
        ages = (3 * 1440, 1, 3 * 1440)
    if kind == "clash":
        made += 3600
    lines = [f"#volt-chargers-1\tproduced_s={made}", "\t".join(COLUMNS)]
    for name, lat, lon in known:
        counts, since = FREE, ages
        if kind == "clash":
            counts = (1, 0, 3, 0, 9, 0, 9, 0)
        if kind in THERE:
            north = (lat - float(place[0])) * 111_320
            east = (lon - float(place[1])) * 111_320 * math.cos(math.radians(lat))
            if math.hypot(north, east) <= NEAR_M:
                counts, since = THERE[kind], (2, 1, 2) if kind == "busy" else ages
        lines.append("\t".join(map(str, (name, *counts, *since))))
    return "\n".join(lines) + "\n", made


def answer(path, mode, known, now):
    """(status, body) for a request of the app."""
    kind = mode.split()[0]
    if kind == "503":
        return 503, b"down"
    if kind == "garbage":
        return 200, b"<html>Bienvenue</html>"
    text, made = table(known, mode, now)
    data = gzip.compress(text.encode(), mtime=0)
    if path.endswith(".json"):
        sha = hashlib.sha256(data + (b"x" if kind == "broken" else b"")).hexdigest()
        # The file asked for next is made again from the same second.
        return 200, json.dumps({"format": "volt-chargers-1", "file": f"chargers-FR-{int(now)}.tsv.gz", "size": len(data),
                                "sha256": sha, "produced_s": made, "stations": len(known)}).encode()
    return 200, data


def make_handler(mode_file, known):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            pass

        def do_GET(self):
            with open(mode_file, encoding="utf-8") as f:
                mode = f.readline().strip() or "free"
            print(f"{time.strftime('%H:%M:%S')} {self.path} {mode}", flush=True)
            if mode == "hang":
                time.sleep(3600)
            asked = self.path.rsplit("-", 1)[-1].split(".")[0]
            status, body = answer(self.path, mode, known, int(asked) if asked.isdigit() else time.time())
            self.send_response(status)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            try:
                if mode == "drip":
                    for i in range(len(body)):
                        self.wfile.write(body[i:i + 1])
                        self.wfile.flush()
                        time.sleep(1)
                else:
                    self.wfile.write(body)
            except OSError:
                print(f"{time.strftime('%H:%M:%S')} {self.path} given up by the app", flush=True)

    return Handler


if __name__ == "__main__":
    port = int(sys.argv[3]) if len(sys.argv) > 3 else 8788
    ThreadingHTTPServer(("0.0.0.0", port), make_handler(sys.argv[1], stations(sys.argv[2]))).serve_forever()
