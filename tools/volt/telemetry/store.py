"""VoltNav test telemetry: SQLite storage, ingestion and analyses (standard library only).

Data model (docs/volt/TEST_TELEMETRY.md):
- clients: device, reader and admin tokens (SHA-256 only, never the token itself).
- events: one row per record sent by the app, JSON fields in `f`, unique per (device, id) so a re-sent batch
  creates no duplicate.
- sessions / trips: summaries maintained at ingestion, so lists stay fast without scanning events.
"""

import hashlib
import json
import math
import re
import secrets
import sqlite3
import threading
import time

SCHEMA_VERSION = 1
MAX_EVENTS_PER_BATCH = 5000
MAX_FIELDS_BYTES = 64 * 1024
TYPE_RE = re.compile(r"^[a-z][a-z0-9_.]{0,47}$")
KEY_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]{0,47}$")
# Same list as TelemetryPolicy.DENIED_WORDS in the app: enforced again here in case an old or modified app sends them.
DENIED_WORDS = {
    "token", "secret", "password", "passwd", "pwd", "auth", "cookie", "apikey", "credential",
    "email", "mail", "phone", "address", "addr", "street", "postcode", "zip",
    "favorite", "favourite", "bookmark", "home", "work", "query", "search",
    "name", "firstname", "lastname", "username", "owner", "contact",
    "vin", "plate", "imei", "serial", "mac", "ssid", "bssid",
}
ROLES = ("device", "reader", "admin")
EARLIEST_MS = 1735689600000  # 2025-01-01: older timestamps are a wrong phone clock
DAY_MS = 86400000

SCHEMA = """
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE IF NOT EXISTS clients(
  id TEXT PRIMARY KEY, label TEXT NOT NULL, role TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
  created_ms INTEGER NOT NULL, revoked_ms INTEGER, last_seen_ms INTEGER);
CREATE TABLE IF NOT EXISTS sessions(
  sid TEXT PRIMARY KEY, device TEXT NOT NULL, first_ms INTEGER, last_ms INTEGER, received_ms INTEGER,
  app_version TEXT, commit_sha TEXT, build_type TEXT, engine_version TEXT, vehicle TEXT, vehicle_profile TEXT,
  usable_kwh REAL, phone_model TEXT, android_sdk INTEGER, location TEXT, ended_reason TEXT,
  n_events INTEGER NOT NULL DEFAULT 0, n_crashes INTEGER NOT NULL DEFAULT 0, n_errors INTEGER NOT NULL DEFAULT 0,
  n_aa INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS sessions_device ON sessions(device, first_ms);
CREATE TABLE IF NOT EXISTS events(
  device TEXT NOT NULL, id TEXT NOT NULL, sid TEXT NOT NULL, seq INTEGER, t INTEGER NOT NULL, type TEXT NOT NULL,
  trip TEXT, f TEXT NOT NULL, received_ms INTEGER NOT NULL, PRIMARY KEY(device, id)) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS events_sid_t ON events(sid, t);
CREATE INDEX IF NOT EXISTS events_type_t ON events(type, t);
CREATE INDEX IF NOT EXISTS events_trip ON events(trip, t) WHERE trip IS NOT NULL;
CREATE INDEX IF NOT EXISTS events_received ON events(received_ms);
CREATE TABLE IF NOT EXISTS trips(
  trip TEXT PRIMARY KEY, sid TEXT NOT NULL, device TEXT NOT NULL, start_ms INTEGER, end_ms INTEGER,
  vehicle TEXT, vehicle_profile TEXT, engine_version TEXT, app_version TEXT, soh_pct REAL, usable_kwh REAL,
  soc_start_pct REAL, soc_end_pct REAL, soc_pred_end_pct REAL, soc_pred_prudent_pct REAL, distance_m REAL,
  duration_ms INTEGER, temp_c REAL, n_recalc INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS trips_start ON trips(start_ms);
"""


def now_ms():
    return int(time.time() * 1000)


