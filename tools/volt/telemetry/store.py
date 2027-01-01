"""VoltNav test telemetry: SQLite storage, ingestion and analyses (standard library only).

Data model (docs/volt/TEST_TELEMETRY.md):
- clients: device, reader and admin tokens (SHA-256 only, never the token itself).
- events: one row per record sent by the app, JSON fields in `f`, unique per (device, id) so a re-sent batch
  creates no duplicate.
- sessions / trips: summaries maintained at ingestion, so lists stay fast without scanning events. Trip figures that
  need several events (charges, measured energy, conditions) are computed again when a trip changed (`dirty`).
- data_class: `real` (a phone in a car or in the hand), `emulator`, `synthetic` (demo_data, tests). Every list and
  analysis shows `real` only unless asked: synthetic records can never pass for a road test.
- corpus: extracts of trips kept a year for the private test bench, with their own agreement (corpus.py).
- crash_reports: native crash reports (tombstone summaries) sent with their own consent, see crash_report.py.
"""

import contextlib
import hashlib
import json
import math
import os
import re
import secrets
import sqlite3
import threading
import time

import corpus
from erasures import Erasures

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
ROLES = ("device", "reader", "admin", "provisioner", "tests")
LEVELS = ("tech", "nav", "energy", "trace", "corpus")
with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "consent_levels.json"), encoding="utf-8") as _f:
    _TABLE = json.load(_f)
TYPE_LEVELS, FIELD_LEVEL, SHARED = _TABLE["types"], _TABLE["fields"], set(_TABLE["shared"])
EARLIEST_MS = 1735689600000  # 2025-01-01: older timestamps are a wrong phone clock
DAY_MS = 86400000
ALL_TIMES = 1 << 62
INACTIVE_DAYS = 365  # an access unused for that long is withdrawn, then forgotten with the retention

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
CREATE TABLE IF NOT EXISTS crash_reports(
  device TEXT NOT NULL, id TEXT NOT NULL, sid TEXT, exit_ms INTEGER, received_ms INTEGER NOT NULL, kind TEXT,
  signature TEXT, app_version TEXT, version_code INTEGER, commit_sha TEXT, abort_message TEXT, report TEXT NOT NULL,
  tombstone BLOB, PRIMARY KEY(device, id)) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS crash_reports_t ON crash_reports(exit_ms);
