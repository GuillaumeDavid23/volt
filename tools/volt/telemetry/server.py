"""VoltNav test telemetry server (standard library only).

Ingestion for test phones, read-only API for the dashboard and development agents, admin deletion.
Configuration by environment (see README.md):
  DB_PATH=/data/telemetry.db  LISTEN_HOST=0.0.0.0  PORT=8090  RETENTION_DAYS=30
  TLS_CERT / TLS_KEY (optional: HTTPS without Tailscale)  MAX_BODY_BYTES=4194304
Public exposure behind a reverse proxy (deploy/compose.public.yaml):
  TRUST_PROXY=1 (client address = X-Forwarded-For set by the proxy)  RATE_PER_MIN=120 (0 = off, default)
  AUTH_FAILURES_MAX=10 (per address and 10 min, then 15 min ban)  ADMIN_HTTP=0 (deletions only via manage.py)
"""

import csv
import gzip
import io
import json
import os
import re
import ssl
import sys
import threading
import time
import traceback
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

import analysis
import report
from store import BadRequest, Store

HERE = os.path.dirname(os.path.abspath(__file__))
DASHBOARD = os.path.join(HERE, "dashboard")
STATIC = {"/": ("index.html", "text/html; charset=utf-8"), "/app.js": ("app.js", "text/javascript; charset=utf-8"),
          "/style.css": ("style.css", "text/css; charset=utf-8")}
MAX_BODY = int(os.environ.get("MAX_BODY_BYTES", 4 * 1024 * 1024))
MAX_INFLATED = 8 * MAX_BODY
SID_RE = re.compile(r"^[A-Za-z0-9_.:-]{1,64}$")
READ_ROLES = ("reader", "admin")


class Limiter:
    """Per-address request budget and brute-force guard, in memory (one process)."""

    FAIL_WINDOW_S = 600
    BAN_S = 900

    def __init__(self, per_min=120, max_failures=10, clock=time.monotonic):
        self.per_min, self.max_failures, self.clock = per_min, max_failures, clock
        self.lock = threading.Lock()
        self.buckets = {}   # addr -> [tokens, last]
        self.failures = {}  # addr -> [count, window_start, banned_until]

    def allow(self, addr):
        now = self.clock()
        with self.lock:
            self.gc(now)
            f = self.failures.get(addr)
            if f and f[2] > now:
                return False
            tokens, last = self.buckets.get(addr, (float(self.per_min), now))
            tokens = min(float(self.per_min), tokens + (now - last) * self.per_min / 60.0)
            if tokens < 1:
                self.buckets[addr] = [tokens, now]
                return False
            self.buckets[addr] = [tokens - 1, now]
            return True

    def failed_auth(self, addr):
        now = self.clock()
        with self.lock:
            f = self.failures.get(addr)
            if not f or now - f[1] > self.FAIL_WINDOW_S:
                f = self.failures[addr] = [0, now, 0.0]
            f[0] += 1
            if f[0] >= self.max_failures:
                f[2] = now + self.BAN_S

    def gc(self, now):
        if len(self.buckets) + len(self.failures) < 10000:
            return
        self.buckets = {a: b for a, b in self.buckets.items() if now - b[1] < 60}
        self.failures = {a: f for a, f in self.failures.items() if f[2] > now or now - f[1] < self.FAIL_WINDOW_S}