def hash_token(token):
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def _words(key):
    return [w for w in re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", key).lower().split("_") if w]


def allowed_key(key):
    return isinstance(key, str) and bool(KEY_RE.match(key)) and not any(w in DENIED_WORDS for w in _words(key))


def clean_fields(f, precise, depth=1):
    """Server-side privacy filter (second line of defence after the app)."""
    out = {}
    for k, v in f.items():
        if not allowed_key(k):
            continue
        if k in ("lat", "lon"):
            if depth > 1 or not isinstance(v, (int, float)) or isinstance(v, bool) or not math.isfinite(v):
                continue
            out[k] = v if precise else round(v, 2)
        elif isinstance(v, dict):
            if depth < 3:
                out[k] = clean_fields(v, precise, depth + 1)
        else:
            out[k] = v
    return out


def _num(v):
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return None
    return v if math.isfinite(v) else None


class BadRequest(Exception):
    pass


class Store:
    def __init__(self, path, retention_days=30):
        self.path = path
        self.retention_days = retention_days
        self._write = threading.Lock()
        self._local = threading.local()
        with self._write:
            db = self.db()
            db.executescript(SCHEMA)
            db.execute("INSERT OR IGNORE INTO meta VALUES('schema', ?)", (str(SCHEMA_VERSION),))
            db.commit()

    def db(self):
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(self.path, timeout=30)
            conn.row_factory = sqlite3.Row
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA synchronous=NORMAL")
            conn.execute("PRAGMA foreign_keys=ON")
            self._local.conn = conn
        return conn

    # ---- clients -------------------------------------------------------------------------------------------------
    def add_client(self, label, role):
        if role not in ROLES:
            raise ValueError("role must be one of %s" % (ROLES,))
        token = "vt_%s_%s" % (role[0], secrets.token_urlsafe(32))
        cid = "%s-%s" % (role, secrets.token_hex(4))
        with self._write:
            db = self.db()
            db.execute("INSERT INTO clients(id,label,role,token_hash,created_ms) VALUES(?,?,?,?,?)",
                       (cid, label, role, hash_token(token), now_ms()))
            db.commit()
        return cid, token

    def revoke_client(self, cid):
        with self._write:
            db = self.db()
            n = db.execute("UPDATE clients SET revoked_ms=? WHERE id=? AND revoked_ms IS NULL", (now_ms(), cid)).rowcount
            db.commit()
        return n > 0

    def clients(self):
        rows = self.db().execute("SELECT id,label,role,created_ms,revoked_ms,last_seen_ms FROM clients ORDER BY created_ms")
        return [dict(r) for r in rows]

    def authenticate(self, token):
        if not token:
            return None
        row = self.db().execute("SELECT id,label,role FROM clients WHERE token_hash=? AND revoked_ms IS NULL",
                                (hash_token(token),)).fetchone()
        return dict(row) if row else None

    def touch_client(self, cid):
        with self._write:
            db = self.db()
            db.execute("UPDATE clients SET last_seen_ms=? WHERE id=?", (now_ms(), cid))
            db.commit()

    # ---- ingestion -----------------------------------------------------------------------------------------------
    def ingest(self, device, body):
        if not isinstance(body, dict) or body.get("schema") != SCHEMA_VERSION:
            raise BadRequest("schema must be %d" % SCHEMA_VERSION)
        events = body.get("events")
        if not isinstance(events, list):
            raise BadRequest("events must be a list")
        if len(events) > MAX_EVENTS_PER_BATCH:
            raise BadRequest("too many events (max %d)" % MAX_EVENTS_PER_BATCH)
        received = now_ms()
        accepted = duplicates = rejected = 0
        with self._write:
            db = self.db()
            try:
                for e in events:
                    r = self._ingest_one(db, device, e, received)
                    if r == 1:
                        accepted += 1
                    elif r == 0:
                        duplicates += 1
                    else:
                        rejected += 1
                db.commit()
            except Exception:
                db.rollback()
                raise
        return {"accepted": accepted, "duplicates": duplicates, "rejected": rejected}

    def _ingest_one(self, db, device, e, received):
        if not isinstance(e, dict):
            return -1
        eid, sid, seq, t, etype, f = e.get("id"), e.get("sid"), e.get("seq"), e.get("t"), e.get("type"), e.get("f", {})
        if not (isinstance(eid, str) and 0 < len(eid) <= 100 and isinstance(sid, str) and 0 < len(sid) <= 64):
            return -1
        if not (isinstance(t, int) and not isinstance(t, bool) and isinstance(etype, str) and TYPE_RE.match(etype)):
            return -1
        if not isinstance(f, dict):
            return -1
        owner = db.execute("SELECT device, location FROM sessions WHERE sid=?", (sid,)).fetchone()
        if owner and owner["device"] != device:
            return -1  # a session id belongs to one device
        precise = (owner["location"] if owner else f.get("location")) == "PRECISE"
        f = clean_fields(f, precise)
        if t < EARLIEST_MS or t > received + DAY_MS:
            f["clock_suspect"] = True
        payload = json.dumps(f, separators=(",", ":"), ensure_ascii=False)
        if len(payload) > MAX_FIELDS_BYTES:
            return -1
        trip = f.get("trip") if isinstance(f.get("trip"), str) and len(f.get("trip")) <= 64 else None
        cur = db.execute("INSERT OR IGNORE INTO events(device,id,sid,seq,t,type,trip,f,received_ms) VALUES(?,?,?,?,?,?,?,?,?)",
                         (device, eid, sid, seq if isinstance(seq, int) else None, t, etype, trip, payload, received))
        if cur.rowcount == 0:
            return 0
        self._summarize(db, device, sid, t, etype, f, trip, received)
        return 1

    def _summarize(self, db, device, sid, t, etype, f, trip, received):
        db.execute("""INSERT INTO sessions(sid,device,first_ms,last_ms,received_ms,n_events) VALUES(?,?,?,?,?,1)
                      ON CONFLICT(sid) DO UPDATE SET first_ms=min(first_ms,excluded.first_ms),
                      last_ms=max(last_ms,excluded.last_ms), received_ms=excluded.received_ms, n_events=n_events+1""",
                   (sid, device, t, t, received))
        if etype == "session_start":
            db.execute("""UPDATE sessions SET app_version=?, commit_sha=?, build_type=?, engine_version=?, vehicle=?,
                          vehicle_profile=?, usable_kwh=?, phone_model=?, android_sdk=?, location=? WHERE sid=?""",
                       (f.get("app_version"), f.get("commit"), f.get("build_type"), f.get("engine_version"),
                        f.get("vehicle"), f.get("vehicle_profile"), _num(f.get("usable_kwh")), f.get("phone_model"),
                        f.get("android_sdk"), f.get("location"), sid))
        elif etype == "session_end":
            db.execute("UPDATE sessions SET ended_reason=? WHERE sid=?", (f.get("reason"), sid))
        elif etype in ("crash", "app_exit") and (etype == "crash" or f.get("crash")):
            db.execute("UPDATE sessions SET n_crashes=n_crashes+1 WHERE sid=?", (sid,))
        elif etype in ("error", "gfx_error"):
            db.execute("UPDATE sessions SET n_errors=n_errors+1 WHERE sid=?", (sid,))
        elif etype == "aa_connect":
            db.execute("UPDATE sessions SET n_aa=n_aa+1 WHERE sid=?", (sid,))
        if trip is None:
            return
        db.execute("INSERT OR IGNORE INTO trips(trip,sid,device,start_ms) VALUES(?,?,?,?)", (trip, sid, device, t))
        if etype == "trip_start":
            s = db.execute("SELECT app_version, vehicle, vehicle_profile, engine_version FROM sessions WHERE sid=?",
                           (sid,)).fetchone()
            db.execute("""UPDATE trips SET start_ms=?, vehicle=coalesce(?,?), vehicle_profile=coalesce(?,?),
                          engine_version=coalesce(?,?), app_version=?, soh_pct=?, usable_kwh=?, soc_start_pct=?,
                          soc_pred_end_pct=coalesce(?, soc_pred_end_pct), temp_c=? WHERE trip=?""",
                       (t, f.get("vehicle"), s["vehicle"], f.get("vehicle_profile"), s["vehicle_profile"],
                        f.get("engine_version"), s["engine_version"], s["app_version"], _num(f.get("soh_pct")),
                        _num(f.get("usable_kwh")), _num(f.get("soc_start_pct")), _num(f.get("soc_pred_end_pct")),
                        _num(f.get("temp_c")), trip))
        elif etype == "trip_end":
            db.execute("""UPDATE trips SET end_ms=?, soc_end_pct=?, distance_m=?, duration_ms=? WHERE trip=?""",
                       (t, _num(f.get("soc_end_pct")), _num(f.get("distance_m")), f.get("duration_ms"), trip))
        elif etype == "energy_prediction" and f.get("reason") == "initial":
            db.execute("""UPDATE trips SET soc_pred_end_pct=?, soc_pred_prudent_pct=?,
                          engine_version=coalesce(?, engine_version) WHERE trip=?""",
                       (_num(f.get("soc_arrival_pct")), _num(f.get("soc_arrival_prudent_pct")),
                        f.get("engine_version"), trip))
        elif etype == "route_recalc":
            db.execute("UPDATE trips SET n_recalc=n_recalc+1 WHERE trip=?", (trip,))

    # ---- retention and deletion ----------------------------------------------------------------------------------
    def purge(self, now=None):
        """Deletes everything received more than retention_days ago. Returns the number of events deleted."""
        cutoff = (now or now_ms()) - self.retention_days * DAY_MS
        with self._write:
            db = self.db()
            n = db.execute("DELETE FROM events WHERE received_ms < ?", (cutoff,)).rowcount
            db.execute("DELETE FROM sessions WHERE received_ms < ? AND sid NOT IN (SELECT DISTINCT sid FROM events)", (cutoff,))
            db.execute("DELETE FROM trips WHERE sid NOT IN (SELECT sid FROM sessions)")
            db.commit()
        return n

    def delete_session(self, sid, device=None):
        with self._write:
            db = self.db()
            q = "DELETE FROM %s WHERE sid=?" + (" AND device=?" if device else "")
            args = (sid, device) if device else (sid,)
            n = db.execute(q % "events", args).rowcount
            db.execute(q % "trips", args)
            db.execute(q % "sessions", args)
            db.commit()
        return n

    def delete_device_data(self, device):
        with self._write:
            db = self.db()
            n = db.execute("DELETE FROM events WHERE device=?", (device,)).rowcount
            db.execute("DELETE FROM trips WHERE device=?", (device,))
            db.execute("DELETE FROM sessions WHERE device=?", (device,))
            db.commit()
        return n

    def vacuum(self):
        with self._write:
            self.db().execute("VACUUM")

    # ---- reads ---------------------------------------------------------------------------------------------------
    def stats(self):
        db = self.db()
        one = lambda q: db.execute(q).fetchone()[0]  # noqa: E731
        return {
            "sessions": one("SELECT count(*) FROM sessions"),
            "trips": one("SELECT count(*) FROM trips"),
            "events": one("SELECT count(*) FROM events"),
            "crashes": one("SELECT count(*) FROM events WHERE type='crash' OR (type='app_exit' AND json_extract(f,'$.crash'))"),
            "devices": one("SELECT count(*) FROM clients WHERE role='device' AND revoked_ms IS NULL"),
            "oldest_ms": one("SELECT min(received_ms) FROM events"),
            "retention_days": self.retention_days,
        }

    def sessions(self, device=None, vehicle=None, version=None, since=None, limit=200):
        q, args = "SELECT * FROM sessions WHERE 1=1", []
        for col, v in (("device", device), ("vehicle", vehicle), ("app_version", version)):
            if v:
                q += " AND %s=?" % col
                args.append(v)
        if since:
            q += " AND last_ms>=?"
            args.append(int(since))
        q += " ORDER BY first_ms DESC LIMIT ?"
        args.append(min(int(limit), 1000))
        return [dict(r) for r in self.db().execute(q, args)]

    def session(self, sid):
        r = self.db().execute("SELECT * FROM sessions WHERE sid=?", (sid,)).fetchone()
        if not r:
            return None
        s = dict(r)
        s["types"] = {x["type"]: x["n"] for x in self.db().execute(
            "SELECT type, count(*) n FROM events WHERE sid=? GROUP BY type ORDER BY n DESC", (sid,))}
        s["trips"] = [dict(x) for x in self.db().execute("SELECT * FROM trips WHERE sid=? ORDER BY start_ms", (sid,))]
        return s

    def events(self, sid=None, types=None, trip=None, since=None, until=None, limit=20000):
        q, args = "SELECT sid, seq, t, type, trip, f FROM events WHERE 1=1", []
        if sid:
            q += " AND sid=?"
            args.append(sid)
        if trip:
            q += " AND trip=?"
            args.append(trip)
        if types:
            q += " AND type IN (%s)" % ",".join("?" * len(types))
            args.extend(types)
        if since:
            q += " AND t>=?"
            args.append(int(since))
        if until:
            q += " AND t<=?"
            args.append(int(until))
        q += " ORDER BY t, seq LIMIT ?"
        args.append(min(int(limit), 200000))
        out = []
        for r in self.db().execute(q, args):
            d = dict(r)
            d["f"] = json.loads(d["f"])
            out.append(d)
        return out

    def trips(self, vehicle=None, engine=None, limit=500):
        q, args = "SELECT * FROM trips WHERE 1=1", []
        if vehicle:
            q += " AND vehicle=?"
            args.append(vehicle)
        if engine:
            q += " AND engine_version=?"
            args.append(engine)
        q += " ORDER BY start_ms DESC LIMIT ?"
        args.append(min(int(limit), 5000))
        return [with_errors(dict(r)) for r in self.db().execute(q, args)]

    def crashes(self, limit=200):
        rows = self.db().execute("""SELECT e.sid, e.t, e.type, e.f, s.app_version, s.commit_sha, s.phone_model,
            s.android_sdk, s.device FROM events e JOIN sessions s ON s.sid=e.sid
            WHERE e.type='crash' OR (e.type='app_exit' AND json_extract(e.f,'$.crash'))
            ORDER BY e.t DESC LIMIT ?""", (min(int(limit), 2000),))
        out = []
        for r in rows:
            d = dict(r)
            d["f"] = json.loads(d["f"])
            d["signature"] = crash_signature(d["f"])
            out.append(d)
        return out


def with_errors(trip):
    """Adds prediction errors to a trip row. Positive error = VoltNav was optimistic (used more than predicted)."""
    s, e, p = trip.get("soc_start_pct"), trip.get("soc_end_pct"), trip.get("soc_pred_end_pct")
    trip["used_pct"] = None if s is None or e is None else round(s - e, 2)
    trip["pred_used_pct"] = None if s is None or p is None else round(s - p, 2)
    trip["error_pts"] = None if e is None or p is None else round(p - e, 2)
    pu, u = trip["pred_used_pct"], trip["used_pct"]
    trip["error_rel"] = None if not pu or u is None else round(u / pu - 1, 3)
    pr = trip.get("soc_pred_prudent_pct")
    trip["prudent_held"] = None if pr is None or e is None else e >= pr
    return trip


def crash_signature(f):
    """Groups identical crashes: exception class + first frames from the app's own packages."""
    stack = f.get("stack") or f.get("trace") or ""
    frames = [ln.strip() for ln in stack.splitlines() if ln.strip().startswith("at ")]
    ours = [x for x in frames if "fr.hexoria" in x or "app.organicmaps" in x] or frames
    head = f.get("exception") or f.get("reason") or "?"
    return hashlib.sha1((head + "|" + "|".join(ours[:3])).encode()).hexdigest()[:10]