CREATE TABLE IF NOT EXISTS consents(
  device TEXT NOT NULL, t INTEGER NOT NULL, received_ms INTEGER NOT NULL, text_version INTEGER NOT NULL,
  levels TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS consents_device ON consents(device, received_ms);
CREATE TABLE IF NOT EXISTS corpus(
  id TEXT PRIMARY KEY, device TEXT NOT NULL, sid TEXT NOT NULL, made_ms INTEGER NOT NULL, body TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS corpus_device ON corpus(device);
"""
# Columns added after the first deployment: created on start when missing (ALTER TABLE ... ADD COLUMN).
MIGRATIONS = [
    ("clients", "levels", "TEXT"),       # JSON list; NULL = enrolled before the levels existed, not filtered
    ("clients", "made_by", "TEXT"),      # provisioner that created it: it may only revoke its own
    ("sessions", "version_code", "INTEGER"),
    ("sessions", "data_class", "TEXT NOT NULL DEFAULT 'real'"),
    ("trips", "data_class", "TEXT NOT NULL DEFAULT 'real'"),
    ("trips", "end_reason", "TEXT"),
    ("trips", "charge_stops", "INTEGER"),
    ("trips", "pred_wh", "REAL"),
    ("trips", "prudent_wh", "REAL"),
    ("trips", "charges", "INTEGER"),
    ("trips", "charged_pct", "REAL"),
    ("trips", "consumed_pct", "REAL"),
    ("trips", "used_kwh", "REAL"),
    ("trips", "regen_kwh", "REAL"),
    ("trips", "measured_s", "INTEGER"),
    ("trips", "mean_speed_kmh", "REAL"),
    ("trips", "climb_m", "REAL"),
    ("trips", "wind_mps", "REAL"),
    ("trips", "temp_obs_c", "REAL"),
    ("trips", "n_predictions", "INTEGER"),
    ("trips", "soc_start_source", "TEXT"),
    ("trips", "soc_end_source", "TEXT"),
    ("trips", "map_version", "INTEGER"),
    ("trips", "car_screen", "INTEGER"),
    ("trips", "obd_paired", "INTEGER"),
    ("trips", "powertrain", "TEXT"),
    ("trips", "fuel", "TEXT"),
    ("trips", "fuel_pred_l", "REAL"),
    ("trips", "fuel_start_l", "REAL"),
    ("trips", "fuel_start_source", "TEXT"),
    ("trips", "fuel_end_l", "REAL"),
    ("trips", "fuel_end_source", "TEXT"),
    ("trips", "fuel_used_l", "REAL"),
    ("trips", "corpus_seen", "INTEGER"),
    ("trips", "dirty", "INTEGER NOT NULL DEFAULT 1"),
]
DATA_CLASSES = ("real", "emulator", "synthetic")
WINDOW_SLACK_MS = 60_000
PROGRAMME_END = 0  # text_version of a line of `consents` written when the owner left the programme, not by a choice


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


def keep_consented(etype, f, levels):
    """The fields a device with these levels may send, or None when the whole record is refused."""
    senders = TYPE_LEVELS.get(etype, ())
    if not set(senders) & set(levels):
        return None
    # A record several levels may send: a field nobody declared is dropped, or one level would send what another covers.
    return {k: v for k, v in f.items() if (FIELD_LEVEL[k] in levels if k in FIELD_LEVEL else len(senders) == 1 or k in SHARED)}


def _num(v):
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return None
    return v if math.isfinite(v) else None


def erased_meanwhile(db, device, authenticated):
    """A request let in just before its device was erased: storing it would leave records nobody can reach."""
    return authenticated and not db.execute("SELECT 1 FROM clients WHERE id=?", (device,)).fetchone()


class BadRequest(Exception):
    pass


class Store:
    def __init__(self, path, retention_days=30):
        self.path = path
        self.retention_days = retention_days
        self._write = threading.Lock()
        self._local = threading.local()
        self.erasures = Erasures(path)
        with self._write:
            db = self.db()
            db.executescript(SCHEMA)
            for table, col, decl in MIGRATIONS:
                have = {r[1] for r in db.execute("PRAGMA table_info(%s)" % table)}
                if col not in have:
                    db.execute("ALTER TABLE %s ADD COLUMN %s %s" % (table, col, decl))
            db.execute("CREATE INDEX IF NOT EXISTS trips_sid ON trips(sid, start_ms)")
            db.execute("INSERT OR IGNORE INTO meta VALUES('schema', ?)", (str(SCHEMA_VERSION),))
            if db.execute("INSERT OR IGNORE INTO meta VALUES('free_pages_cleared', '1')").rowcount:
                db.commit()
                db.execute("VACUUM")  # once: what was deleted before secure_delete is still in the free pages
            db.commit()
            for e in self.erasures.read():
                self._apply(db, e, e["t"])
            db.commit()

    def db(self):
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(self.path, timeout=30)
            conn.row_factory = sqlite3.Row
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA synchronous=NORMAL")
            conn.execute("PRAGMA foreign_keys=ON")
            conn.execute("PRAGMA secure_delete=ON")  # what is deleted does not stay readable in free pages
            self._local.conn = conn
        return conn

    @contextlib.contextmanager
    def writing(self):
        with self._write, self.db() as db:
            yield db

    # ---- clients -------------------------------------------------------------------------------------------------
    def add_client(self, label, role, made_by=None):
        if role not in ROLES:
            raise ValueError("role must be one of %s" % (ROLES,))
        token = "vt_%s_%s" % (role[0], secrets.token_urlsafe(32))
        cid = "%s-%s" % (role, secrets.token_hex(4))
        with self._write:
            db = self.db()
            # A provisioned device starts with no level at all: nothing is stored before its owner has chosen.
            db.execute("INSERT INTO clients(id,label,role,token_hash,created_ms,made_by,levels) VALUES(?,?,?,?,?,?,?)",
                       (cid, label, role, hash_token(token), now_ms(), made_by, "[]" if made_by else None))
            db.commit()
        return cid, token

    def revoke_client(self, cid):
        return self._erase("revoke", id=cid) > 0

    # ---- erasures (erasures.py) ----------------------------------------------------------------------------------
    def _erase(self, act, **what):
        e = {"t": now_ms(), "act": act, **what}
        with self._write:
            self.erasures.add(**e)
            db = self.db()
            n = self._apply(db, e, ALL_TIMES)
            db.commit()
            if act not in ("revoke", "levels"):
                db.execute("PRAGMA wal_checkpoint(TRUNCATE)")  # or the log keeps the erased records until the next purge
        return n

    def _apply(self, db, e, until):
        """Done when asked, and again on every start: then only what was received before the request may go."""
        act, t, key = e["act"], e["t"], e["id"]
        if act == "revoke":
            return db.execute("UPDATE clients SET revoked_ms=? WHERE id=? AND revoked_ms IS NULL", (t, key)).rowcount
        if act == "levels":
            row = (key, e["chosen"], t, e["text_version"], json.dumps(e["levels"]))
            if db.execute("SELECT 1 FROM consents WHERE (device,t,received_ms,text_version,levels)=(?,?,?,?,?)", row).fetchone():
                return 0  # already in this database, and perhaps changed again since
            before = self.levels(key)
            if not db.execute("UPDATE clients SET levels=? WHERE id=?", (row[4], key)).rowcount:
                return 0
            db.execute("INSERT INTO consents VALUES(?,?,?,?,?)", row)
            if "corpus" not in e["levels"]:
                db.execute("DELETE FROM corpus WHERE device=? AND made_ms<=?", (key, until))
            return self._erase_levels(db, key, e["levels"], before) if e["erase"] else 0
        col = "sid" if act == "session" else "device"
        n = db.execute("DELETE FROM events WHERE %s=? AND received_ms<=?" % col, (key, until)).rowcount
        db.execute("DELETE FROM corpus WHERE %s=? AND made_ms<=?" % col, (key, until))
        db.execute("DELETE FROM crash_reports WHERE %s=? AND received_ms<=?" % col, (key, until))
        db.execute("DELETE FROM sessions WHERE %s=? AND received_ms<=?" % col, (key, until))
        db.execute("DELETE FROM trips WHERE %s=? AND sid NOT IN (SELECT sid FROM sessions)" % col, (key,))
        if act == "forget":
            db.execute("DELETE FROM consents WHERE device=?", (key,))
            db.execute("DELETE FROM clients WHERE id=? AND role='device'", (key,))
        return n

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

    def made_by(self, cid):
        r = self.db().execute("SELECT made_by FROM clients WHERE id=? AND role='device'", (cid,)).fetchone()
        return r["made_by"] if r else None

    def provisioned(self, label=None):
        """The device clients made for the tester programme, whichever its token was then. One phone (their label) may have had
        several of them, one after another."""
        rows = self.db().execute("""SELECT id,label,created_ms,revoked_ms,(SELECT count(*) FROM events WHERE device=clients.id)
            + (SELECT count(*) FROM crash_reports WHERE device=clients.id) + (SELECT count(*) FROM corpus WHERE device=clients.id) AS records
            FROM clients WHERE role='device' AND made_by IS NOT NULL AND (? IS NULL OR label=?) ORDER BY created_ms""", (label, label))
        return [dict(r) for r in rows]

    def levels(self, device):
        r = self.db().execute("SELECT levels FROM clients WHERE id=?", (device,)).fetchone()
        return json.loads(r["levels"]) if r and r["levels"] is not None else None

    def set_consents(self, device, body):
        """Records the owner's choice (kept as proof) and applies it to what arrives from now on.

        With `erase`, what the levels taken back had sent is deleted too.
        """
        if not isinstance(body, dict):
            raise BadRequest("an object is expected")
        levels, t, version = body.get("levels"), body.get("t"), body.get("text_version")
        if not isinstance(levels, list) or any(x not in LEVELS for x in levels):
            raise BadRequest("levels must be among %s" % (LEVELS,))
        if any(isinstance(x, bool) or not isinstance(x, int) for x in (t, version)):
            raise BadRequest("t and text_version must be integers")
        levels = [x for x in LEVELS if x in levels and (x != "corpus" or "energy" in levels)]
        # Chosen before the end of the programme, on a phone that had no network: it opens nothing again.
        if any(c["text_version"] == PROGRAMME_END and c["t"] >= t for c in self.consents(device)):
            levels = [x for x in levels if x in self.levels(device)]
        erased = self._erase("levels", id=device, levels=levels, chosen=t, text_version=version, erase=body.get("erase") is True)
        return {"levels": levels, "erased": erased}

    def end_programme(self, device, since):
        """The owner left the tester programme, joined at `since`: only what was shared before, and ever since, goes on.

        Records already sent stay until their 30 days, the kept trips go at once, as when a level is taken back.
        """
        now = self.levels(device) or []
        before, after = [], []
        for c in self.consents(device):
            if c["received_ms"] <= since:
                before = c["levels"]
            else:
                after.append(c["levels"])
        kept = [x for x in before if all(x in levels for levels in after)]
        if kept != now:
            self._erase("levels", id=device, levels=kept, chosen=now_ms(), text_version=PROGRAMME_END, erase=False)
        return kept

    def _erase_levels(self, db, device, kept, before):
        gone = [x for x in (LEVELS if before is None else before) if x not in kept]
        n = 0
        for etype, allowed in TYPE_LEVELS.items():
            if set(allowed) & set(gone) and not set(allowed) & set(kept):
                n += db.execute("DELETE FROM events WHERE device=? AND type=?", (device, etype)).rowcount
        paths = ["$." + k for k, level in FIELD_LEVEL.items() if level in gone]
        if paths:
            db.execute("UPDATE events SET f=json_remove(f,%s) WHERE device=?" % ",".join("?" * len(paths)), (*paths, device))
        if "tech" in gone:
            db.execute("DELETE FROM crash_reports WHERE device=?", (device,))
            db.execute("UPDATE sessions SET phone_model=NULL, android_sdk=NULL WHERE device=?", (device,))
        if "energy" in gone:
            db.execute("UPDATE sessions SET vehicle=NULL, vehicle_profile=NULL, usable_kwh=NULL WHERE device=?", (device,))
            db.execute("DELETE FROM trips WHERE device=?", (device,))  # their figures are mostly battery levels
        return n

    def consents(self, device):
        return [{**dict(r), "levels": json.loads(r["levels"])} for r in self.db().execute(
            "SELECT t,received_ms,text_version,levels FROM consents WHERE device=? ORDER BY received_ms", (device,))]

    def export_device(self, device):
        """Everything held about a device, line by line (right of access)."""
        db = self.db()
        yield json.dumps({"kind": "consents", "list": self.consents(device)}, ensure_ascii=False)
        for table in ("sessions", "trips"):
            for r in db.execute("SELECT * FROM %s WHERE device=?" % table, (device,)):
                yield json.dumps({"kind": table[:-1], **dict(r)}, ensure_ascii=False)
        for r in db.execute("SELECT id,made_ms,body FROM corpus WHERE device=?", (device,)):
            yield json.dumps({"kind": "corpus_trip", "id": r["id"], "made_ms": r["made_ms"], **json.loads(r["body"])}, ensure_ascii=False)
        for r in db.execute("SELECT id,kind,exit_ms,app_version,report FROM crash_reports WHERE device=?", (device,)):
            yield json.dumps({"kind": "crash_report", "id": r["id"], "exit_ms": r["exit_ms"], "app_version": r["app_version"],
                              "report": json.loads(r["report"])}, ensure_ascii=False)
        for r in db.execute("SELECT t,type,trip,f FROM events WHERE device=? ORDER BY t", (device,)):
            yield json.dumps({"kind": "record", "t": r["t"], "type": r["type"], "trip": r["trip"], "f": json.loads(r["f"])},
                             ensure_ascii=False)

    # ---- ingestion -----------------------------------------------------------------------------------------------
    def ingest(self, device, body, authenticated=False):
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
            if erased_meanwhile(db, device, authenticated):
                return {"accepted": 0, "duplicates": 0, "rejected": len(events)}
            levels = self.levels(device)
            try:
                for e in events:
                    r = self._ingest_one(db, device, e, received, levels)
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

    def _ingest_one(self, db, device, e, received, levels=None):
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
        if levels is not None:
            precise = "trace" in levels
            f = keep_consented(etype, f, levels)
            if f is None:
                return -1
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
                        f.get("vehicle"), f.get("vehicle_profile"), _num(f.get("usable_kwh")), f.get("device_model"),
                        f.get("android_sdk"), f.get("location"), sid))
            db.execute("UPDATE sessions SET data_class=?, version_code=? WHERE sid=?",
                       (data_class(f), f.get("version_code") if isinstance(f.get("version_code"), int) else None, sid))
        elif etype == "session_end":
            db.execute("UPDATE sessions SET ended_reason=? WHERE sid=?", (f.get("reason"), sid))
        elif etype in ("crash", "app_exit") and (etype == "crash" or f.get("crash")):
            db.execute("UPDATE sessions SET n_crashes=n_crashes+1 WHERE sid=?", (sid,))
        elif etype in ("error", "gfx_error"):
            db.execute("UPDATE sessions SET n_errors=n_errors+1 WHERE sid=?", (sid,))
        elif etype == "aa_connect":
            db.execute("UPDATE sessions SET n_aa=n_aa+1 WHERE sid=?", (sid,))
        if trip is None:
            if etype in ("gps", "vehicle", "weather", "energy_sample", "obd_sample"):
                # Session-wide samples feed the figures of the trip they fall in.
                db.execute("""UPDATE trips SET dirty=1 WHERE sid=? AND dirty=0 AND start_ms<=? AND end_ms IS NOT NULL
                              AND end_ms+?>=?""", (sid, t, WINDOW_SLACK_MS, t))
            return
        db.execute("""INSERT OR IGNORE INTO trips(trip,sid,device,start_ms,data_class)
                      VALUES(?,?,?,?,(SELECT data_class FROM sessions WHERE sid=?))""", (trip, sid, device, t, sid))
        db.execute("UPDATE trips SET dirty=1 WHERE trip=?", (trip,))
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
            flag = lambda k: int(f[k]) if isinstance(f.get(k), bool) else None  # noqa: E731
            db.execute("UPDATE trips SET soc_start_source=?, map_version=?, car_screen=?, obd_paired=?, powertrain=?,"
                       " fuel=?, fuel_pred_l=?, fuel_start_l=?, fuel_start_source=? WHERE trip=?",
                       (_word(f.get("soc_source")), f.get("map_version") if type(f.get("map_version")) is int else None,
                        flag("car_screen"), flag("obd_paired"), _word(f.get("powertrain")), _word(f.get("fuel")),
                        _num(f.get("fuel_pred_l")), _num(f.get("fuel_start_l")), _word(f.get("fuel_source")), trip))
        elif etype == "trip_end":
            db.execute("""UPDATE trips SET end_ms=?, soc_end_pct=?, distance_m=?, duration_ms=?, end_reason=?,
                          soc_end_source=?, fuel_end_l=?, fuel_end_source=?, fuel_used_l=? WHERE trip=?""",
                       (t, _num(f.get("soc_end_pct")), _num(f.get("distance_m")), f.get("duration_ms"),
                        f.get("reason") if isinstance(f.get("reason"), str) else None, _word(f.get("soc_source")),
                        _num(f.get("fuel_end_l")), _word(f.get("fuel_source")), _num(f.get("fuel_used_l")), trip))
        elif etype == "energy_prediction" and f.get("reason") == "initial":
            db.execute("""UPDATE trips SET soc_pred_end_pct=?, soc_pred_prudent_pct=?, charge_stops=?,
                          engine_version=coalesce(?, engine_version) WHERE trip=?""",
                       (_num(f.get("soc_arrival_pct")), _num(f.get("soc_arrival_prudent_pct")),
                        f.get("charge_stops") if isinstance(f.get("charge_stops"), int) else None,
                        f.get("engine_version"), trip))
        elif etype == "energy_contrib" and f.get("reason") in ("initial", None):
            # The first breakdown of the trip is the departure forecast of the energy it needs.
            db.execute("UPDATE trips SET pred_wh=coalesce(pred_wh, ?), prudent_wh=coalesce(prudent_wh, ?) WHERE trip=?",
                       (_num(f.get("predicted_wh")), _num(f.get("prudent_wh")), trip))
        elif etype == "route_recalc":
            db.execute("UPDATE trips SET n_recalc=n_recalc+1 WHERE trip=?", (trip,))

    # ---- retention and deletion ----------------------------------------------------------------------------------
    def purge(self, now=None):
        """Deletes everything received more than retention_days ago. Returns the number of events deleted."""
        now = now or now_ms()
        corpus.collect(self, now)
        cutoff = now - self.retention_days * DAY_MS
        with self._write:
            db = self.db()
            n = db.execute("DELETE FROM events WHERE received_ms < ?", (cutoff,)).rowcount
            db.execute("DELETE FROM sessions WHERE received_ms < ? AND sid NOT IN (SELECT DISTINCT sid FROM events)", (cutoff,))
            db.execute("DELETE FROM trips WHERE sid NOT IN (SELECT sid FROM sessions)")
            db.execute("DELETE FROM crash_reports WHERE received_ms < ?", (cutoff,))
            db.execute("""UPDATE clients SET revoked_ms=? WHERE role='device' AND revoked_ms IS NULL
                          AND coalesce(last_seen_ms, created_ms) < ?""", (now, now - INACTIVE_DAYS * DAY_MS))
            # An access withdrawn that long ago has no record left: its label and its consent journal go too.
            gone = "SELECT id FROM clients WHERE role='device' AND revoked_ms < ? AND id NOT IN (SELECT device FROM sessions)"
            db.execute("DELETE FROM consents WHERE device IN (%s)" % gone, (cutoff,))
            db.execute("DELETE FROM clients WHERE id IN (%s)" % gone, (cutoff,))
            # A year at most, and never longer than the access through which its owner can erase it.
            db.execute("DELETE FROM corpus WHERE made_ms < ? OR device NOT IN (SELECT id FROM clients)",
                       (now - corpus.CORPUS_DAYS * DAY_MS,))
            db.commit()
            db.execute("PRAGMA wal_checkpoint(TRUNCATE)")  # the write-ahead log still has the pages as they were
            self.erasures.trim(now)
        return n

    def delete_session(self, sid):
        return self._erase("session", id=sid)

    def delete_device_data(self, device):
        return self._erase("records", id=device)

    def forget_device(self, device):
        """Erasure of a tester: the records, the consent journal and the client itself."""
        return self._erase("forget", id=device)

    def vacuum(self):
        with self._write:
            self.db().execute("VACUUM")

    # ---- reads ---------------------------------------------------------------------------------------------------
    def stats(self, classes=("real",)):
        db = self.db()
        cl = _in(classes)
        one = lambda q: db.execute(q, classes).fetchone()[0]  # noqa: E731
        by_class = {r[0]: r[1] for r in db.execute("SELECT data_class, count(*) FROM sessions GROUP BY data_class")}
        return {
            "data": list(classes),
            "sessions_by_class": by_class,
            "sessions": one("SELECT count(*) FROM sessions WHERE data_class IN %s" % cl),
            "trips": one("SELECT count(*) FROM trips WHERE data_class IN %s" % cl),
            "events": one("SELECT count(*) FROM events WHERE sid IN (SELECT sid FROM sessions WHERE data_class IN %s)" % cl),
            "crashes": one("""SELECT count(*) FROM events WHERE (type='crash' OR (type='app_exit' AND json_extract(f,'$.crash')))
                              AND sid IN (SELECT sid FROM sessions WHERE data_class IN %s)""" % cl),
            "crash_reports": db.execute("SELECT count(*) FROM crash_reports").fetchone()[0],
            "devices": db.execute("SELECT count(*) FROM clients WHERE role='device' AND revoked_ms IS NULL").fetchone()[0],
            "oldest_ms": db.execute("SELECT min(received_ms) FROM events").fetchone()[0],
            "retention_days": self.retention_days,
        }

    def sessions(self, device=None, vehicle=None, version=None, since=None, limit=200, classes=("real",)):
        q, args = "SELECT * FROM sessions WHERE data_class IN %s" % _in(classes), list(classes)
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

    def events(self, sid=None, types=None, trip=None, since=None, until=None, limit=20000, device=None):
        q, args = "SELECT sid, seq, t, type, trip, f FROM events WHERE 1=1", []
        if device:
            q += " AND device=?"
            args.append(device)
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

    def trips(self, vehicle=None, engine=None, limit=500, classes=("real",), device=None):
        self.refresh_trips()
        q, args = "SELECT * FROM trips WHERE data_class IN %s" % _in(classes), list(classes)
        if device:
            q += " AND device=?"
            args.append(device)
        if vehicle:
            q += " AND vehicle=?"
            args.append(vehicle)
        if engine:
            q += " AND engine_version=?"
            args.append(engine)
        q += " ORDER BY start_ms DESC LIMIT ?"
        args.append(min(int(limit), 5000))
        return [with_errors(dict(r)) for r in self.db().execute(q, args)]

    def crashes(self, limit=200, classes=("real",)):
        rows = self.db().execute("""SELECT e.sid, e.t, e.type, e.f, s.app_version, s.commit_sha, s.phone_model,
            s.android_sdk, s.device FROM events e JOIN sessions s ON s.sid=e.sid
            WHERE (e.type='crash' OR (e.type='app_exit' AND json_extract(e.f,'$.crash'))) AND s.data_class IN %s
            ORDER BY e.t DESC LIMIT ?""" % _in(classes), (*classes, min(int(limit), 2000)))
        out = []
        for r in rows:
            d = dict(r)
            d["f"] = json.loads(d["f"])
            d["signature"] = crash_signature(d["f"])
            out.append(d)
        return out

    # ---- trip figures that need several events -------------------------------------------------------------------
    def refresh_trips(self):
        """Recomputes ended trips that received data since their last computation."""
        dirty = [r[0] for r in self.db().execute("SELECT trip FROM trips WHERE dirty=1 AND end_ms IS NOT NULL")]
        if not dirty:
            return
        import analysis  # analysis imports this module
        with self._write:
            db = self.db()
            for trip in dirty:
                row = db.execute("SELECT * FROM trips WHERE trip=?", (trip,)).fetchone()
                if row is None:
                    continue
                fig = analysis.trip_figures(dict(row), self.trip_events(dict(row)))
                db.execute("""UPDATE trips SET charges=?, charged_pct=?, consumed_pct=?, used_kwh=?, regen_kwh=?,
                              measured_s=?, mean_speed_kmh=?, climb_m=?, wind_mps=?, temp_obs_c=?, n_predictions=?,
                              dirty=0 WHERE trip=?""",
                           (fig["charges"], fig["charged_pct"], fig["consumed_pct"], fig["used_kwh"], fig["regen_kwh"],
                            fig["measured_s"], fig["mean_speed_kmh"], fig["climb_m"], fig["wind_mps"], fig["temp_obs_c"],
                            fig["n_predictions"], trip))
            db.commit()

    def trip_events(self, trip):
        """Records of a trip: its own and the session-wide samples (position, battery, weather) taken during it."""
        until = (trip["end_ms"] + WINDOW_SLACK_MS) if trip.get("end_ms") else None
        evs = self.events(sid=trip["sid"], since=trip["start_ms"], until=until, limit=200000)
        return [e for e in evs if e["trip"] in (trip["trip"], None)]

    def trip(self, trip_id):
        self.refresh_trips()
        r = self.db().execute("SELECT * FROM trips WHERE trip=?", (trip_id,)).fetchone()
        return with_errors(dict(r)) if r else None

    # ---- native crash reports ------------------------------------------------------------------------------------
    def add_crash_reports(self, device, body, authenticated=False):
        import crash_report
        if not isinstance(body, dict) or body.get("schema") != SCHEMA_VERSION:
            raise BadRequest("schema must be %d" % SCHEMA_VERSION)
        reports = body.get("reports")
        if not isinstance(reports, list) or len(reports) > 20:
            raise BadRequest("reports must be a list of at most 20")
        received = now_ms()
        accepted = duplicates = rejected = 0
        with self._write:
            db = self.db()
            levels = self.levels(device)  # under the lock: an erasure or a withdrawal may have come in between
            if erased_meanwhile(db, device, authenticated) or (levels is not None and "tech" not in levels):
                return {"accepted": 0, "duplicates": 0, "rejected": len(reports)}
            for r in reports:
                clean = crash_report.clean(r)
                if clean is None:
                    rejected += 1
                    continue
                sid = clean.get("sid")
                owner = db.execute("SELECT device FROM sessions WHERE sid=?", (sid,)).fetchone() if sid else None
                if owner and owner["device"] != device:
                    rejected += 1
                    continue
                rep = clean["report"]
                abort = (rep.get("tombstone") or {}).get("abort_message") or ""
                cur = db.execute("""INSERT OR IGNORE INTO crash_reports(device,id,sid,exit_ms,received_ms,kind,signature,
                                    app_version,version_code,commit_sha,abort_message,report,tombstone)
                                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                                 (device, clean["id"], sid, clean.get("exit_ms"), received, clean.get("kind"),
                                  crash_report.signature(rep), clean.get("app_version"), clean.get("version_code"),
                                  clean.get("commit"), abort[:500],
                                  json.dumps(rep, separators=(",", ":"), ensure_ascii=False), clean["raw"]))
                if cur.rowcount:
                    accepted += 1
                else:
                    duplicates += 1
            db.commit()
        return {"accepted": accepted, "duplicates": duplicates, "rejected": rejected}

    def crash_reports(self, limit=200):
        rows = self.db().execute("""SELECT device,id,sid,exit_ms,received_ms,kind,signature,app_version,version_code,
            commit_sha,abort_message,length(tombstone) AS tombstone_bytes FROM crash_reports
            ORDER BY exit_ms DESC LIMIT ?""", (min(int(limit), 2000),))
        return [dict(r) for r in rows]

    def crash_report(self, device, rid):
        r = self.db().execute("SELECT * FROM crash_reports WHERE device=? AND id=?", (device, rid)).fetchone()
        if not r:
            return None
        d = dict(r)
        d["report"] = json.loads(d["report"])
        d["has_tombstone"] = d.pop("tombstone") is not None
        return d

    def crash_tombstone(self, device, rid):
        r = self.db().execute("SELECT tombstone FROM crash_reports WHERE device=? AND id=?", (device, rid)).fetchone()
        return r["tombstone"] if r else None


def _in(classes):
    return "(%s)" % ",".join("?" * len(classes))


def data_class(f):
    """Where a session comes from, as the app declares it: synthetic data and emulators never count as real."""
    if f.get("synthetic") is True:
        return "synthetic"
    if f.get("emulator") is True:
        return "emulator"
    return "real"


def _word(v):
    return v[:20].upper() if isinstance(v, str) else None


def evidence(trip):
    """What the battery error of a trip rests on, the weaker of its two ends.

    measured: read from the car at departure and at arrival. confirmed: at least one level typed by the driver.
    simulated: never mixed with real ones. estimated: VoltNav's own estimate, so no error can be drawn from it.
    unknown: recorded before the source was kept. engine: a car that burns fuel, even a plug-in hybrid: its battery level
    says nothing of the electric forecast.
    """
    if trip.get("powertrain") not in (None, "ELECTRIC"):
        return "engine"
    ends = [(trip.get("soc_%s_pct" % e), trip.get("soc_%s_source" % e)) for e in ("start", "end")]
    if any("SIM" in (s or "") for _, s in ends):
        return "simulated"
    if any(p is None for p, _ in ends) or any("EST" in (s or "") for _, s in ends):
        return "estimated"
    if any(s is None for _, s in ends):
        return "unknown"
    return "measured" if all(s in ("MEASURED", "OBD2") for _, s in ends) else "confirmed"


def with_errors(trip):
    """Adds prediction errors to a trip row. Positive error = VoltNav was optimistic (used more than predicted).

    - error_pts: predicted arrival level - real arrival level, for a trip without charge that reached its destination.
    - error_energy_pts: energy used (start + charged - end, in points) - energy forecast at departure (predicted_wh
      over the usable capacity), for any trip that reached its destination, with or without charges.
    - A trip that ended before the destination (reason other than `arrived`) gets no error: its consumption covers
      only part of the forecast route. `complete` says which case applies.
    """
    s, e, p = trip.get("soc_start_pct"), trip.get("soc_end_pct"), trip.get("soc_pred_end_pct")
    reason = trip.get("end_reason")
    complete = None if trip.get("end_ms") is None else (reason in (None, "arrived"))
    trip["complete"] = complete
    trip["evidence"] = evidence(trip)
    charged = trip.get("charged_pct") or 0.0
    with_charges = bool(trip.get("charge_stops")) or (trip.get("charges") or 0) > 0
    trip["with_charges"] = with_charges
    trip["used_pct"] = None if s is None or e is None else round(s - e + charged, 2)
    # The battery forecast is for electric cars: judging a car with an engine by it would mean nothing.
    ok = complete is not False and trip["evidence"] != "engine"
    direct = ok and not with_charges
    trip["pred_used_pct"] = None if s is None or p is None or not direct else round(s - p, 2)
    trip["error_pts"] = None if e is None or p is None or not direct else round(p - e, 2)
    pu, u = trip["pred_used_pct"], trip["used_pct"]
    trip["error_rel"] = None if not pu or u is None else round(u / pu - 1, 3)
    pr = trip.get("soc_pred_prudent_pct")
    trip["prudent_held"] = None if pr is None or e is None or not direct else e >= pr
    pw, cap = trip.get("pred_wh"), trip.get("usable_kwh")
    trip["pred_energy_pct"] = None if not pw or not cap else round(pw / (cap * 1000) * 100, 2)
    trip["error_energy_pts"] = (None if not ok or trip["pred_energy_pct"] is None or u is None
                                else round(u - trip["pred_energy_pct"], 2))
    d = trip.get("distance_m")
    trip["wh_per_km"] = (None if u is None or not cap or not d or d < 1000
                         else round(u / 100 * cap * 1000 / (d / 1000), 1))
    return trip


def crash_signature(f):
    """Groups identical crashes: exception class + first frames from the app's own packages."""
    stack = f.get("stack") or f.get("trace") or ""
    frames = [ln.strip() for ln in stack.splitlines() if ln.strip().startswith("at ")]
    ours = [x for x in frames if "fr.hexoria" in x or "app.organicmaps" in x] or frames
    head = f.get("exception") or f.get("reason") or "?"
    return hashlib.sha1((head + "|" + "|".join(ours[:3])).encode()).hexdigest()[:10]
