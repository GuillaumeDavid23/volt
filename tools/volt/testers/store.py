"""VoltNav tester programme: SQLite storage (standard library only). See docs/volt/TESTERS.md.

This database knows people (a first name or pseudonym, an optional e-mail) and their devices, never their trips: the
telemetry lives in another service and another database, under a client id that only this one can link to a tester.
"""

import hashlib
import json
import re
import sqlite3
import threading
import time
import uuid

import codes
from erasures import Erasures

DAY_MS = 86400000
CHANNELS = ("dev", "alpha", "beta", "stable")
# Google Play Internal Testing: another application id (fr.hexoria.volt), installed and updated by Play alone. This
# server follows its versions but never hands out a file for it, and no private version reaches it.
PLAY = "play"
CATEGORIES = ("route", "exit", "blocked_road", "destination", "charging", "range", "voice", "display", "suggestion",
              "other")
SOURCES = ("form", "marker", "trip")
STATUSES = ("new", "confirmed", "in_progress", "fixed", "closed")
RELEASE_STATES = ("active", "paused", "withdrawn")
MISSION_KINDS = ("search", "destination", "android_auto", "battery", "charge", "toll_free", "other")
MISSION_RESULTS = ("done", "problem", "skipped")
MAX_DEVICES = 3
PLATFORMS = ("android", "ios")
RESERVED = ("volt", "hexoria", "admin", "support", "moderat", "official", "officiel")  # would pass for the team
INACTIVE_DAYS = 365
REVOKED_DAYS = 30
TRANSFER_MS = 15 * 60_000
TICKET_MS = 60 * 60_000
MAX_COMMENT = 2000
MAX_CONTEXT = 16 * 1024
MAX_SCREENSHOT = 1_500_000
MAX_REPORTS_PER_DAY = 40
SUSPEND_REASONS = ("fraud", "api_abuse", "attack", "terms")
UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
GROUP_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,31}$")
LOGIN_RE = re.compile(r"^[a-z0-9][a-z0-9._-]{0,31}$")
EMAIL_RE = re.compile(r"^[^@\s]{1,64}@[^@\s]{1,255}$")
APK_RE = re.compile(r"/VoltNav-(\d{1,10})-[^/]*\.apk$")
# Applications to the programme (the site's /devenir-testeur). The same rules are in website/src/lib/apply.ts.
APPLY_EMAIL_RE = re.compile(r"^[^@\s]{1,64}@[^@\s.]+(\.[^@\s.]+)+$")
POWERTRAINS = ("electric", "plug_in_hybrid", "hybrid", "petrol", "diesel", "other")
YES_NO = ("yes", "no", "unknown")
APPLICATION_STATES = ("pending", "accepted", "refused")
APPLICATION_NOTICE = 1  # version of the information text shown under the form: raise it with the text
APPLICATION_TEXTS = {"phone_model": 60, "vehicle": 80}
MAX_APPLICATIONS_PER_DAY = 50
PENDING_DAYS = 365
REFUSED_DAYS = 30

SCHEMA = """
CREATE TABLE IF NOT EXISTS testers(
  id TEXT PRIMARY KEY, name TEXT NOT NULL, email TEXT, grp TEXT NOT NULL, channel TEXT NOT NULL, note TEXT,
  created_ms INTEGER NOT NULL, age_ms INTEGER,
  suspended_ms INTEGER, suspend_reason TEXT, suspend_text TEXT, appeal_ms INTEGER, appeal_text TEXT, appeal_answer TEXT,
  username TEXT, username_key TEXT UNIQUE, recovery_hash TEXT UNIQUE, tester_ms INTEGER);
CREATE TABLE IF NOT EXISTS invitations(
  id TEXT PRIMARY KEY, code_hash TEXT NOT NULL UNIQUE, hint TEXT NOT NULL, kind TEXT NOT NULL, label TEXT NOT NULL,
  tester TEXT, grp TEXT NOT NULL, channel TEXT NOT NULL, max_uses INTEGER NOT NULL, uses INTEGER NOT NULL DEFAULT 0,
  created_ms INTEGER NOT NULL, expires_ms INTEGER NOT NULL, revoked_ms INTEGER, from_device TEXT);
CREATE TABLE IF NOT EXISTS devices(
  id TEXT PRIMARY KEY, tester TEXT NOT NULL, invitation TEXT, install_hash TEXT, key_hash TEXT NOT NULL UNIQUE,
  telemetry_client TEXT, version_code INTEGER, created_ms INTEGER NOT NULL, last_seen_ms INTEGER, revoked_ms INTEGER, platform TEXT);
CREATE INDEX IF NOT EXISTS devices_tester ON devices(tester);
CREATE TABLE IF NOT EXISTS tickets(hash TEXT PRIMARY KEY, version_code INTEGER NOT NULL, expires_ms INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS reports(
  id TEXT NOT NULL, device TEXT NOT NULL, tester TEXT NOT NULL, t INTEGER NOT NULL, received_ms INTEGER NOT NULL,
  category TEXT NOT NULL, source TEXT NOT NULL, comment TEXT NOT NULL, context TEXT NOT NULL, version_code INTEGER,
  screenshot BLOB, status TEXT NOT NULL DEFAULT 'new', topic TEXT, fixed_in INTEGER, answer TEXT, closed_ms INTEGER, consent INTEGER,
  PRIMARY KEY(device, id));
CREATE INDEX IF NOT EXISTS reports_received ON reports(received_ms);
CREATE TABLE IF NOT EXISTS releases(
  version_code INTEGER PRIMARY KEY, name TEXT NOT NULL, channel TEXT NOT NULL, state TEXT NOT NULL,
  groups TEXT NOT NULL, percent INTEGER NOT NULL, size INTEGER, sha256 TEXT, file TEXT, notes TEXT,
  fixes TEXT, created_ms INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS missions(
  id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, groups TEXT NOT NULL,
  created_ms INTEGER NOT NULL, ends_ms INTEGER, closed_ms INTEGER);
CREATE TABLE IF NOT EXISTS mission_answers(
  mission TEXT NOT NULL, device TEXT NOT NULL, result TEXT NOT NULL, comment TEXT NOT NULL, t INTEGER NOT NULL,
  PRIMARY KEY(mission, device));
CREATE TABLE IF NOT EXISTS admins(
  login TEXT PRIMARY KEY, password TEXT NOT NULL, totp TEXT NOT NULL, last_step INTEGER NOT NULL DEFAULT 0,
  created_ms INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS admin_sessions(
  hash TEXT PRIMARY KEY, login TEXT NOT NULL, csrf TEXT NOT NULL, created_ms INTEGER NOT NULL,
  last_ms INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS applications(
  id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE, phone_model TEXT NOT NULL, vehicle TEXT NOT NULL, powertrain TEXT NOT NULL,
  android_auto TEXT NOT NULL, obd TEXT NOT NULL, created_ms INTEGER NOT NULL, notice INTEGER NOT NULL,
  state TEXT NOT NULL DEFAULT 'pending', decided_ms INTEGER, invitation TEXT);
CREATE TABLE IF NOT EXISTS audit(t INTEGER NOT NULL, actor TEXT NOT NULL, action TEXT NOT NULL, target TEXT, detail TEXT);
"""
SESSION_MAX_MS = 12 * 3600_000
SESSION_IDLE_MS = 2 * 3600_000


