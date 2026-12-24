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
import corpus
import health
import report
import tombstone
from store import DATA_CLASSES, BadRequest, Store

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
            return 200, self.store.ingest(client["id"], body, authenticated=True), None
        if method == "POST" and parts == ["crash-reports"]:
            if role != "device":
                return 403, {"error": "device token required"}, None
            return 200, self.store.add_crash_reports(client["id"], body, authenticated=True), None
        if method == "DELETE" and parts == ["me", "data"]:
            if role != "device":
                return 403, {"error": "device token required"}, None
            return 200, {"deleted_events": self.store.delete_device_data(client["id"])}, None
        if parts == ["me", "consents"] and method in ("GET", "POST"):
            if role != "device":
                return 403, {"error": "device token required"}, None
            if method == "POST":
                return 200, self.store.set_consents(client["id"], body), None
            return 200, {"levels": self.store.levels(client["id"]), "history": self.store.consents(client["id"])}, None
        if method == "GET" and parts == ["me", "export"]:
            if role != "device":
                return 403, {"error": "device token required"}, None
            return 200, "".join(x + "\n" for x in self.store.export_device(client["id"])), "application/x-ndjson"
        if role == "provisioner":
            return self.provision(method, parts, query, client, body)
        if method == "GET" and parts == ["corpus"]:
            if role not in ("tests", "admin"):
                return 403, {"error": "tests token required"}, None
            return 200, corpus.read(self.store), None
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

    def provision(self, method, parts, query, client, body):
        """The tester programme creates and ends device accesses. It can neither read a record nor touch another's."""
        if method == "POST" and parts == ["clients"]:
            label = body.get("label") if isinstance(body, dict) else None
            if not isinstance(label, str) or not SID_RE.match(label):
                raise BadRequest("label must be a device id")
            cid, token = self.store.add_client(label, "device", made_by=client["id"])
            return 200, {"id": cid, "token": token}, None
        if method == "POST" and len(parts) == 3 and parts[0] == "clients" and parts[2] == "programme-end":
            since = body.get("since") if isinstance(body, dict) else None
            if isinstance(since, bool) or not isinstance(since, int):
                raise BadRequest("since must be an integer")
            if self.store.made_by(parts[1]) != client["id"]:
                return 404, {"error": "unknown client"}, None
            self.store.end_programme(parts[1], since)
            return 200, {"ended": True}, None
        if method == "DELETE" and len(parts) == 2 and parts[0] == "clients":
            if self.store.made_by(parts[1]) != client["id"]:
                return 404, {"error": "unknown client"}, None
            self.store.revoke_client(parts[1])
            erased = self.store.forget_device(parts[1]) if (query.get("erase") or [""])[0] == "1" else 0
            return 200, {"revoked": True, "deleted_events": erased}, None
        # By phone: every client it ever had here, those already withdrawn included. This is what an erasure uses.
        if method == "GET" and parts == ["clients"]:
            return 200, {"clients": self.store.provisioned()}, None
        if len(parts) >= 2 and parts[0] == "phones" and SID_RE.match(parts[1]):
            mine = [c["id"] for c in self.store.provisioned(parts[1])]
            if method == "DELETE" and len(parts) == 2:
                for cid in mine:
                    self.store.revoke_client(cid)
                erase = (query.get("erase") or [""])[0] == "1"
                return 200, {"clients": len(mine), "deleted_events": sum(self.store.forget_device(c) for c in mine) if erase else 0}, None
            if method == "POST" and parts[2:] == ["programme-end"]:
                since = body.get("since") if isinstance(body, dict) else None
                if isinstance(since, bool) or not isinstance(since, int):
                    raise BadRequest("since must be an integer")
                for cid in mine:
                    self.store.end_programme(cid, since)
                return 200, {"clients": len(mine)}, None
        return 403, {"error": "not allowed for a provisioner"}, None

    def get(self, parts, q):
        st = self.store
        one = lambda k, d=None: (q.get(k) or [d])[0]  # noqa: E731
        fmt = one("format", "json")
        data = one("data", "real")
        classes = DATA_CLASSES if data == "all" else tuple(c for c in data.split(",") if c in DATA_CLASSES) or ("real",)
        if parts == ["stats"]:
            return 200, st.stats(classes), None
        if parts == ["schema"]:
            with open(os.path.join(HERE, "event_schema.json"), encoding="utf-8") as f:
                return 200, json.load(f), None
        if parts == ["openapi.json"]:
            with open(os.path.join(HERE, "openapi.json"), encoding="utf-8") as f:
                return 200, json.load(f), None
        if parts == ["sessions"]:
            rows = st.sessions(one("device"), one("vehicle"), one("version"), one("since"), one("limit", 200), classes)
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
            if rest == ["memory"]:
                return 200, analysis.memory_series(evs), None
            if rest == ["report.md"]:
                return 200, report.session_report(s, evs), "text/markdown; charset=utf-8"
            return 404, {"error": "not found"}, None
        if parts == ["trips"]:
            return self.table(st.trips(one("vehicle"), one("engine"), one("limit", 500), classes), fmt)
        if len(parts) == 2 and parts[0] == "trips":
            trip = st.trip(parts[1])
            if not trip:
                return 404, {"error": "unknown trip"}, None
            evs = st.trip_events(trip)
            return 200, {"trip": trip, "track": analysis.track(evs), "energy": analysis.energy(evs),
                         "predictions": analysis.predictions(evs),
                         "charges": [{"start_ms": a, "end_ms": b, "pts": round(p, 1)}
                                     for a, b, p in analysis.charges(analysis._measured_soc(evs))]}, None
        if parts == ["crashes"]:
            return self.table(st.crashes(one("limit", 200), classes), fmt)
        if parts == ["crash-reports"]:
            return self.table(st.crash_reports(one("limit", 200)), fmt)
        if len(parts) in (3, 4) and parts[0] == "crash-reports":
            r = st.crash_report(parts[1], parts[2])
            if not r:
                return 404, {"error": "unknown crash report"}, None
            if len(parts) == 3:
                return 200, r, None
            if parts[3] == "text":
                t = r["report"].get("tombstone")
                body = (tombstone.to_text(t) + "\n") if t else ""
                rep, tail = r["report"], ""
                if rep.get("app_build_ids"):
                    tail += "\n--- App build ids (the build that crashed) ---\n" + "".join(
                        "%s %s\n" % kv for kv in sorted(rep["app_build_ids"].items()))
                for key, title in (("native_log", "Native log before the abort"),
                                   ("app_breadcrumbs", "Diagnostics breadcrumbs"),
                                   ("breadcrumbs", "VoltNav records before the exit")):
                    if rep.get(key):
                        tail += "\n--- %s ---\n%s\n" % (title, rep[key])
                return 200, body + r["report"].get("exit_text", "") + tail, "text/plain; charset=utf-8"
            if parts[3] == "tombstone.pb":
                raw = st.crash_tombstone(parts[1], parts[2])
                return (200, raw, "application/octet-stream") if raw else (404, {"error": "no tombstone"}, None)
            return 404, {"error": "not found"}, None
        if parts == ["analysis", "crash-groups"]:
            return self.table(analysis.crash_groups(st.crashes(2000, classes), st.crash_reports(2000)), fmt)
        trips = lambda: st.trips(limit=5000, classes=classes)  # noqa: E731
        if parts == ["analysis", "prediction-errors"]:
            group = tuple(g for g in (one("group", "vehicle,engine_version")).split(",")
                          if g in ("vehicle", "vehicle_profile", "engine_version", "app_version", "evidence"))
            return self.table(analysis.prediction_errors(trips(), group or ("vehicle",)), fmt)
        if parts == ["analysis", "error-trend"]:
            return self.table(analysis.error_trend(trips()), fmt)
        if parts == ["analysis", "conditions"]:
            return self.table(analysis.conditions(trips()), fmt)
        if parts == ["analysis", "trip-types"]:
            return self.table(analysis.by_trip_type(trips()), fmt)
        if parts == ["analysis", "memory"]:
            return self.table(analysis.memory(self.with_version(["memory"], one("since"), classes)), fmt)
        if parts == ["analysis", "android-auto"]:
            types = ["aa_connect", "aa_disconnect", "crash", "app_exit"]
            return self.table(analysis.android_auto(self.with_version(types, one("since"), classes)), fmt)
        if parts == ["analysis", "telemetry-cost"]:
            return self.table(analysis.telemetry_cost(self.with_version(["queue"], one("since"), classes)), fmt)
        if parts == ["analysis", "performance"]:
            evs = self.with_version(["perf", "memory", "gfx_error", "error"], one("since"), classes)
            return self.table(analysis.performance(evs), fmt)
        if parts == ["analysis", "obd"]:
            return 200, analysis.obd(self.with_version(["obd_link", "obd_sample"], one("since"), classes)), None
        if parts in (["analysis", "release-health"], ["analysis", "health"]):
            key = "version_code" if parts[1] == "release-health" else one("group", "version_code")
            if key not in health.GROUPS:
                return 400, {"error": "unknown group"}, None
            sessions = st.sessions(since=one("since"), limit=1000, classes=classes)
            evs = st.events(types=health.TYPES, since=one("since"), limit=200000)
            return self.table(health.by_group(sessions, evs, trips(), key), fmt)
        if parts == ["analysis", "sheets"]:
            ids = [c for c in (one("clients") or "").split(",") if SID_RE.match(c)][:200]
            return 200, [s for s in (health.sheet(st, c, one("detail") == "1") for c in ids) if s], None
        if parts == ["analysis", "versions"]:
            return self.table(analysis.versions(st.sessions(limit=1000, classes=classes), trips()), fmt)
        if parts == ["report.md"]:
            return 200, report.global_report(st, one("since"), classes), "text/markdown; charset=utf-8"
        return 404, {"error": "not found"}, None

    def with_version(self, types, since, classes=("real",)):
        """Records of the given types from sessions of the given data classes, each with its app version."""
        versions = {s["sid"]: s.get("app_version") for s in self.store.sessions(limit=1000, classes=classes)}
        evs = self.store.events(types=types, since=since, limit=200000)
        out = []
        for e in evs:
            if e["sid"] in versions:
                e["app_version"] = versions[e["sid"]]
                out.append(e)
        return out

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

        def log_message(self, fmt, *args):
            """Kind of request only: a session, trip or device id in the path would outlive its deletion."""
            route = "/".join(urlparse(self.path).path.split("/")[:3])
            sys.stderr.write("%s %s %s\n" % (time.strftime("%Y-%m-%dT%H:%M:%S"), self.command, route))

        def send(self, status, payload, ctype=None):
            if isinstance(payload, (dict, list)):
                data, ctype = json.dumps(payload, ensure_ascii=False).encode(), "application/json; charset=utf-8"
            else:
                data = payload if isinstance(payload, bytes) else payload.encode()
            gz = "gzip" in (self.headers.get("Accept-Encoding") or "") and len(data) > 1024
            if gz:
                data = gzip.compress(data, 5)
            # An answer given before the request body was read (401, 413, bad Content-Length...) must close the
            # connection: on a kept-alive one, the unread bytes would be parsed as the next request (RFC 9112 §9.3).
            close = self.unread_body()
            if close:
                self.close_connection = True
            self.send_response(status)
            if close:
                self.send_header("Connection", "close")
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

        def unread_body(self):
            if getattr(self, "body_read", False):
                return False
            if self.headers.get("Transfer-Encoding"):
                return True  # chunked bodies are never read
            length = (self.headers.get("Content-Length") or "0").strip()
            return length != "0"

        def body(self):
            try:
                n = int(self.headers.get("Content-Length") or 0)
            except ValueError:
                raise BadRequest("bad Content-Length") from None
            if self.headers.get("Transfer-Encoding"):
                raise BadRequest("chunked bodies are not accepted, send Content-Length")
            if n < 0 or n > MAX_BODY:
                raise PayloadTooLarge()
            raw = self.rfile.read(n) if n else b""
            self.body_read = len(raw) == n
            if not self.body_read:
                raise BadRequest("body shorter than Content-Length")
            if (self.headers.get("Content-Encoding") or "").lower() == "gzip":
                d = gzip.GzipFile(fileobj=io.BytesIO(raw))
                raw = d.read(MAX_INFLATED + 1)
                if len(raw) > MAX_INFLATED:
                    raise PayloadTooLarge()
            return json.loads(raw.decode("utf-8")) if raw else None

        def handle_any(self, method):
            self.body_read = False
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
                if c and c["role"] == "provisioner" and self.headers.get("X-Forwarded-For"):
                    c = None  # only from the private Docker network, never through the public proxy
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