class Api:
    def __init__(self, store, admin_http=True):
        self.store = store
        self.admin_http = admin_http

    def route(self, method, path, query, client, body):
        """Returns (status, payload, content_type). payload is a dict/list (JSON) or str/bytes."""
        role = client["role"] if client else None
        parts = [p for p in path.split("/") if p]
        if parts[:1] != ["v1"]:
            return 404, {"error": "not found"}, None
        parts = parts[1:]
        if method == "POST" and parts == ["ingest"]:
            if role != "device":
                return 403, {"error": "device token required"}, None
            return 200, self.store.ingest(client["id"], body), None
        if method == "DELETE" and parts == ["me", "data"]:
            if role != "device":
                return 403, {"error": "device token required"}, None
            return 200, {"deleted_events": self.store.delete_device_data(client["id"])}, None
        if method == "GET" and parts == ["me"]:
            return 200, {"id": client["id"], "label": client["label"], "role": role,
                         "retention_days": self.store.retention_days}, None
        if method == "DELETE":
            if not self.admin_http:
                return 403, {"error": "admin deletions are disabled over HTTP, use manage.py on the server"}, None
            if role != "admin":
                return 403, {"error": "admin token required"}, None
            if len(parts) == 2 and parts[0] == "sessions" and SID_RE.match(parts[1]):
                return 200, {"deleted_events": self.store.delete_session(parts[1])}, None
            if len(parts) == 3 and parts[0] == "devices" and parts[2] == "data":
                return 200, {"deleted_events": self.store.delete_device_data(parts[1])}, None
            return 404, {"error": "not found"}, None
        if method != "GET":
            return 405, {"error": "method not allowed"}, None
        if role not in READ_ROLES:
            return 403, {"error": "reader or admin token required"}, None
        return self.get(parts, query)

    def get(self, parts, q):
        st = self.store
        one = lambda k, d=None: (q.get(k) or [d])[0]  # noqa: E731
        fmt = one("format", "json")
        if parts == ["stats"]:
            return 200, st.stats(), None
        if parts == ["schema"]:
            with open(os.path.join(HERE, "event_schema.json"), encoding="utf-8") as f:
                return 200, json.load(f), None
        if parts == ["openapi.json"]:
            with open(os.path.join(HERE, "openapi.json"), encoding="utf-8") as f:
                return 200, json.load(f), None
        if parts == ["sessions"]:
            rows = st.sessions(one("device"), one("vehicle"), one("version"), one("since"), one("limit", 200))
            return self.table(rows, fmt)
        if len(parts) >= 2 and parts[0] == "sessions":
            sid = parts[1]
            if not SID_RE.match(sid):
                return 400, {"error": "bad session id"}, None
            s = st.session(sid)
            if not s:
                return 404, {"error": "unknown session"}, None
            rest = parts[2:]
            if rest == []:
                return 200, s, None
            types = one("type").split(",") if one("type") else None
            if rest == ["events"]:
                evs = st.events(sid, types, one("trip"), one("since"), one("until"), one("limit", 20000))
                return self.events_out(evs, fmt)
            evs = st.events(sid, trip=one("trip"))
            if rest == ["track"]:
                return 200, analysis.track(evs), None
            if rest == ["energy"]:
                return 200, analysis.energy(evs), None
            if rest == ["obd"]:
                return 200, analysis.obd(evs), None
            if rest == ["report.md"]:
                return 200, report.session_report(s, evs), "text/markdown; charset=utf-8"
            return 404, {"error": "not found"}, None
        if parts == ["trips"]:
            return self.table(st.trips(one("vehicle"), one("engine"), one("limit", 500)), fmt)
        if len(parts) == 2 and parts[0] == "trips":
            evs = st.events(trip=parts[1])
            trips = [t for t in st.trips(limit=5000) if t["trip"] == parts[1]]
            if not trips:
                return 404, {"error": "unknown trip"}, None
            return 200, {"trip": trips[0], "track": analysis.track(evs), "energy": analysis.energy(evs)}, None
        if parts == ["crashes"]:
            return self.table(st.crashes(one("limit", 200)), fmt)
        if parts == ["analysis", "prediction-errors"]:
            group = tuple(g for g in (one("group", "vehicle,engine_version")).split(",")
                          if g in ("vehicle", "vehicle_profile", "engine_version", "app_version"))
            return self.table(analysis.prediction_errors(st.trips(limit=5000), group or ("vehicle",)), fmt)
        if parts == ["analysis", "performance"]:
            return self.table(analysis.performance(self.with_version(["perf", "memory", "gfx_error", "error"], one("since"))), fmt)
        if parts == ["analysis", "obd"]:
            return 200, analysis.obd(st.events(types=["obd_link", "obd_sample"], since=one("since"), limit=200000)), None
        if parts == ["analysis", "versions"]:
            return self.table(analysis.versions(st.sessions(limit=1000), st.trips(limit=5000)), fmt)
        if parts == ["report.md"]:
            return 200, report.global_report(st, one("since")), "text/markdown; charset=utf-8"
        return 404, {"error": "not found"}, None

    def with_version(self, types, since):
        versions = {s["sid"]: s.get("app_version") for s in self.store.sessions(limit=1000)}
        evs = self.store.events(types=types, since=since, limit=200000)
        for e in evs:
            e["app_version"] = versions.get(e["sid"])
        return evs

    @staticmethod
    def table(rows, fmt):
        if fmt == "csv":
            return 200, to_csv(rows), "text/csv; charset=utf-8"
        return 200, rows, None

    @staticmethod
    def events_out(evs, fmt):
        if fmt == "csv":
            flat = [{"t": e["t"], "type": e["type"], "seq": e["seq"], "trip": e["trip"],
                     **{k: (json.dumps(v) if isinstance(v, (dict, list)) else v) for k, v in e["f"].items()}}
                    for e in evs]
            return 200, to_csv(flat), "text/csv; charset=utf-8"
        if fmt == "ndjson":
            return 200, "".join(json.dumps(e, ensure_ascii=False) + "\n" for e in evs), "application/x-ndjson"
        return 200, evs, None


def to_csv(rows):
    cols = []
    for r in rows:
        for k in r:
            if k not in cols:
                cols.append(k)
    out = io.StringIO()
    w = csv.DictWriter(out, fieldnames=cols, extrasaction="ignore")
    w.writeheader()
    for r in rows:
        w.writerow({k: (json.dumps(v, ensure_ascii=False) if isinstance(v, (dict, list)) else v) for k, v in r.items()})
    return out.getvalue()