def now_ms():
    return int(time.time() * 1000)


class Refused(Exception):
    """A request the rules refuse. [reason] is a stable word the app and the pages translate."""

    def __init__(self, reason, status=400):
        super().__init__(reason)
        self.reason, self.status = reason, status


def text(value, limit, required=False):
    value = "" if value is None else value
    if not isinstance(value, str):
        raise Refused("bad_request")
    value = "".join(c for c in value if c >= " " or c == "\n").strip()[:limit]
    if required and not value:
        raise Refused("bad_request")
    return value


def number(value, low, high, default=None):
    if value is None and default is not None:
        return default
    if isinstance(value, bool) or not isinstance(value, int) or not low <= value <= high:
        raise Refused("bad_request")
    return value


def one_of(value, allowed, default=None):
    if value is None and default is not None:
        return default
    if value not in allowed:
        raise Refused("bad_request")
    return value


def groups(value):
    if not isinstance(value, list) or len(value) > 32 or not all(isinstance(g, str) and GROUP_RE.match(g) for g in value):
        raise Refused("bad_request")
    return sorted(set(value))


def bucket(device, version_code):
    """0-99, stable for a device and a version: raising the percentage only ever adds devices."""
    return int(hashlib.sha256(("%s:%d" % (device, version_code)).encode()).hexdigest()[:8], 16) % 100


