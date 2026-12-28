#!/usr/bin/env python3
"""VoltNav online search complement, local prototype (docs/volt/ONLINE_SEARCH.md).

POST /v1/search {"q": "...", "lat": 49.89, "lon": 2.30, "limit": 5}
  -> {"results": [{"name", "address", "lat", "lon", "kind", "exact", "source", "source_date"}], "provider", "ms"}
GET /healthz -> {"ok": true, "provider": ..., "packs": ...}

Privacy: the query, the position and the client address are never written anywhere; the access log only holds
the method, the path, the status and the duration. Providers are replaceable (--provider ban-pack | ign).
Abuse limits: each client (a keyed hash of its address, in memory only) gets PER_CLIENT_BURST requests then
PER_CLIENT_RATE a second; all clients together send at most UPSTREAM_RATE requests a second to the IGN; over a
limit the answer is 429 at once. The IGN gets IGN_BUDGET_S seconds, then the answer is 504.
Standard library only. Meant to run as an unprivileged process with resource limits (run.sh).
"""
import argparse
import collections
import hashlib
import hmac
import json
import math
import os
import sqlite3
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ADDRESSES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "addresses")

MAX_BODY = 2048
MAX_QUERY = 120
MAX_LIMIT = 10
IGN_BUDGET_S = 1.5
UPSTREAM_RATE = 8.0
PER_CLIENT_RATE = 1.0
PER_CLIENT_BURST = 6
MAX_CLIENTS = 10000
# A client's fingerprint goes at most this long after its last request (privacy policy).
CLIENT_TTL_S = 60
MAX_UPSTREAM_BYTES = 256 * 1024


class ProviderSlow(Exception):
    pass


class TokenBucket:
    """rate tokens a second, at most burst kept; take() never waits."""

    def __init__(self, rate, burst, clock=time.monotonic):
        self.rate, self.burst, self.clock = rate, burst, clock
        self.tokens, self.at = float(burst), clock()
        self.lock = threading.Lock()

    def take(self):
        with self.lock:
            now = self.clock()
            self.tokens = min(self.burst, self.tokens + (now - self.at) * self.rate)
            self.at = now
            if self.tokens < 1:
                return False
            self.tokens -= 1
            return True


class SlidingWindow:
    """At most count requests in any window of window_s seconds (a token bucket would allow its burst on top of its
    rate: 16 in the first second for 8 a second)."""

    def __init__(self, count, window_s=1.0, clock=time.monotonic):
        self.count, self.window_s, self.clock = int(count), window_s, clock
        self.times = collections.deque()
        self.lock = threading.Lock()

    def take(self):
        with self.lock:
            now = self.clock()
            while self.times and now - self.times[0] >= self.window_s:
                self.times.popleft()
            if len(self.times) >= self.count:
                return False
            self.times.append(now)
            return True


class Limits:
    """Per-client and global request limits. A client is known only by an HMAC of its address with a key drawn at
    start and never stored, so nothing here can be read back as an address, and everything goes at restart."""

    def __init__(self, upstream_rate=UPSTREAM_RATE, client_rate=PER_CLIENT_RATE, client_burst=PER_CLIENT_BURST,
                 clock=time.monotonic):
        self.key = os.urandom(32)
        self.clock = clock
        self.client_rate, self.client_burst = client_rate, client_burst
        self.upstream = SlidingWindow(upstream_rate, 1.0, clock)
        self.clients = {}
        self.pruned_at = clock()
        self.lock = threading.Lock()

    def prune(self, older_than):
        self.clients = {k: b for k, b in self.clients.items() if b.at > older_than}

    def expire(self):
        """Forgets the clients idle for half the TTL, every half TTL: none is kept past CLIENT_TTL_S. Called by
        the server's loop even without requests (RelayServer.service_actions), and by each request."""
        with self.lock:
            self._expire(self.clock())

    def _expire(self, now):
        # One second of margin for the loop's 0.5 s polling.
        if now - self.pruned_at >= CLIENT_TTL_S / 2 - 1:
            self.prune(now - (CLIENT_TTL_S / 2 - 1))
            self.pruned_at = now

    def client(self, address):
        tag = hmac.new(self.key, address.encode(), hashlib.sha256).digest()[:16]
        with self.lock:
            now = self.clock()
            self._expire(now)
            bucket = self.clients.get(tag)
            if bucket is None:
                if len(self.clients) >= MAX_CLIENTS:
                    # A full bucket refills in burst/rate seconds: older idle clients carry no state worth keeping.
                    self.prune(now - self.client_burst / self.client_rate)
                    if len(self.clients) >= MAX_CLIENTS:
                        return False
                bucket = self.clients[tag] = TokenBucket(self.client_rate, self.client_burst, self.clock)
        return bucket.take()

    def allow(self, address):
        """The client's limit first, so that one client over its limit never spends the shared IGN budget."""
        return self.client(address) and self.upstream.take()