def make_handler(api, limiter=None, trust_proxy=False):
    class Handler(BaseHTTPRequestHandler):
        server_version = "VoltTelemetry/1"
        protocol_version = "HTTP/1.1"
        timeout = 30  # slow clients cannot hold a thread forever

        def addr(self):
            if trust_proxy:
                fwd = (self.headers.get("X-Forwarded-For") or "").split(",")[-1].strip()
                if fwd:
                    return fwd
            return self.client_address[0]

        def log_message(self, fmt, *args):  # no query strings, no tokens in logs
            sys.stderr.write("%s %s %s\n" % (time.strftime("%Y-%m-%dT%H:%M:%S"), self.command, urlparse(self.path).path))

        def send(self, status, payload, ctype=None):
            if isinstance(payload, (dict, list)):
                data, ctype = json.dumps(payload, ensure_ascii=False).encode(), "application/json; charset=utf-8"
            else:
                data = payload if isinstance(payload, bytes) else payload.encode()
            gz = "gzip" in (self.headers.get("Accept-Encoding") or "") and len(data) > 1024
            if gz:
                data = gzip.compress(data, 5)
            self.send_response(status)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("Content-Security-Policy",
                             "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; frame-ancestors 'none'")
            if gz:
                self.send_header("Content-Encoding", "gzip")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)

        def client(self):
            auth = self.headers.get("Authorization") or ""
            token = auth[7:].strip() if auth.lower().startswith("bearer ") else None
            c = api.store.authenticate(token)
            if c:
                api.store.touch_client(c["id"])
            return c

        def body(self):
            n = int(self.headers.get("Content-Length") or 0)
            if n < 0 or n > MAX_BODY:
                raise PayloadTooLarge()
            raw = self.rfile.read(n) if n else b""
            if (self.headers.get("Content-Encoding") or "").lower() == "gzip":
                d = gzip.GzipFile(fileobj=io.BytesIO(raw))
                raw = d.read(MAX_INFLATED + 1)
                if len(raw) > MAX_INFLATED:
                    raise PayloadTooLarge()
            return json.loads(raw.decode("utf-8")) if raw else None

        def handle_any(self, method):
            u = urlparse(self.path)
            try:
                if method == "GET" and u.path == "/healthz":
                    return self.send(200, {"ok": True})
                addr = self.addr()
                if limiter and not limiter.allow(addr):
                    self.close_connection = True
                    return self.send(429, {"error": "too many requests"})
                if method == "GET" and u.path in STATIC:
                    name, ctype = STATIC[u.path]
                    with open(os.path.join(DASHBOARD, name), "rb") as f:
                        return self.send(200, f.read(), ctype)
                c = self.client()
                if not c:
                    if limiter:
                        limiter.failed_auth(addr)
                    return self.send(401, {"error": "missing or invalid token"})
                body = self.body() if method == "POST" else None
                status, payload, ctype = api.route(method, u.path, parse_qs(u.query), c, body)
                self.send(status, payload, ctype)
            except PayloadTooLarge:
                self.send(413, {"error": "body too large (max %d bytes, %d inflated)" % (MAX_BODY, MAX_INFLATED)})
            except (BadRequest, ValueError, UnicodeDecodeError, OSError) as e:
                self.send(400, {"error": str(e)[:200]})
            except Exception:  # noqa: BLE001
                traceback.print_exc()
                self.send(500, {"error": "internal error"})

        def do_GET(self):  # noqa: N802
            self.handle_any("GET")

        def do_POST(self):  # noqa: N802
            self.handle_any("POST")

        def do_DELETE(self):  # noqa: N802
            self.handle_any("DELETE")

    return Handler


class PayloadTooLarge(Exception):
    pass


def purge_loop(store, interval_s=3600):
    while True:
        try:
            n = store.purge()
            if n:
                sys.stderr.write("purge: %d events older than %d days deleted\n" % (n, store.retention_days))
        except Exception:  # noqa: BLE001
            traceback.print_exc()
        time.sleep(interval_s)


def main():
    days = int(os.environ.get("RETENTION_DAYS", "30"))
    if not 1 <= days <= 365:
        sys.exit("RETENTION_DAYS must be between 1 and 365")
    store = Store(os.environ.get("DB_PATH", "/data/telemetry.db"), days)
    threading.Thread(target=purge_loop, args=(store,), daemon=True).start()
    host, port = os.environ.get("LISTEN_HOST", "127.0.0.1"), int(os.environ.get("PORT", "8090"))
    rate = int(os.environ.get("RATE_PER_MIN", "0"))  # 0 = off (tailnet only: every client shares the proxy address)
    limiter = Limiter(rate, int(os.environ.get("AUTH_FAILURES_MAX", "10"))) if rate > 0 else None
    api = Api(store, admin_http=os.environ.get("ADMIN_HTTP", "1") == "1")
    trust_proxy = os.environ.get("TRUST_PROXY", "0") == "1"
    httpd = ThreadingHTTPServer((host, port), make_handler(api, limiter, trust_proxy))
    cert, key = os.environ.get("TLS_CERT"), os.environ.get("TLS_KEY")
    if cert and key:
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(cert, key)
        httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    sys.stderr.write("telemetry server on %s:%d (retention %d days, %s, proxy %s, admin http %s, %d req/min)\n"
                     % (host, port, days, "TLS" if cert else "HTTP", trust_proxy, api.admin_http, rate))
    httpd.serve_forever()


if __name__ == "__main__":
    main()
