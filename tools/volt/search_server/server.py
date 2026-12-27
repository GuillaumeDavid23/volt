#!/usr/bin/env python3
"""VoltNav online search complement, local prototype (docs/volt/ONLINE_SEARCH.md).

POST /v1/search {"q": "...", "lat": 49.89, "lon": 2.30, "limit": 5}
  -> {"results": [{"name", "address", "lat", "lon", "kind", "exact", "source", "source_date"}], "provider", "ms"}
GET /healthz -> {"ok": true, "provider": ..., "packs": ...}

Privacy: the query, the position and the client address are never written anywhere; the access log only holds
the method, the path, the status and the duration. Providers are replaceable (--provider ban-pack | ign).
Standard library only. Meant to run as an unprivileged process with resource limits (run.sh).
"""
import argparse
import json
import math
import os
import sqlite3
import sys
import threading
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "addresses"))
import search_ban_pack  # noqa: E402

MAX_BODY = 2048
MAX_QUERY = 120
MAX_LIMIT = 10


class BanPackProvider:
    """Searches pre-built BAN address packs (the same files as the phone), one SQLite connection per thread."""

    name = "ban-pack"

    def __init__(self, paths):
        self.paths = paths
        self.local = threading.local()
        self.meta = []
        for p in paths:
            db = sqlite3.connect(f"file:{p}?mode=ro", uri=True)
            meta = {k: json.loads(v) for k, v in db.execute("SELECT key, value FROM meta")}
            db.close()
            self.meta.append({"region": meta.get("region"), "source_date": meta.get("source_date"),
                              "addresses": meta.get("addresses")})

    def packs(self):
        if not hasattr(self.local, "packs"):
            self.local.packs = [search_ban_pack.Pack(f"file:{p}?mode=ro") for p in self.paths]
        return self.local.packs

    def search(self, q, user, limit):
        found = []
        for pack, meta in zip(self.packs(), self.meta):
            for neg, dist, _sid, street, city, point, exact in pack.search(q, user, limit):
                number = search_ban_pack.parse(q)[0]
                name = f"{number} {street}" if exact and number is not None else street
                found.append((neg, dist, {
                    "name": name, "address": city, "lat": point[0], "lon": point[1], "kind": "address",
                    "exact": exact, "source": "Base Adresse Nationale", "source_date": meta["source_date"],
                }))
        found.sort(key=lambda t: (round(t[0], 3), t[1]))
        return [r for _, _, r in found[:limit]]


class IgnProvider:
    """Géoplateforme IGN completion (addresses and places of interest), for regions without a pack."""

    name = "ign"
    URL = "https://data.geopf.fr/geocodage/completion/"

    # Asked for more than shown, then ranked here near the client's rough zone: the IGN gets the text alone, never
    # a position (docs/volt/ONLINE_SEARCH.md).
    FETCHED = 15

    def search(self, q, user, limit):
        params = {"text": q, "type": "StreetAddress,PositionOfInterest", "maximumResponses": str(self.FETCHED)}
        with urllib.request.urlopen(self.URL + "?" + urllib.parse.urlencode(params), timeout=3) as r:
            data = json.load(r)
        out = []
        for rank, c in enumerate(data.get("results", [])):
            if c.get("y") is None or c.get("x") is None:
                continue
            full = c.get("fulltext", "")
            name, _, rest = full.partition(", ")
            out.append({
                "name": name or full, "address": rest or c.get("city", ""), "lat": c.get("y"), "lon": c.get("x"),
                # "country" holds the result type in this API; "kind" is housenumber, street, ...
                "kind": "address" if c.get("country") == "StreetAddress" else "place",
                "exact": c.get("kind") == "housenumber",
                "source": "IGN Géoplateforme", "source_date": None,
                "_rank": rank,
            })
        if user:
            # The IGN's text order first; 50 km nearer is worth one rank.
            out.sort(key=lambda r: r["_rank"] + distance_km(user, (r["lat"], r["lon"])) / 50.0)
        for r in out:
            del r["_rank"]
        return out[:limit]


def distance_km(a, b):
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 12742.0 * math.asin(math.sqrt(h))


def make_handler(provider):
    class Handler(BaseHTTPRequestHandler):
        server_version = "VoltNavSearch/0.1"

        def log_message(self, fmt, *args):
            pass  # The default log has the client address and the full request line: never written.

        def reply(self, status, body):
            data = json.dumps(body, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)
            sys.stderr.write(f"{self.command} {self.path.split('?')[0]} {status} {self.ms:.0f} ms\n")

        def do_GET(self):
            self.ms = 0.0
            if self.path == "/healthz":
                self.reply(200, {"ok": True, "provider": provider.name,
                                 "packs": getattr(provider, "meta", [])})
            else:
                self.reply(404, {"error": "not found"})

        def do_POST(self):
            start = time.monotonic()
            self.ms = 0.0
            if self.path != "/v1/search":
                return self.reply(404, {"error": "not found"})
            length = int(self.headers.get("Content-Length") or 0)
            if length <= 0 or length > MAX_BODY:
                return self.reply(413 if length > MAX_BODY else 400, {"error": "bad body"})
            try:
                req = json.loads(self.rfile.read(length))
                q = str(req["q"]).strip()[:MAX_QUERY]
                limit = max(1, min(int(req.get("limit", 5)), MAX_LIMIT))
                user = None
                if req.get("lat") is not None and req.get("lon") is not None:
                    user = (float(req["lat"]), float(req["lon"]))
            except (ValueError, KeyError, TypeError):
                return self.reply(400, {"error": "bad request"})
            if len(q) < 3:
                return self.reply(200, {"results": [], "provider": provider.name, "ms": 0})
            try:
                results = provider.search(q, user, limit)
            except Exception:  # noqa: BLE001 - never echo the query in an error
                self.ms = (time.monotonic() - start) * 1000
                return self.reply(502, {"error": "provider failed"})
            self.ms = (time.monotonic() - start) * 1000
            self.reply(200, {"results": results, "provider": provider.name, "ms": round(self.ms)})

    return Handler


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--provider", choices=["ban-pack", "ign"], default="ban-pack")
    ap.add_argument("--packs", nargs="*", default=[])
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8787)
    a = ap.parse_args()
    provider = BanPackProvider(a.packs) if a.provider == "ban-pack" else IgnProvider()
    ThreadingHTTPServer((a.host, a.port), make_handler(provider)).serve_forever()


if __name__ == "__main__":
    main()