class BanPackProvider:
    """Searches pre-built BAN address packs (the same files as the phone), one SQLite connection per thread."""

    name = "ban-pack"

    def __init__(self, paths):
        # Imported here: the IGN deployment ships server.py alone.
        global search_ban_pack
        sys.path.insert(0, ADDRESSES)
        import search_ban_pack  # noqa: PLC0415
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
        start = time.monotonic()
        try:
            with urllib.request.urlopen(self.URL + "?" + urllib.parse.urlencode(params), timeout=IGN_BUDGET_S) as r:
                raw = r.read(MAX_UPSTREAM_BYTES + 1)
        except TimeoutError as e:
            raise ProviderSlow() from e
        except urllib.error.URLError as e:
            if isinstance(e.reason, TimeoutError):
                raise ProviderSlow() from e
            raise
        # The socket timeout bounds each read, not the sum: the budget is checked on the whole exchange.
        if time.monotonic() - start > IGN_BUDGET_S:
            raise ProviderSlow()
        if len(raw) > MAX_UPSTREAM_BYTES:
            raise ValueError("upstream answer too large")
        data = json.loads(raw)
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


def client_address(handler):
    """The relay listens on 127.0.0.1 behind Caddy, which sets X-Forwarded-For: its last entry is the address Caddy
    saw. Used only for the per-client limit, never written."""
    forwarded = handler.headers.get("X-Forwarded-For", "")
    return forwarded.rsplit(",", 1)[-1].strip() or handler.client_address[0]


def make_handler(provider, limits=None):
    limits = limits or Limits()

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
            if status == 429:
                self.send_header("Retry-After", "1")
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
            if not limits.allow(client_address(self)):
                return self.reply(429, {"error": "too many requests"})
            try:
                results = provider.search(q, user, limit)
            except ProviderSlow:
                self.ms = (time.monotonic() - start) * 1000
                return self.reply(504, {"error": "provider slow"})
            except Exception:  # noqa: BLE001 - never echo the query in an error
                self.ms = (time.monotonic() - start) * 1000
                return self.reply(502, {"error": "provider failed"})
            self.ms = (time.monotonic() - start) * 1000
            self.reply(200, {"results": results, "provider": provider.name, "ms": round(self.ms)})

    return Handler


class RelayServer(ThreadingHTTPServer):
    """serve_forever() calls service_actions() about every 0.5 s, requests or not: fingerprints expire on time
    even when nobody searches."""

    # The default backlog of 5 dropped simultaneous connections, which the client retried a second later.
    request_queue_size = 128
    daemon_threads = True

    def __init__(self, address, provider, limits):
        self.limits = limits
        super().__init__(address, make_handler(provider, limits))

    def service_actions(self):
        super().service_actions()
        self.limits.expire()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--provider", choices=["ban-pack", "ign"], default="ban-pack")
    ap.add_argument("--packs", nargs="*", default=[])
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8787)
    a = ap.parse_args()
    if a.provider == "ban-pack" and not a.packs:
        ap.error("--provider ban-pack needs --packs")
    provider = BanPackProvider(a.packs) if a.provider == "ban-pack" else IgnProvider()
    # One thread per request: small stacks keep many simultaneous ones within the memory limits.
    threading.stack_size(512 * 1024)
    RelayServer((a.host, a.port), provider, Limits()).serve_forever()


if __name__ == "__main__":
    main()
