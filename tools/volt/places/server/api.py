#!/usr/bin/env python3
"""VoltNav Places complementary search API (read-only, stateless, no personal data kept).

Endpoints (JSON, UTF-8), see docs/volt/places/API.md:
  GET  /v1/health
  POST /v1/search         {"q": "...", "lat": 50.1, "lon": 1.8, "limit": 20, "lang": "fr"}
  POST /v1/route-search   {"q": "...", "route": [[lat, lon], ...], "arrival": "2026-12-21T12:30:00"}
  GET  /v1/place/<vn id>
  GET  /v1/search?q=...   accepted for debugging only (positions in a URL end up in proxy logs; use POST)

Privacy: no request is logged with its text or position; the only log lines are start-up, errors without
payload and a per-minute counter. Positions are rounded to 3 decimals (~100 m) before use. Rate limit per client
address kept in memory only (address never written).
"""
from __future__ import annotations

import datetime as dt
import json
import os
import sys
import threading
import time
from collections import defaultdict
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.search import Engine  # noqa: E402

PACKS = os.environ.get("VOLT_PLACES_PACKS", "/data/packs")
MAX_BODY = 256 * 1024
RATE_PER_MIN = int(os.environ.get("VOLT_PLACES_RATE", "120"))
_local = threading.local()
_counter = defaultdict(int)
_buckets: dict = {}
_lock = threading.Lock()


def engine() -> Engine:
    e = getattr(_local, "engine", None)
    if e is None:
        e = _local.engine = Engine.from_dir(PACKS)
    return e


def r3(x):
    return None if x is None else round(float(x), 3)


def result_json(r) -> dict:
    d = {"id": r.sid, "name": r.name, "category": r.cat, "label": r.label, "lat": round(r.lat, 6),
         "lon": round(r.lon, 6), "address": r.address, "city": r.city, "sources": r.sources, "flags": r.flags,
         "status": r.status, "confidence": r.conf, "score": r.score, "brand": r.brand}
    if r.distance_m is not None:
        d["distance_m"] = round(r.distance_m)
    if r.route_km is not None:
        d["route_km"] = r.route_km
        d["detour_min"] = r.detour_min
        d["detour_estimated"] = r.detour_estimated
    if r.open_state is not None or r.hours:
        d["open"] = r.open_state
        d["opening_hours"] = r.hours
    if r.access:
        d["access"] = r.access
    return d


def allowed(addr: str) -> bool:
    now = time.monotonic()
    with _lock:
        tokens, last = _buckets.get(addr, (RATE_PER_MIN, now))
        tokens = min(RATE_PER_MIN, tokens + (now - last) * RATE_PER_MIN / 60)
        if tokens < 1:
            _buckets[addr] = (tokens, now)
            return False
        _buckets[addr] = (tokens - 1, now)
        if len(_buckets) > 50000:
            _buckets.clear()
        return True


class Handler(BaseHTTPRequestHandler):
    server_version = "VoltNavPlaces/1"
    sys_version = ""

    def log_message(self, fmt, *args):  # no access log: queries and positions are personal data
        pass

    def _send(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _search(self, p: dict):
        q = str(p.get("q") or "").strip()[:200]
        if not q:
            return self._send(400, {"error": "q required"})
        limit = max(1, min(50, int(p.get("limit") or 20)))
        t = time.perf_counter()
        route = p.get("route")
        if route:
            route = [(r3(a), r3(b)) for a, b in route[:5000]]
        arrival = None
        if p.get("arrival"):
            try:
                arrival = dt.datetime.fromisoformat(str(p["arrival"]))
            except ValueError:
                return self._send(400, {"error": "arrival: ISO 8601 expected"})
        res = engine().search(q, r3(p.get("lat")), r3(p.get("lon")), limit=limit, route=route, arrival=arrival)
        _counter["search"] += 1
        return self._send(200, {"results": [result_json(r) for r in res],
                                "took_ms": round((time.perf_counter() - t) * 1000, 1),
                                "attribution": sorted({pk.meta.get("attribution", "") for pk in engine().packs})})

    def _client(self) -> str:
        # Behind Caddy every request comes from the proxy: rate-limit on the forwarded client address (kept in
        # memory only, never logged). The container port is not published, so the header cannot be forged.
        fwd = self.headers.get("X-Forwarded-For")
        return fwd.split(",")[0].strip() if fwd else self.client_address[0]

    def do_GET(self):
        if not allowed(self._client()):
            return self._send(429, {"error": "rate limited"})
        path, _, qs = self.path.partition("?")
        if path == "/v1/health":
            e = engine()
            return self._send(200, {"ok": True, "packs": [
                {"file": os.path.basename(p.path), "kind": p.kind, "zone": p.zone, "version": p.meta.get("version"),
                 "source_date": p.meta.get("source_date"), "places": p.meta.get("places")} for p in e.packs]})
        if path == "/v1/search":
            from urllib.parse import parse_qs
            p = {k: v[0] for k, v in parse_qs(qs).items()}
            try:
                return self._search(p)
            except (TypeError, ValueError):
                return self._send(400, {"error": "bad parameters"})
        if path.startswith("/v1/place/"):
            vid = path[len("/v1/place/"):]
            e = engine()
            for pk in e.core + e.osm:
                row = pk.db.execute("SELECT name, cat, label, lat, lon, address, city, sources, flags, status, conf, "
                                    "brand, phone, website, hours FROM place WHERE sid = ?", (vid,)).fetchone()
                if row:
                    keys = ("name", "category", "label", "lat", "lon", "address", "city", "sources", "flags",
                            "status", "confidence", "brand", "phone", "website", "opening_hours")
                    d = dict(zip(keys, row), id=vid)
                    d["facts"] = {k: {"value": v, "source": s} for k, (v, s) in e._attrs(vid).items()}
                    d["access"] = e._access(vid)
                    return self._send(200, d)
            alias = None
            for pk in e.core:
                r = pk.db.execute("SELECT new FROM alias WHERE old = ?", (vid,)).fetchone()
                alias = alias or (r and r[0])
            return self._send(404 if not alias else 301, {"error": "unknown id", "replaced_by": alias})
        return self._send(404, {"error": "not found"})

    def do_POST(self):
        if not allowed(self._client()):
            return self._send(429, {"error": "rate limited"})
        n = int(self.headers.get("Content-Length") or 0)
        if n <= 0 or n > MAX_BODY:
            return self._send(413, {"error": "body size"})
        try:
            p = json.loads(self.rfile.read(n))
        except ValueError:
            return self._send(400, {"error": "json"})
        if self.path in ("/v1/search", "/v1/route-search"):
            try:
                return self._search(p)
            except (TypeError, ValueError):
                return self._send(400, {"error": "bad parameters"})
        return self._send(404, {"error": "not found"})


def main():
    port = int(os.environ.get("PORT", "8080"))
    srv = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    srv.daemon_threads = True
    print(f"VoltNav Places API on :{port}, packs {PACKS}: {len(engine().packs)} files", flush=True)

    def stats():
        while True:
            time.sleep(60)
            if _counter:
                print(f"requests/min search={_counter['search']}", flush=True)
                _counter.clear()
    threading.Thread(target=stats, daemon=True).start()
    srv.serve_forever()


if __name__ == "__main__":
    main()