class Store:
    def __init__(self, path, clock=now_ms):
        self.path, self.clock = path, clock
        self._write = threading.RLock()
        self._local = threading.local()
        with self.tx() as db:
            db.executescript(SCHEMA)
            if not {"username", "suspended_ms"} <= {r["name"] for r in db.execute("PRAGMA table_info(testers)")}:
                raise RuntimeError("database made before the profiles (IDENTITY.md): never deployed, start from an empty one")
            if "consent" not in {r["name"] for r in db.execute("PRAGMA table_info(reports)")}:
                db.execute("ALTER TABLE reports ADD COLUMN consent INTEGER")  # installed on 23/12 without it, still empty
            # Created when a personal invitation could still open a second phone.
            db.execute("UPDATE invitations SET max_uses=1 WHERE kind!='group' AND max_uses>1")
        self.erasures = Erasures(path)
        with self.tx() as db:
            for e in self.erasures.read():
                self._apply(db, e)

    def db(self):
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(self.path, timeout=30)
            conn.row_factory = sqlite3.Row
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA synchronous=NORMAL")
            conn.execute("PRAGMA secure_delete=ON")  # an erased name or comment does not stay in free pages
            self._local.conn = conn
        return conn

    def tx(self):
        return _Tx(self)

    def one(self, sql, *args):
        r = self.db().execute(sql, args).fetchone()
        return dict(r) if r else None

    def all(self, sql, *args):
        return [dict(r) for r in self.db().execute(sql, args)]

    def audit(self, actor, action, target=None, detail=None):
        """Never a code, a key, a comment or an e-mail in [detail]."""
        with self.tx() as db:
            db.execute("INSERT INTO audit VALUES(?,?,?,?,?)", (self.clock(), actor, action, target, detail))

    # ---- erasures (erasures.py) ----------------------------------------------------------------------------------
    def _erase(self, act, **what):
        e = {"t": self.clock(), "act": act, **what}
        with self.tx() as db:
            self.erasures.add(**e)
            return self._apply(db, e)

    def _truncate_log(self):
        """Otherwise the write-ahead log keeps the erased words until the next purge."""
        if not self.db().in_transaction:
            self.db().execute("PRAGMA wal_checkpoint(TRUNCATE)")

    def _apply(self, db, e):
        """Done when asked, and again on every start, in the same order."""
        act, t, key = e["act"], e["t"], e["id"]
        if act in ("revoke_device", "revoke_invitation"):
            table = "devices" if act == "revoke_device" else "invitations"
            return db.execute("UPDATE %s SET revoked_ms=? WHERE id=? AND revoked_ms IS NULL" % table, (t, key)).rowcount > 0
        if act == "forget_email":
            return db.execute("UPDATE testers SET email=NULL WHERE id=?", (key,)).rowcount > 0
        if act == "application":
            return db.execute("DELETE FROM applications WHERE id=?", (key,)).rowcount > 0
        for i in e.get("invitations", ()):  # who leaves or is erased takes the application that brought them in
            db.execute("DELETE FROM applications WHERE invitation=?", (i,))
        if act == "report":
            return db.execute("DELETE FROM reports WHERE tester=? AND id=?", (key, e["report"])).rowcount > 0
        if act == "leave":  # what was sent after a later return stays: this runs again on every start
            db.execute("DELETE FROM mission_answers WHERE t<=? AND device IN (SELECT id FROM devices WHERE tester=?)", (t, key))
            db.execute("DELETE FROM reports WHERE tester=? AND received_ms<=?", (key, t))
            for i in e["invitations"]:  # its label may be a name
                db.execute("DELETE FROM invitations WHERE id=?", (i,))
            return db.execute("UPDATE testers SET tester_ms=NULL, grp='public', channel=? WHERE id=? AND tester_ms<=?",
                              (PLAY, key, t)).rowcount > 0
        db.execute("DELETE FROM mission_answers WHERE device IN (SELECT id FROM devices WHERE tester=?)", (key,))
        db.execute("DELETE FROM reports WHERE tester=?", (key,))
        db.execute("DELETE FROM devices WHERE tester=?", (key,))
        db.execute("DELETE FROM invitations WHERE tester=?", (key,))
        for i in e["invitations"]:  # in a backup older than the enrolment, the invitation is not tied to the tester yet
            db.execute("DELETE FROM invitations WHERE id=?", (i,))
        return db.execute("DELETE FROM testers WHERE id=?", (key,)).rowcount > 0

    # ---- invitations ---------------------------------------------------------------------------------------------
    def create_invitation(self, label, grp="proches", channel="alpha", max_uses=1, days=30, tester=None,
                          kind="invitation", from_device=None, ttl_ms=None):
        """Returns (invitation, code). The code is shown once: only its hash is stored.

        Only a group invitation has several uses, each one a different person. A personal link that is passed on, or opened
        by someone else, must not open the first person's profile: another phone needs its owner (transfer, recovery code)
        or a new invitation made for that tester.
        """
        label = text(label, 60, required=True)
        if not GROUP_RE.match(grp or ""):
            raise Refused("bad_request")
        one_of(channel, CHANNELS + (PLAY,))
        one_of(kind, ("invitation", "group", "transfer"))
        max_uses = number(max_uses, 1, 100) if kind == "group" else 1
        number(days, 1, 365)
        if tester and not self.one("SELECT id FROM testers WHERE id=?", tester):
            raise Refused("unknown_tester", 404)
        code, iid, now = codes.new_code(), "i-" + uuid.uuid4().hex[:8], self.clock()
        with self.tx() as db:
            db.execute("""INSERT INTO invitations(id,code_hash,hint,kind,label,tester,grp,channel,max_uses,created_ms,
                          expires_ms,from_device) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)""",
                       (iid, codes.digest(code), code[-4:], kind, label, tester, grp, channel, max_uses, now,
                        now + (ttl_ms or days * DAY_MS), from_device))
        return self.one("SELECT * FROM invitations WHERE id=?", iid), code

    def invitation(self, code):
        """The usable invitation of [code], or Refused with why it cannot be used."""
        clean = codes.normalize_code(code)
        inv = clean and self.one("SELECT * FROM invitations WHERE code_hash=?", codes.digest(clean))
        if not inv:
            raise Refused("unknown_code", 404)
        if inv["revoked_ms"]:
            raise Refused("revoked", 410)
        if inv["expires_ms"] <= self.clock():
            raise Refused("expired", 410)
        if inv["tester"]:
            t = self.one("SELECT suspended_ms FROM testers WHERE id=?", inv["tester"])
            if not t:
                raise Refused("revoked", 410)
        return inv

    def revoke_invitation(self, iid):
        return self._erase("revoke_invitation", id=iid)

    # ---- applications: a request to join, read by a person. Never a name, a phone number, an address or an IP ------
    @staticmethod
    def application(body):
        """The checked fields of an application, or Refused("bad_<field>")."""
        out = {}
        email = body.get("email")
        if not isinstance(email, str) or len(email.strip()) > 254 or not APPLY_EMAIL_RE.match(email.strip().lower()):
            raise Refused("bad_email")
        out["email"] = email.strip().lower()
        for k, limit in APPLICATION_TEXTS.items():
            v = body.get(k)
            if not isinstance(v, str) or not 2 <= len(text(v, limit + 1)) <= limit:
                raise Refused("bad_" + k)
            out[k] = text(v, limit)
        for k, allowed in (("powertrain", POWERTRAINS), ("android_auto", YES_NO), ("obd", YES_NO)):
            if not isinstance(body.get(k), str) or body[k] not in allowed:
                raise Refused("bad_" + k)
            out[k] = body[k]
        if body.get("consent") is not True:
            raise Refused("consent_required")
        if isinstance(body.get("notice"), bool) or body.get("notice") != APPLICATION_NOTICE:
            raise Refused("bad_notice")  # the page shows another text than the one in force: it must be read again
        return out

    def apply(self, body):
        """Stores one application per e-mail. An address already known changes nothing, and the caller is not told."""
        a, now = self.application(body), self.clock()
        with self.tx() as db:
            if self.one("SELECT 1 FROM applications WHERE email=?", a["email"]):
                return None
            if self.one("SELECT count(*) AS n FROM applications WHERE created_ms>?", now - DAY_MS)["n"] >= MAX_APPLICATIONS_PER_DAY:
                raise Refused("daily_limit", 429)
            aid = "a-" + uuid.uuid4().hex[:12]
            db.execute("""INSERT INTO applications(id,email,phone_model,vehicle,powertrain,android_auto,obd,created_ms,notice)
                          VALUES(?,?,?,?,?,?,?,?,?)""", (aid, a["email"], a["phone_model"], a["vehicle"], a["powertrain"],
                                                         a["android_auto"], a["obd"], now, APPLICATION_NOTICE))
        return aid

    def applications(self, state=None):
        state = None if state is None else one_of(state, APPLICATION_STATES)
        return self.all("""SELECT a.*, i.id IS NOT NULL AS invited FROM applications a LEFT JOIN invitations i ON i.id=a.invitation
                           WHERE (? IS NULL OR a.state=?) ORDER BY a.created_ms DESC""", state, state)

    def decide(self, aid, state):
        """The decision alone. An invitation, if any, is made apart (invite_applicant) and sent by the administrator."""
        one_of(state, ("accepted", "refused"))
        with self.tx() as db:
            a = self.one("SELECT invitation FROM applications WHERE id=?", aid)
            if not a:
                raise Refused("unknown_application", 404)
            if state == "refused" and a["invitation"] and self.one("SELECT 1 FROM invitations WHERE id=?", a["invitation"]):
                raise Refused("already_invited", 409)  # revoke or let the invitation go first
            db.execute("UPDATE applications SET state=?, decided_ms=? WHERE id=?", (state, self.clock(), aid))

    def invite_applicant(self, aid, label, grp="proches", channel=PLAY, days=30):
        """An ordinary personal invitation, tied to the accepted application so that both leave together."""
        with self.tx() as db:
            a = self.one("SELECT state,invitation FROM applications WHERE id=?", aid)
            if not a:
                raise Refused("unknown_application", 404)
            if a["state"] != "accepted":
                raise Refused("not_accepted", 409)
            old = a["invitation"] and self.one("SELECT revoked_ms,expires_ms FROM invitations WHERE id=?", a["invitation"])
            if old and not old["revoked_ms"] and old["expires_ms"] > self.clock():
                raise Refused("already_invited", 409)
            inv, code = self.create_invitation(label, grp, channel, 1, days)
            db.execute("UPDATE applications SET invitation=? WHERE id=?", (inv["id"], aid))
        return inv, code

    def delete_application(self, aid):
        if not self.one("SELECT 1 FROM applications WHERE id=?", aid):
            raise Refused("unknown_application", 404)
        with self.tx():
            done = self._erase("application", id=aid)
        self._truncate_log()
        return done

    # ---- devices -------------------------------------------------------------------------------------------------
    def enroll(self, code, install_id, username=None, email=None, version_code=None, platform=None, age_15=False):
        """Exchanges an invitation for an access of this device only. Returns (device row, key, is_new).

        A new tester chooses a unique user name. A code for changing phones finds the person it already has.

        The same installation asking again (answer lost, app killed) gets a new key and uses nothing up.
        """
        if not isinstance(install_id, str) or not UUID_RE.match(install_id):
            raise Refused("bad_request")
        email = self._email(email)
        version_code = None if version_code is None else number(version_code, 1, 2 ** 31)
        now, key, install = self.clock(), codes.new_key("vtd"), codes.digest(install_id)
        with self.tx() as db:
            inv = self.invitation(code)
            again = self.one("SELECT * FROM devices WHERE install_hash=? AND invitation=? AND revoked_ms IS NULL",
                             install, inv["id"])
            if again:
                db.execute("UPDATE devices SET key_hash=?, version_code=coalesce(?,version_code) WHERE id=?",
                           (codes.digest(key), version_code, again["id"]))
                if username and inv["kind"] != "transfer":  # may have been corrected since the answer was lost
                    self._take_username(db, again["tester"], username)
                return self.device(again["id"]), key, False
            if inv["uses"] >= inv["max_uses"]:
                raise Refused("used_up", 410)
            tester = inv["tester"]
            if tester is None:
                self._age(age_15)
                if not username:
                    raise Refused("username_required")
                tester = str(uuid.uuid4())
                db.execute("INSERT INTO testers(id,name,email,grp,channel,created_ms,age_ms,tester_ms) VALUES(?,?,?,?,?,?,?,?)",
                           (tester, "", email, inv["grp"], inv["channel"], now, now, now))
                self._take_username(db, tester, username)
                if inv["kind"] == "invitation":
                    # Kept for the answer lost on the way, and for the erasure of the invitation with its owner.
                    db.execute("UPDATE invitations SET tester=? WHERE id=?", (tester, inv["id"]))
            if inv["kind"] == "transfer":
                db.execute("UPDATE devices SET revoked_ms=? WHERE id=? AND revoked_ms IS NULL", (now, inv["from_device"]))
            did = self._add_device(db, tester, inv["id"], install, key, version_code, platform and one_of(platform, PLATFORMS))
            db.execute("UPDATE invitations SET uses=uses+1 WHERE id=?", (inv["id"],))
        return self.device(did), key, True

    def _add_device(self, db, user, invitation, install, key, version_code, platform):
        if self.one("SELECT count(*) AS n FROM devices WHERE tester=? AND revoked_ms IS NULL", user)["n"] >= MAX_DEVICES:
            raise Refused("too_many_devices", 409)
        did, now = "d-" + uuid.uuid4().hex[:12], self.clock()
        db.execute("""INSERT INTO devices(id,tester,invitation,install_hash,key_hash,version_code,platform,created_ms,last_seen_ms)
                      VALUES(?,?,?,?,?,?,?,?,?)""", (did, user, invitation, install, codes.digest(key), version_code, platform, now, now))
        return did

    # ---- profiles (docs/volt/IDENTITY.md): a user is a row of `testers`, a tester once tester_ms is set ----------
    def username_problem(self, name, user=None):
        """None when [name] is free (or already the one of [user]), else a short reason."""
        key = codes.username_key(name)
        if key is None:
            return "bad_username"
        if any(w in key for w in RESERVED):
            return "reserved"
        r = self.one("SELECT id FROM testers WHERE username_key=?", key)
        return "taken" if r and r["id"] != user else None

    def _take_username(self, db, user, name):
        problem = self.username_problem(name, user)
        if problem:
            raise Refused(problem, 409 if problem == "taken" else 400)
        db.execute("UPDATE testers SET username=?, username_key=?, name=? WHERE id=?", (name, codes.username_key(name), name, user))

    def register(self, username, install_id, email=None, version_code=None, platform=None, age_15=False):
        """A profile, or without [username] an access that only serves a volunteer's telemetry: (device, key, recovery code)."""
        if not isinstance(install_id, str) or not UUID_RE.match(install_id):
            raise Refused("bad_request")
        self._age(age_15)
        email = self._email(email)
        version_code = None if version_code is None else number(version_code, 1, 2 ** 31)
        user, key = str(uuid.uuid4()), codes.new_key("vtd")
        recovery = codes.new_code(codes.RECOVERY_CHARS) if username is not None else None
        with self.tx() as db:
            problem = self.username_problem(username) if username is not None else None
            # The same installation asks again: the answer was lost on the way, the name is still its own.
            install = codes.digest(install_id)
            mine = problem == "taken" and self.one("""SELECT t.id, d.id AS device FROM testers t JOIN devices d ON d.tester=t.id
                WHERE t.username_key=? AND d.install_hash=? AND d.revoked_ms IS NULL""", codes.username_key(username), install)
            if mine:
                self.revoke_device(mine["device"])
                did = self._add_device(db, mine["id"], None, install, key, version_code, platform and one_of(platform, PLATFORMS))
                return self.device(did), key, self.new_recovery(mine["id"])
            if problem:
                raise Refused(problem, 409 if problem == "taken" else 400)
            db.execute("""INSERT INTO testers(id,name,email,grp,channel,created_ms,age_ms,username,username_key,recovery_hash)
                          VALUES(?,?,?,?,?,?,?,?,?,?)""",
                       (user, username or "", email, "public", PLAY, self.clock(), self.clock(), username,
                        username and codes.username_key(username), recovery and codes.digest(recovery)))
            did = self._add_device(db, user, None, install, key, version_code, platform and one_of(platform, PLATFORMS))
        return self.device(did), key, recovery

    def recover(self, code, install_id, version_code=None, platform=None):
        """A new access of the profile whose recovery code this is; the code is replaced."""
        if not isinstance(install_id, str) or not UUID_RE.match(install_id):
            raise Refused("bad_request")
        version_code = None if version_code is None else number(version_code, 1, 2 ** 31)
        code, key, install = codes.normalize_code(code, codes.RECOVERY_CHARS), codes.new_key("vtd"), codes.digest(install_id)
        with self.tx() as db:
            user = code and self.one("SELECT id FROM testers WHERE recovery_hash=?", codes.digest(code))
            if not user:
                raise Refused("unknown_code", 404)
            # The same installation again, or the phone being replaced: the oldest access gives its place up.
            mine = self.all("""SELECT id FROM devices WHERE tester=? AND revoked_ms IS NULL
                               ORDER BY install_hash=? DESC, last_seen_ms""", user["id"], install)
            again = self.one("SELECT id FROM devices WHERE tester=? AND install_hash=? AND revoked_ms IS NULL", user["id"], install)
            if again or len(mine) >= MAX_DEVICES:
                self.revoke_device(mine[0]["id"])
            did = self._add_device(db, user["id"], None, install, key, version_code, platform and one_of(platform, PLATFORMS))
            return self.device(did), key, self.new_recovery(user["id"])

    def new_recovery(self, user):
        code = codes.new_code(codes.RECOVERY_CHARS)
        with self.tx() as db:
            db.execute("UPDATE testers SET recovery_hash=? WHERE id=?", (codes.digest(code), user))
        return code

    def set_profile(self, user, change):
        """The recovery code when [user] takes a first name (invited tester, volunteer), else None."""
        first = None
        with self.tx() as db:
            t = self.one("SELECT username,age_ms FROM testers WHERE id=?", user)
            if t["username"] is None:
                if not change.get("username"):
                    raise Refused("no_profile", 409)
                self._age(t["age_ms"] is not None)
            if "username" in change:
                self._take_username(db, user, change["username"])
                if t["username"] is None:
                    first = self.new_recovery(user)
            if "email" in change and not change["email"]:
                self._erase("forget_email", id=user)
            elif "email" in change:
                db.execute("UPDATE testers SET email=? WHERE id=?", (self._email(change["email"]), user))
        self._truncate_log()
        return first

    def join(self, device, code):
        """An existing profile accepts an invitation: same user, same phone, now a tester. A volunteer first takes a name."""
        if device["username"] is None:
            raise Refused("username_required", 409)
        with self.tx() as db:
            inv = self.invitation(code)
            if inv["kind"] != "invitation" or inv["tester"] not in (None, device["tester"]):
                raise Refused("unknown_code", 404)
            if inv["tester"] is None:
                if inv["uses"] >= inv["max_uses"]:
                    raise Refused("used_up", 410)
                db.execute("UPDATE invitations SET uses=uses+1, tester=? WHERE id=?", (device["tester"], inv["id"]))
            db.execute("UPDATE testers SET grp=?, channel=?, tester_ms=coalesce(tester_ms,?) WHERE id=?",
                       (inv["grp"], inv["channel"], self.clock(), device["tester"]))
        return self.device(device["id"])

    def leave(self, user):
        """Out of the tester programme, reports, answers and invitations erased; the profile stays."""
        with self.tx():
            done = self._erase("leave", id=user, invitations=self._invitations_of(user))
        self._truncate_log()
        return done

    def _invitations_of(self, user):
        return [r["id"] for r in self.all("SELECT id FROM invitations WHERE tester=?", user)]

    @staticmethod
    def _age(declared):
        """Fifteen at least, declared with a tick: no date of birth is asked for, only when it was ticked is kept."""
        if declared is not True:
            raise Refused("age_required")

    @staticmethod
    def _email(value):
        email = text(value, 254) or None
        if email and not EMAIL_RE.match(email):
            raise Refused("bad_email")
        return email

    def import_access(self, login, password, name):
        """An access that exists already in Caddy's basic_auth, so that a phone enrolled before keeps working."""
        if not LOGIN_RE.match(login) or len(password) < 16:
            raise Refused("bad_request")
        now, tid = self.clock(), str(uuid.uuid4())
        with self.tx() as db:
            db.execute("INSERT INTO testers(id,name,grp,channel,created_ms,tester_ms) VALUES(?,?,?,?,?,?)", (tid, name, "dev", "dev", now, now))
            db.execute("INSERT INTO devices(id,tester,key_hash,created_ms) VALUES(?,?,?,?)",
                       (login, tid, codes.digest(password), now))
        return self.device(login)

    def device(self, did):
        return self.one("""SELECT d.*, t.name, t.username, t.email, t.grp, t.channel, t.suspended_ms, t.tester_ms FROM devices d JOIN testers t ON t.id=d.tester
                           WHERE d.id=?""", did)

    def authenticate(self, login, key):
        """The active device [login] with [key], or None. Called for every private download: one indexed read."""
        if not login or not key:
            return None
        d = self.one("""SELECT d.*, t.name, t.username, t.email, t.grp, t.channel, t.suspended_ms, t.tester_ms FROM devices d JOIN testers t ON t.id=d.tester
                        WHERE d.key_hash=? AND d.id=? AND d.revoked_ms IS NULL""",
                     codes.digest(key), login)
        return d

    def seen(self, device, version_code=None):
        """Last contact, kept to the day: enough to spot an abandoned phone, not to follow someone's hours."""
        day = self.clock() // DAY_MS * DAY_MS
        if device["last_seen_ms"] and device["last_seen_ms"] >= day and version_code in (None, device["version_code"]):
            return
        with self.tx() as db:
            db.execute("UPDATE devices SET last_seen_ms=?, version_code=coalesce(?,version_code) WHERE id=?",
                       (day, version_code, device["id"]))

    def set_telemetry_client(self, did, client):
        with self.tx() as db:
            db.execute("UPDATE devices SET telemetry_client=? WHERE id=?", (client, did))

    def revoke_device(self, did):
        return self._erase("revoke_device", id=did)

    def set_tester(self, tid, grp=None, channel=None, note=None):
        with self.tx() as db:
            if not self.one("SELECT id FROM testers WHERE id=?", tid):
                raise Refused("unknown_tester", 404)
            if grp is not None:
                if not GROUP_RE.match(grp):
                    raise Refused("bad_request")
                db.execute("UPDATE testers SET grp=? WHERE id=?", (grp, tid))
            if channel is not None:
                db.execute("UPDATE testers SET channel=? WHERE id=?", (one_of(channel, CHANNELS + (PLAY,)), tid))
            if note is not None:
                db.execute("UPDATE testers SET note=? WHERE id=?", (text(note, 500), tid))

    # ---- suspension: what the service gives is withheld, never the map nor the rights over one's data --------------
    def suspend(self, tid, reason, message):
        """[message] is what the person reads: which facts, in plain words."""
        reason, message = one_of(reason, SUSPEND_REASONS), text(message, 1000, required=True)
        with self.tx() as db:
            if not db.execute("""UPDATE testers SET suspended_ms=?, suspend_reason=?, suspend_text=?, appeal_ms=NULL,
                                 appeal_text=NULL, appeal_answer=NULL WHERE id=? AND suspended_ms IS NULL""",
                              (self.clock(), reason, message, tid)).rowcount:
                raise Refused("unknown_tester", 404)

    def appeal(self, tid, message):
        """One at a time; another may follow an answer."""
        message = text(message, 2000, required=True)
        with self.tx() as db:
            if not db.execute("""UPDATE testers SET appeal_ms=?, appeal_text=?, appeal_answer=NULL WHERE id=?
                                 AND suspended_ms IS NOT NULL AND (appeal_ms IS NULL OR appeal_answer IS NOT NULL)""",
                              (self.clock(), message, tid)).rowcount:
                raise Refused("appeal_waiting", 409)

    def answer_appeal(self, tid, message):
        message = text(message, 1000, required=True)
        with self.tx() as db:
            if not db.execute("UPDATE testers SET appeal_answer=? WHERE id=? AND appeal_ms IS NOT NULL", (message, tid)).rowcount:
                raise Refused("no_appeal", 404)

    def lift(self, tid):
        """Everything is given back, and nothing remains of the suspension but two lines of the audit."""
        with self.tx() as db:
            db.execute("""UPDATE testers SET suspended_ms=NULL, suspend_reason=NULL, suspend_text=NULL, appeal_ms=NULL,
                          appeal_text=NULL, appeal_answer=NULL WHERE id=?""", (tid,))

    def suspension(self, tid):
        """What the person is told, or None."""
        r = self.one("""SELECT suspended_ms AS since_ms, suspend_reason AS reason, suspend_text AS message, appeal_ms,
                        appeal_text AS appeal, appeal_answer AS answer FROM testers WHERE id=?""", tid)
        return r if r and r["since_ms"] else None

    def tester_devices(self, tid):
        return self.all("SELECT * FROM devices WHERE tester=? ORDER BY created_ms", tid)

    def erase_tester(self, tid):
        """Right to erasure: the person, the devices, the reports and answers. The audit keeps ids, never names."""
        with self.tx():
            done = self._erase("erase", id=tid, invitations=self._invitations_of(tid), devices=[d["id"] for d in self.tester_devices(tid)])
        self._truncate_log()
        return done

    def was_erased(self, device):
        """The person of this phone was erased here, in the last 60 days. The id is random: it says nothing else."""
        return device in self.erased_devices()

    def erased_devices(self):
        return {d for e in self.erasures.read() for d in e.get("devices", ())}

    def find(self, who):
        """The people behind an e-mail address or a user name, for a request that comes without a phone."""
        return self.all("""SELECT id,username,name,email,created_ms,tester_ms,(SELECT count(*) FROM devices WHERE tester=testers.id) AS phones
                           FROM testers WHERE lower(email)=lower(?) OR username_key=? ORDER BY created_ms""", who, codes.username_key(who))

    def export_tester(self, tid):
        t = self.one("SELECT id,username,name,email,grp,channel,created_ms,age_ms,tester_ms FROM testers WHERE id=?", tid)
        return {
            "tester": t,
            "suspension": self.suspension(tid),
            "devices": self.all("SELECT id,platform,version_code,created_ms,last_seen_ms,revoked_ms FROM devices WHERE tester=?", tid),
            "reports": [self._report(r) for r in self.all("""SELECT id,t,category,source,comment,context,version_code,status,
                         answer,fixed_in,consent,screenshot IS NOT NULL AS has_screenshot FROM reports WHERE tester=?""", tid)],
            "missions": self.all("""SELECT a.mission,a.result,a.comment,a.t FROM mission_answers a JOIN devices d
                         ON d.id=a.device WHERE d.tester=?""", tid),
        }

    # ---- private downloads ---------------------------------------------------------------------------------------
    def ticket(self, version_code):
        """A short link to one APK, for the invitation page: the browser has no device access yet."""
        value, now = codes.new_key("tk"), self.clock()
        with self.tx() as db:
            db.execute("DELETE FROM tickets WHERE expires_ms<?", (now,))
            db.execute("INSERT INTO tickets VALUES(?,?,?)", (codes.digest(value), version_code, now + TICKET_MS))
        return value

    def ticket_allows(self, value, path):
        m = APK_RE.search(path)
        t = m and self.one("SELECT * FROM tickets WHERE hash=?", codes.digest(value or ""))
        return bool(t and t["expires_ms"] > self.clock() and t["version_code"] == int(m.group(1)))

    def device_may_download(self, device, path):
        """Any private file for a tester, except the APK of a version held back from this device."""
        if not device["tester_ms"]:
            return False
        m = APK_RE.search(path)
        return not m or not device["suspended_ms"] and device["channel"] != PLAY and self.offered(device, int(m.group(1)))

    # ---- releases ------------------------------------------------------------------------------------------------
    def put_release(self, r):
        vc = number(r.get("version_code"), 1, 2 ** 31)
        row = (vc, text(r.get("name"), 60, required=True), one_of(r.get("channel"), CHANNELS + (PLAY,)),
               one_of(r.get("state"), RELEASE_STATES, "paused"), json.dumps(groups(r.get("groups", []))),
               number(r.get("percent"), 0, 100, 100), r.get("size"), r.get("sha256"), text(r.get("file"), 120) or None,
               text(r.get("notes"), 4000), text(r.get("fixes"), 2000), self.clock())
        with self.tx() as db:
            db.execute("""INSERT INTO releases VALUES(?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(version_code) DO UPDATE SET
                name=excluded.name, channel=excluded.channel, state=excluded.state, groups=excluded.groups,
                percent=excluded.percent, size=coalesce(excluded.size,size), sha256=coalesce(excluded.sha256,sha256),
                file=coalesce(excluded.file,file), notes=excluded.notes, fixes=excluded.fixes""", row)
        return self.release(vc)

    def release(self, vc):
        r = self.one("SELECT * FROM releases WHERE version_code=?", vc)
        if r:
            r["groups"] = json.loads(r["groups"])
        return r

    def releases(self):
        return [self.release(r["version_code"]) for r in self.all("SELECT version_code FROM releases ORDER BY version_code DESC")]

    def set_rollout(self, vc, state=None, groups_=None, percent=None):
        r = self.release(vc)
        if not r:
            raise Refused("unknown_release", 404)
        state = one_of(state, RELEASE_STATES, r["state"])
        if r["state"] == "withdrawn" and state != "withdrawn":
            raise Refused("withdrawn_is_final", 409)  # phones were told it is defective: publish a higher version
        with self.tx() as db:
            db.execute("UPDATE releases SET state=?, groups=?, percent=? WHERE version_code=?",
                       (state, json.dumps(r["groups"] if groups_ is None else groups(groups_)),
                        number(percent, 0, 100, r["percent"]), vc))
        return self.release(vc)

    def offered(self, device, vc):
        """Whether [device] may take version [vc]. A version this server does not know is left to the signed manifest."""
        r = self.release(vc)
        if not r:
            return True
        if PLAY in (r["channel"], device["channel"]):
            # Play decides who gets it; here a version is only marked defective, and the app then says so.
            return r["channel"] == device["channel"] and r["state"] != "withdrawn"
        if r["state"] != "active" or CHANNELS.index(r["channel"]) < CHANNELS.index(device["channel"]):
            return False
        if r["groups"] and device["grp"] not in r["groups"]:
            return False
        return bucket(device["id"], vc) < r["percent"]

    def newest(self, did):
        """The newest open version of this device's channel, or None."""
        device = self.device(did)
        return next((r["version_code"] for r in self.releases()
                     if r["state"] == "active" and self.offered(device, r["version_code"])), None)

    def held(self, device):
        return [r["version_code"] for r in self.releases() if not self.offered(device, r["version_code"])]

    def apk_for(self, invitation):
        """Newest version a new device of this invitation would get, ignoring the percentage: it has nothing yet."""
        if invitation["channel"] == PLAY:
            return None
        for r in self.releases():
            ok = r["channel"] != PLAY and r["state"] == "active" and r["file"] and (not r["groups"] or invitation["grp"] in r["groups"])
            if ok and CHANNELS.index(r["channel"]) >= CHANNELS.index(invitation["channel"]):
                return r
        return None

    # ---- reports -------------------------------------------------------------------------------------------------
    def add_report(self, device, body, screenshot=None):
        rid = body.get("id")
        if not isinstance(rid, str) or not UUID_RE.match(rid):
            raise Refused("bad_request")
        now = self.clock()
        t = number(body.get("t"), 1, now + DAY_MS)
        context = {} if body.get("context") is None else body["context"]
        if not isinstance(context, dict):
            raise Refused("bad_request")
        consent = body.get("consent")  # version of the text agreed to for this very report, its picture included
        if isinstance(consent, bool) or not isinstance(consent, int) or consent < 1:
            raise Refused("consent_required")
        packed = json.dumps(context, ensure_ascii=False, separators=(",", ":"))
        if len(packed) > MAX_CONTEXT:
            raise Refused("too_large", 413)
        if screenshot is not None and (len(screenshot) > MAX_SCREENSHOT or screenshot[:3] != b"\xff\xd8\xff"):
            raise Refused("bad_screenshot")
        row = (rid, device["id"], device["tester"], t, now, one_of(body.get("category"), CATEGORIES),
               one_of(body.get("source"), SOURCES, "form"), text(body.get("comment"), MAX_COMMENT), packed,
               body.get("version_code") if isinstance(body.get("version_code"), int) else device["version_code"], screenshot, consent)
        with self.tx() as db:
            if self.one("SELECT id FROM reports WHERE device=? AND id=?", device["id"], rid):
                return False
            n = db.execute("SELECT count(*) FROM reports WHERE device=? AND received_ms>?", (device["id"], now - DAY_MS)).fetchone()[0]
            if n >= MAX_REPORTS_PER_DAY:
                raise Refused("too_many", 429)
            db.execute("""INSERT INTO reports(id,device,tester,t,received_ms,category,source,comment,context,version_code,
                          screenshot,consent) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)""", row)
        return True

    @staticmethod
    def _report(r):
        r = dict(r)
        r["context"] = json.loads(r["context"])
        return r

    def erase_report(self, user, rid):
        if not self.one("SELECT id FROM reports WHERE tester=? AND id=?", user, rid):
            return False
        with self.tx():
            done = self._erase("report", id=user, report=rid)
        self._truncate_log()
        return done

    def my_reports(self, device):
        """What the tester sees of their own reports: their words and what became of them."""
        return self.all("""SELECT id,t,category,comment,status,answer,fixed_in FROM reports WHERE tester=?
                           ORDER BY t DESC LIMIT 100""", device["tester"])

    def reports(self, status=None, limit=500):
        rows = self.all("""SELECT r.id,r.device,r.tester,r.t,r.received_ms,r.category,r.source,r.comment,r.context,
            r.version_code,r.status,r.topic,r.fixed_in,r.answer,r.screenshot IS NOT NULL AS has_screenshot,t.name
            FROM reports r JOIN testers t ON t.id=r.tester WHERE (? IS NULL OR r.status=?) ORDER BY r.received_ms DESC
            LIMIT ?""", status, status, limit)
        return [self._report(r) for r in rows]

    def screenshot(self, device, rid):
        r = self.one("SELECT screenshot FROM reports WHERE device=? AND id=?", device, rid)
        return r["screenshot"] if r else None

    def update_report(self, device, rid, change):
        r = self.one("SELECT status,topic,fixed_in,answer,closed_ms FROM reports WHERE device=? AND id=?", device, rid)
        if not r:
            raise Refused("unknown_report", 404)
        status = one_of(change.get("status"), STATUSES, r["status"])
        fixed_in = number(change["fixed_in"], 1, 2 ** 31) if change.get("fixed_in") else r["fixed_in"]
        if status == "fixed" and not fixed_in:
            raise Refused("fixed_in_required")
        closed = (r["closed_ms"] or self.clock()) if status in ("fixed", "closed") else None
        with self.tx() as db:
            db.execute("UPDATE reports SET status=?, topic=?, fixed_in=?, answer=?, closed_ms=? WHERE device=? AND id=?",
                       (status, text(change.get("topic", r["topic"]), 80) or None, fixed_in,
                        text(change.get("answer", r["answer"]), 500) or None, closed, device, rid))

    # ---- missions ------------------------------------------------------------------------------------------------
    def create_mission(self, m):
        mid, now = "m-" + uuid.uuid4().hex[:8], self.clock()
        with self.tx() as db:
            db.execute("INSERT INTO missions VALUES(?,?,?,?,?,?,?,NULL)",
                       (mid, one_of(m.get("kind"), MISSION_KINDS), text(m.get("title"), 80, required=True), text(m.get("body"), 500, required=True),
                        json.dumps(groups(m.get("groups", []))), now, now + number(m.get("days"), 1, 90, 14) * DAY_MS))
        return mid

    def close_mission(self, mid):
        with self.tx() as db:
            return db.execute("UPDATE missions SET closed_ms=? WHERE id=? AND closed_ms IS NULL", (self.clock(), mid)).rowcount > 0

    def missions(self):
        out = []
        for m in self.all("SELECT * FROM missions ORDER BY created_ms DESC"):
            m["groups"] = json.loads(m["groups"])
            m["answers"] = self.all("SELECT result,comment,t FROM mission_answers WHERE mission=? ORDER BY t DESC", m["id"])
            out.append(m)
        return out

    def missions_for(self, device):
        """Open missions this phone has not answered. Nothing says who else got them, or that they were not done."""
        now, out = self.clock(), []
        if not device["tester_ms"]:
            return out
        done = {r["mission"] for r in self.all("SELECT mission FROM mission_answers WHERE device=?", device["id"])}
        for m in self.all("SELECT * FROM missions WHERE closed_ms IS NULL AND ends_ms>? ORDER BY created_ms", now):
            g = json.loads(m["groups"])
            if m["id"] not in done and (not g or device["grp"] in g):
                out.append({k: m[k] for k in ("id", "kind", "title", "body", "ends_ms")})
        return out

    def answer_mission(self, device, mid, body):
        if not self.one("SELECT id FROM missions WHERE id=?", mid):
            raise Refused("unknown_mission", 404)
        with self.tx() as db:
            db.execute("INSERT OR REPLACE INTO mission_answers VALUES(?,?,?,?,?)",
                       (mid, device["id"], one_of(body.get("result"), MISSION_RESULTS), text(body.get("comment"), 500), self.clock()))

    # ---- administrator -------------------------------------------------------------------------------------------
    def set_admin(self, login, password):
        if not LOGIN_RE.match(login) or len(password) < 14:
            raise Refused("password_too_short")
        secret = codes.new_totp_secret()
        with self.tx() as db:
            db.execute("INSERT OR REPLACE INTO admins(login,password,totp,created_ms) VALUES(?,?,?,?)",
                       (login, codes.hash_password(password), secret, self.clock()))
            db.execute("DELETE FROM admin_sessions WHERE login=?", (login,))
        return secret

    def login(self, login, password, otp):
        """(session token, csrf) or None. The answer never says which of the three was wrong."""
        a = self.one("SELECT * FROM admins WHERE login=?", login if isinstance(login, str) else "")
        # Same work for an unknown login, so the time taken does not tell whether it exists.
        good = codes.check_password(password if isinstance(password, str) else "", a["password"] if a else _NOBODY)
        with self.tx() as db:
            last = self.one("SELECT last_step FROM admins WHERE login=?", login)["last_step"] if a else 0
            step = codes.totp_step(a["totp"], otp, last, self.clock() / 1000) if a and good else None
            if step is None:
                return None
            token, csrf, now = codes.new_key("va"), codes.new_key("cs"), self.clock()
            db.execute("UPDATE admins SET last_step=? WHERE login=?", (step, login))
            db.execute("DELETE FROM admin_sessions WHERE created_ms<?", (now - SESSION_MAX_MS,))
            db.execute("INSERT INTO admin_sessions VALUES(?,?,?,?,?)", (codes.digest(token), login, csrf, now, now))
        return token, csrf

    def admin_session(self, token):
        s = token and self.one("SELECT * FROM admin_sessions WHERE hash=?", codes.digest(token))
        now = self.clock()
        if not s or now - s["created_ms"] > SESSION_MAX_MS or now - s["last_ms"] > SESSION_IDLE_MS:
            return None
        if now - s["last_ms"] > 60_000:
            with self.tx() as db:
                db.execute("UPDATE admin_sessions SET last_ms=? WHERE hash=?", (now, s["hash"]))
        return s

    def logout(self, token):
        with self.tx() as db:
            db.execute("DELETE FROM admin_sessions WHERE hash=?", (codes.digest(token),))

    # ---- overview and upkeep -------------------------------------------------------------------------------------
    def testers(self):
        out = []
        for t in self.all("""SELECT id,username,name,email,grp,channel,note,created_ms,suspended_ms,suspend_reason,suspend_text,
                              appeal_ms,appeal_text,appeal_answer,tester_ms FROM testers
                             WHERE tester_ms IS NOT NULL ORDER BY created_ms DESC"""):
            t["devices"] = self.all("""SELECT id,platform,version_code,created_ms,last_seen_ms,revoked_ms,telemetry_client IS NOT NULL
                                       AS telemetry FROM devices WHERE tester=? ORDER BY created_ms""", t["id"])
            out.append(t)
        return out

    def sharing_phones(self):
        return self.all("""SELECT id,tester,platform,version_code,telemetry_client FROM devices
                           WHERE revoked_ms IS NULL AND telemetry_client IS NOT NULL ORDER BY created_ms""")

    def invitations(self):
        return self.all("""SELECT id,hint,kind,label,tester,grp,channel,max_uses,uses,created_ms,expires_ms,revoked_ms
                           FROM invitations WHERE kind!='transfer' ORDER BY created_ms DESC""")

    def purge(self, forget=lambda device: True):
        """Screenshots go 90 days after a report is closed, reports after a year, dead invitations after 90 days.

        An application waiting for a year goes, a refused one after 30 days. An accepted one stays as long as its invitation
        (which leaves with the tester, or 90 days after expiring unused); accepted without invitation, a year.

        An access unused for a year is withdrawn; withdrawn accesses go after 30 days, once the telemetry has cut its side
        (server.clean_revoked) and [forget] says it holds nothing more of that phone: this row is the only link between a
        person and what the phone had sent. A tester with no access left goes with the last one.
        """
        now, gone = self.clock(), []
        for d in self.all("SELECT * FROM devices WHERE revoked_ms<? AND telemetry_client IS NULL", now - REVOKED_DAYS * DAY_MS):
            if not forget(d):
                break  # the telemetry is away: next time
            gone.append(d)
        with self.tx() as db:
            db.execute("UPDATE reports SET screenshot=NULL WHERE closed_ms<?", (now - 90 * DAY_MS,))
            n = db.execute("DELETE FROM reports WHERE received_ms<?", (now - 365 * DAY_MS,)).rowcount
            db.execute("DELETE FROM invitations WHERE expires_ms<? AND tester IS NULL", (now - 90 * DAY_MS,))
            db.execute("DELETE FROM invitations WHERE kind='transfer' AND expires_ms<?", (now - DAY_MS,))
            db.execute("DELETE FROM applications WHERE state='pending' AND created_ms<?", (now - PENDING_DAYS * DAY_MS,))
            db.execute("DELETE FROM applications WHERE state='refused' AND decided_ms<?", (now - REFUSED_DAYS * DAY_MS,))
            db.execute("""DELETE FROM applications WHERE state='accepted' AND (invitation IS NULL AND decided_ms<?
                          OR invitation IS NOT NULL AND invitation NOT IN (SELECT id FROM invitations))""", (now - PENDING_DAYS * DAY_MS,))
            db.execute("DELETE FROM tickets WHERE expires_ms<?", (now,))
            db.execute("DELETE FROM audit WHERE t<?", (now - 365 * DAY_MS,))
            db.execute("UPDATE devices SET revoked_ms=? WHERE revoked_ms IS NULL AND coalesce(last_seen_ms,created_ms)<?",
                       (now, now - INACTIVE_DAYS * DAY_MS))
            for d in gone:
                db.execute("DELETE FROM mission_answers WHERE device=?", (d["id"],))
                db.execute("DELETE FROM devices WHERE id=?", (d["id"],))
            for tid in {d["tester"] for d in gone}:
                if not self.one("SELECT 1 FROM devices WHERE tester=?", tid):
                    self.erase_tester(tid)
        self.db().execute("PRAGMA wal_checkpoint(TRUNCATE)")  # the write-ahead log still has the pages as they were
        self.erasures.trim(now)
        return n

    def backup(self, path):
        dst = sqlite3.connect(path)
        try:
            with dst:
                self.db().backup(dst)
        finally:
            dst.close()


class _Tx:
    """One writer at a time; nested use joins the outer transaction."""

    def __init__(self, store):
        self.store = store

    def __enter__(self):
        self.store._write.acquire()
        db = self.store.db()
        self.outer = not db.in_transaction
        if self.outer:
            db.execute("BEGIN IMMEDIATE")
        return db

    def __exit__(self, kind, *_):
        db = self.store.db()
        try:
            if self.outer:
                db.commit() if kind is None else db.rollback()
        finally:
            self.store._write.release()


_NOBODY = codes.hash_password("no such administrator")
