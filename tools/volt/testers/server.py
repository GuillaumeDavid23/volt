"""VoltNav tester programme server (standard library only): invitations, one access per device, reports, back office.

Three doors, all behind the VPS's Caddy (deploy/voltnav-testers.inc):
  /api/v1/...    the invitation page and the app
  /admin/...     the back office: password, one-time code, session cookie, CSRF token
  /internal/auth Caddy's forward_auth for /updates, /maps, /packs and /catalog.json (never routed from outside)

Environment: DB_PATH, LISTEN_HOST, PORT, TRUST_PROXY=1, COOKIE_SECURE=1, PUBLIC_URL, TELEMETRY_URL,
APPLICATIONS_OPEN=1 (applications from the site are refused and nothing is stored without it),
TELEMETRY_PROVISION_FILE and TELEMETRY_READER_FILE (files holding one token each, never in the environment or Git).
"""

import base64
import binascii
import gzip
import hashlib
import hmac
import io
import ipaddress
import json
import os
import sys
import threading
import time
import traceback
from http.cookies import CookieError, SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

import insights
from store import APPLICATION_NOTICE, PLAY, Refused, Store
from telemetry_link import TelemetryLink

HERE = os.path.dirname(os.path.abspath(__file__))
ADMIN = os.path.join(HERE, "admin")
STATIC = {"/admin/": ("index.html", "text/html; charset=utf-8"), "/admin/app.js": ("app.js", "text/javascript; charset=utf-8"),
          "/admin/style.css": ("style.css", "text/css; charset=utf-8"), "/admin/qr.js": ("qr.js", "text/javascript; charset=utf-8")}
MAX_BODY = 3 * 1024 * 1024
MAX_INFLATED = 4 * 1024 * 1024
COOKIE = "volt_admin"
NEW_PER_MIN = 5
APPLY_PER_MIN = 2  # applications from one address
MAX_APPLY_BODY = 4096
APPLY_KEYS = {"email", "phone_model", "vehicle", "powertrain", "android_auto", "obd", "consent", "notice", "website", "token"}
APPLY_MIN_MS = 3000  # nobody fills six fields faster
APPLY_MAX_MS = 2 * 3600_000
RECEIVED = {"status": "received"}  # the one answer to an application: first, repeated or dropped


class Limiter:
    """Requests per minute, and failures (wrong code, key or password) per address, in memory."""

    def __init__(self, per_min=60, max_failures=10, window_s=600, ban_s=900, clock=time.monotonic):
        self.per_min, self.max_failures, self.window_s, self.ban_s, self.clock = per_min, max_failures, window_s, ban_s, clock
        self.lock, self.hits, self.failures = threading.Lock(), {}, {}

    @staticmethod
    def key(addr):
        """An IPv6 customer owns a whole /64: counting single addresses would limit nothing."""
        try:
            ip = ipaddress.ip_address(addr)
        except ValueError:
            return addr
        return str(ipaddress.ip_network((ip, 64), strict=False)) if ip.version == 6 else str(ip)

    def allow(self, addr):
        k, now = self.key(addr), self.clock()
        with self.lock:
            if len(self.hits) > 10000:
                self.hits = {a: h for a, h in self.hits.items() if now - h[1] < 60}
            if self._banned(k, now):
                return False
            tokens, last = self.hits.get(k, (float(self.per_min), now))
            tokens = min(float(self.per_min), tokens + (now - last) * self.per_min / 60.0)
            self.hits[k] = (tokens - 1 if tokens >= 1 else tokens, now)
            return tokens >= 1

    def _banned(self, k, now):
        f = self.failures.get(k)
        return bool(f and f[2] > now)

    def banned(self, addr):
        with self.lock:
            return self._banned(self.key(addr), self.clock())

    def failed(self, addr):
        k, now = self.key(addr), self.clock()
        with self.lock:
            if len(self.failures) > 10000:
                self.failures = {a: f for a, f in self.failures.items() if f[2] > now or now - f[1] < self.window_s}
            f = self.failures.get(k)
            if not f or now - f[1] > self.window_s:
                f = self.failures[k] = [0, now, 0.0]
            f[0] += 1
            if f[0] >= self.max_failures:
                f[2] = now + self.ban_s


# A suspended person keeps every right over their data (see, take, correct, erase, leave) and may contest.
WHILE_SUSPENDED = {("GET", "me"), ("POST", "me"), ("DELETE", "me"), ("GET", "me/export"), ("POST", "me/profile"), ("POST", "me/recovery"),
                   ("DELETE", "me/telemetry"), ("DELETE", "me/programme"), ("POST", "me/appeal")}


def https(url):
    return url if url and url.startswith("https://") else None


class Api:
    def __init__(self, store, telemetry, public_url="https://volt.hexoria.fr", play_url=None, ios_url=None, applications_open=False):
        self.store, self.telemetry, self.public_url = store, telemetry, public_url.rstrip("/")
        # Closed until Guillaume opens it (APPLICATIONS_OPEN=1): closed, nothing is read and nothing is stored.
        self.applications_open, self.apply_secret = applications_open, os.urandom(32)
        # Official opt-in links, empty until the tests exist: Play Internal Testing, then TestFlight.
        self.play_url, self.ios_url = https(play_url), https(ios_url)
        self.locks = [threading.RLock() for _ in range(64)]

    def alone(self, user):
        """One at a time for this person: a token opened while their data is being erased would outlive the erasure."""
        return self.locks[hash(user) % len(self.locks)]

    # ---- invitation page and first launch (no access yet) --------------------------------------------------------
    def check(self, body):
        inv = self.store.invitation(body.get("code"))
        apk = self.store.apk_for(inv)
        return {
            # The label is what the inviter typed, often a name: whoever holds the link must not read it.
            "label": inv["label"] if inv["kind"] == "group" else None, "channel": inv["channel"], "expires_ms": inv["expires_ms"],
            "uses_left": max(0, inv["max_uses"] - inv["uses"]),
            "play": self.play_url if inv["channel"] == PLAY else None, "ios": self.ios_url,
            "apk": apk and {
                "name": apk["name"], "version_code": apk["version_code"], "size": apk["size"], "sha256": apk["sha256"],
                "url": "%s/updates/v1/apk/%s?t=%s" % (self.public_url, apk["file"], self.store.ticket(apk["version_code"])),
            },
        }

    def enroll(self, body):
        d, key, new = self.store.enroll(body.get("code"), body.get("install_id"), body.get("username"), body.get("email"),
                                        body.get("version_code"), body.get("platform"), body.get("age_15"))
        if d["telemetry_client"] and self.telemetry.close(d):  # asked again: the lost token must not stay valid
            self.store.set_telemetry_client(d["id"], None)
        self.store.audit(d["id"], "enrolled" if new else "enrolled_again", d["tester"])
        self.clean_revoked()
        # Shown once by the app that sent a name; a phone changed with a code keeps the one its owner wrote down.
        recovery = self.store.new_recovery(d["tester"]) if body.get("username") and d["username"] else None
        return {"device": d["id"], "key": key, "recovery_code": recovery, **self.profile(self.store.device(d["id"]))}

    # ---- applications from the site (/devenir-testeur) ------------------------------------------------------------
    def _apply_token(self, t):
        return "%d.%s" % (t, hmac.new(self.apply_secret, b"%d" % t, hashlib.sha256).hexdigest()[:32])

    def apply_state(self):
        """What the page asks before showing its form. The token dates the form: it says when the page was opened."""
        if not self.applications_open:
            return {"open": False}
        return {"open": True, "notice": APPLICATION_NOTICE, "token": self._apply_token(self.store.clock())}

    def apply(self, body):
        if set(body) - APPLY_KEYS:
            raise Refused("bad_request")
        if body.get("website"):  # a field no person sees: whoever fills it is a script, told the same as anyone
            return RECEIVED
        t, _, _ = str(body.get("token") or "").partition(".")
        age = self.store.clock() - int(t) if t.isdigit() and hmac.compare_digest(self._apply_token(int(t)), str(body["token"])) else -1
        if not 0 <= age <= APPLY_MAX_MS:
            raise Refused("stale", 409)  # the page asks for a new token and sends again
        if age < APPLY_MIN_MS:
            self.store.application(body)  # checked like any other, then dropped
            return RECEIVED
        aid = self.store.apply(body)
        if aid:
            self.store.audit("site", "application_received", aid)
        return RECEIVED

    # ---- profiles (docs/volt/IDENTITY.md): the telemetry is opened by me/telemetry only -------------------------------------
    def username(self, body):
        why = self.store.username_problem(body.get("username"))
        return {"available": why is None, "reason": why}

    def register(self, body, username):
        d, key, recovery = self.store.register(username, body.get("install_id"), body.get("email") if username else None,
                                               body.get("version_code"), body.get("platform"), body.get("age_15"))
        self.store.audit(d["id"], "profile_created" if username else "volunteer", d["tester"])
        return {"device": d["id"], "key": key, "recovery_code": recovery, **self.profile(d)}

    def recover(self, body):
        d, key, recovery = self.store.recover(body.get("recovery_code"), body.get("install_id"), body.get("version_code"), body.get("platform"))
        self.store.audit(d["id"], "recovered", d["tester"])
        self.clean_revoked()
        return {"device": d["id"], "key": key, "recovery_code": recovery, **self.profile(d)}

    def open_telemetry(self, d):
        """A fresh token for this phone, asked for once its owner has chosen a level."""
        with self.alone(d["tester"]):
            now = self.store.device(d["id"])
            if not now or now["revoked_ms"]:
                raise Refused("no_access", 401)
            if not self.telemetry.close(now):
                raise Refused("telemetry_unreachable", 503)
            made = self.telemetry.create(d["id"])
            if not made:
                raise Refused("telemetry_unreachable", 503)
            self.store.set_telemetry_client(d["id"], made[0])
            return {"telemetry_token": made[1]}

    def erase_telemetry(self, user):
        """Everything measured on all the phones of a user, past ones included, and their right to send more. The profile stays."""
        with self.alone(user):
            self._erase_records(user)
        self.store.audit(user, "telemetry_erased", user)
        return {"erased": True}

    def _erase_records(self, user):
        for dev in self.store.tester_devices(user):
            if not self.telemetry.close(dev, erase=True):
                raise Refused("telemetry_unreachable", 503)
            self.store.set_telemetry_client(dev["id"], None)

    def leave(self, d):
        """Out of the programme. Without a user name nothing would be left but figures nobody can reach: all goes."""
        if not d["username"]:
            return self.erase(d["tester"], d["id"])
        with self.alone(d["tester"]):
            if d["tester_ms"]:
                for dev in self.store.tester_devices(d["tester"]):
                    if not self.telemetry.end_programme(dev, d["tester_ms"]):
                        raise Refused("telemetry_unreachable", 503)
            self.store.leave(d["tester"])
        self.store.audit(d["id"], "left_programme", d["tester"])
        return self.profile(self.store.device(d["id"]))

    def clean_revoked(self):
        """Telemetry accesses of revoked devices that could not be cut at once (service away)."""
        for d in self.store.all("SELECT id,telemetry_client FROM devices WHERE revoked_ms IS NOT NULL AND telemetry_client IS NOT NULL"):
            if self.telemetry.close(d):
                self.store.set_telemetry_client(d["id"], None)

    def purge(self):
        """The retention, a phone being forgotten only once the telemetry has confirmed it holds nothing of it any more."""
        return self.store.purge(lambda d: self.telemetry.close(d, erase=True))

    def orphans(self):
        """Telemetry clients of phones unknown here, None when the telemetry is away. `erased` proves whose they were:
        a person who asked for the erasure of everything."""
        held = self.telemetry.clients()
        if held is None:
            return None
        known, gone = {d["id"] for d in self.store.all("SELECT id FROM devices")}, self.store.erased_devices()
        return [{**c, "erased": c["label"] in gone} for c in held if c["label"] not in known]

    def settle(self):
        """Finishes the erasures that left something behind: a service stopped halfway, a backup put back, an older version."""
        for phone in {c["label"] for c in self.orphans() or () if c["erased"]}:
            if self.telemetry.close({"id": phone, "telemetry_client": None}, erase=True):
                self.store.audit("upkeep", "erasure_finished", phone)

    def profile(self, d):
        return {"user_id": d["tester"], "username": d["username"], "email": d["email"], "tester": bool(d["tester_ms"]),
                "telemetry": bool(d["telemetry_client"]), "name": d["name"], "channel": d["channel"], "group": d["grp"], "held": self.store.held(d),
                "missions": [] if d["suspended_ms"] else self.store.missions_for(d), "suspension": self.store.suspension(d["tester"])}

    # ---- the app -------------------------------------------------------------------------------------------------
    def device(self, method, parts, d, body):
        st = self.store
        if method == "DELETE" and len(parts) == 2 and parts[0] == "reports":  # a consent is taken back at any time
            if not st.erase_report(d["tester"], parts[1]):
                raise Refused("not_found", 404)
            st.audit(d["id"], "report_erased", parts[1])
            return {"erased": True}
        if d["suspended_ms"] and (method, "/".join(parts)) not in WHILE_SUSPENDED:
            raise Refused("suspended", 403)
        if method == "POST" and parts == ["me", "appeal"]:
            st.appeal(d["tester"], body.get("message"))
            st.audit(d["id"], "appeal", d["tester"])
            return self.profile(st.device(d["id"]))
        if parts == ["me"]:
            if method == "GET":
                return self.profile(d)
            if method == "POST":
                vc = body.get("version_code")
                st.seen(d, vc if isinstance(vc, int) and not isinstance(vc, bool) and 0 < vc < 2 ** 31 else None)
                return self.profile(st.device(d["id"]))
            if method == "DELETE":
                return self.erase(d["tester"], d["id"])
        if method == "POST" and parts == ["me", "profile"]:
            recovery = st.set_profile(d["tester"], {k: body[k] for k in ("username", "email") if k in body})
            if recovery:
                st.audit(d["id"], "profile_created", d["tester"])
            return {**self.profile(st.device(d["id"])), **({"recovery_code": recovery} if recovery else {})}
        if method == "POST" and parts == ["me", "recovery"]:
            if d["username"] is None:
                raise Refused("no_profile", 409)
            st.audit(d["id"], "recovery_code_replaced", d["tester"])
            return {"recovery_code": st.new_recovery(d["tester"])}
        if method == "POST" and parts == ["me", "join"]:
            fresh = st.join(d, body.get("code"))
            st.audit(d["id"], "joined_programme", d["tester"])
            return self.profile(fresh)
        if method == "DELETE" and parts == ["me", "programme"]:
            return self.leave(d)
        if parts == ["me", "telemetry"] and method in ("POST", "DELETE"):
            return self.open_telemetry(d) if method == "POST" else self.erase_telemetry(d["tester"])
        if parts == ["me", "export"] and method == "GET":
            return st.export_tester(d["tester"])
        if parts == ["reports"] and method == "GET":
            return st.my_reports(d)
        if parts == ["reports"] and method == "POST":
            if not d["tester_ms"]:  # waiting on another phone of someone who left: it would outlive the departure
                raise Refused("not_tester", 409)
            shot = body.get("screenshot_b64")
            try:
                shot = base64.b64decode(shot, validate=True) if shot else None
            except (binascii.Error, ValueError, TypeError):
                raise Refused("bad_screenshot") from None
            return {"stored": st.add_report(d, body, shot)}
        if len(parts) == 3 and parts[0] == "missions" and parts[2] == "answer" and method == "POST":
            st.answer_mission(d, parts[1], body)
            return {"ok": True}
        if parts == ["transfer"] and method == "POST":
            _, code = st.create_invitation("Changement de téléphone", d["grp"], d["channel"], 1, tester=d["tester"],
                                           kind="transfer", from_device=d["id"], ttl_ms=15 * 60_000)
            st.audit(d["id"], "transfer_started", d["tester"])
            return {"code": code, "ttl_s": 900}
        raise Refused("not_found", 404)

    def erase(self, tid, actor):
        """Everything about a tester, telemetry included. Refused as a whole if the telemetry cannot confirm."""
        with self.alone(tid):
            self._erase_records(tid)
            self.store.erase_tester(tid)
        self.store.audit(actor, "tester_erased", tid)
        return {"erased": True}

    # ---- back office ---------------------------------------------------------------------------------------------
    def admin(self, method, parts, query, body, login):
        st, act = self.store, lambda what, target=None, detail=None: st.audit(login, what, target, detail)
        if method == "GET":
            if parts == ["overview"]:
                return insights.overview(st, self.telemetry)
            if parts == ["testers"]:
                return {"testers": st.testers(), "invitations": st.invitations()}
            if parts == ["profiles"]:
                return insights.profiles(st, self.telemetry)
            if len(parts) == 2 and parts[0] == "profiles":
                act("sheet_opened", parts[1])
                return insights.profile(st, self.telemetry, parts[1])
            if parts == ["reports"]:
                return st.reports((query.get("status") or [None])[0])
            if parts == ["releases"]:
                return insights.releases(st, self.telemetry)
            if parts == ["issues"]:
                return insights.issues(st, self.telemetry)
            if parts == ["equipment"]:
                return insights.equipment(st, self.telemetry)
            if parts == ["energy"]:
                return insights.energy(self.telemetry)
            if parts == ["missions"]:
                return st.missions()
            if parts == ["applications"]:
                return st.applications((query.get("state") or [None])[0])
            if parts == ["applications", "export"]:
                act("applications_export")
                return {"applications": st.applications()}
            if parts == ["audit"]:
                return st.all("SELECT * FROM audit ORDER BY t DESC LIMIT 300")
            if parts == ["export"]:
                act("export")
                return insights.export(st, self.telemetry)
        if method == "POST":
            if parts == ["invitations"]:
                inv, code = st.create_invitation(
                    body.get("label"), body.get("group", "proches"), body.get("channel", PLAY),
                    body.get("max_uses", 1), body.get("days", 30), body.get("tester"), body.get("kind", "invitation"))
                act("invitation_created", inv["id"], "%s, %s, %d" % (inv["grp"], inv["channel"], inv["max_uses"]))
                return {"invitation": inv["id"], "code": code, "link": "%s/invitation#%s" % (self.public_url, code)}
            if len(parts) == 3 and parts[0] == "invitations" and parts[2] == "revoke":
                done = st.revoke_invitation(parts[1])
                act("invitation_revoked", parts[1])
                return {"revoked": done}
            if len(parts) == 3 and parts[0] == "devices" and parts[2] == "revoke":
                done = st.revoke_device(parts[1])
                act("device_revoked", parts[1])
                self.clean_revoked()
                return {"revoked": done}
            if len(parts) == 2 and parts[0] == "testers":
                st.set_tester(parts[1], body.get("group"), body.get("channel"), body.get("note"))
                act("tester_changed", parts[1], ", ".join(sorted(k for k in body if k in ("group", "channel", "note"))))
                return {"ok": True}
            if len(parts) == 3 and parts[0] == "testers" and parts[2] in ("suspend", "answer", "lift"):
                if parts[2] == "suspend":
                    st.suspend(parts[1], body.get("reason"), body.get("message"))
                elif parts[2] == "answer":
                    st.answer_appeal(parts[1], body.get("message"))
                else:
                    st.lift(parts[1])
                act("tester_" + parts[2], parts[1], body.get("reason") if parts[2] == "suspend" else None)
                return {"ok": True}
            if len(parts) == 3 and parts[0] == "reports":
                st.update_report(parts[1], parts[2], body)
                act("report_changed", parts[2], body.get("status") if isinstance(body.get("status"), str) else None)
                return {"ok": True}
            if len(parts) == 3 and parts[0] == "releases" and parts[2] == "rollout":
                if not parts[1].isdigit():
                    raise Refused("bad_request")
                r = st.set_rollout(int(parts[1]), body.get("state"), body.get("groups"), body.get("percent"))
                act("rollout", parts[1], "%s, %d %%, %s" % (r["state"], r["percent"], ",".join(r["groups"]) or "tous"))
                return r
            if len(parts) == 3 and parts[0] == "applications" and parts[2] in ("accept", "refuse"):
                st.decide(parts[1], "accepted" if parts[2] == "accept" else "refused")
                act("application_" + parts[2], parts[1])
                return {"ok": True}
            if len(parts) == 3 and parts[0] == "applications" and parts[2] == "invite":
                # Nothing is sent: the administrator passes the link on, as for any invitation.
                inv, code = st.invite_applicant(parts[1], body.get("label"), body.get("group", "proches"), body.get("channel", PLAY),
                                                body.get("days", 30))
                act("invitation_created", inv["id"], "%s, %s, application %s" % (inv["grp"], inv["channel"], parts[1]))
                return {"invitation": inv["id"], "code": code, "link": "%s/invitation#%s" % (self.public_url, code)}
            if parts == ["missions"]:
                mid = st.create_mission(body)
                act("mission_created", mid)
                return {"id": mid}
            if len(parts) == 3 and parts[0] == "missions" and parts[2] == "close":
                act("mission_closed", parts[1])
                return {"closed": st.close_mission(parts[1])}
        if method == "DELETE" and len(parts) == 2 and parts[0] == "testers":
            return self.erase(parts[1], login)
        if method == "DELETE" and len(parts) == 2 and parts[0] == "applications":
            st.delete_application(parts[1])
            act("application_deleted", parts[1])
            return {"deleted": True}
        raise Refused("not_found", 404)


def make_handler(api, limiter, trust_proxy=False, cookie_secure=True):
    newcomers = Limiter(NEW_PER_MIN)  # anyone may create a profile: a family behind one address, not a script
    applicants = Limiter(APPLY_PER_MIN)

    class Handler(BaseHTTPRequestHandler):
        server_version, sys_version = "VoltNav", ""
        protocol_version = "HTTP/1.1"
        timeout = 30
        disable_nagle_algorithm = True  # headers and body are two writes: 40 ms lost on each access check otherwise

        def log_message(self, fmt, *args):
            """Nothing per request: a line would tie an address or a ticket to a tester. Errors are printed apart."""

        def addr(self):
            fwd = (self.headers.get("X-Forwarded-For") or "").split(",")[-1].strip() if trust_proxy else ""
            return fwd or self.client_address[0]

        def reply(self, status, payload=None, ctype="application/json; charset=utf-8", headers=()):
            data = payload if isinstance(payload, bytes) else json.dumps(payload or {}, ensure_ascii=False).encode()
            gz = len(data) > 1024 and "gzip" in (self.headers.get("Accept-Encoding") or "") and not ctype.startswith("image/")
            if gz:
                data = gzip.compress(data, 5)
            if not self.body_read:
                self.close_connection = True  # unread bytes would be taken for the next request
            self.send_response(status)
            for k, v in (("Content-Type", ctype), ("Content-Length", str(len(data))), ("Cache-Control", "no-store"),
                         ("X-Content-Type-Options", "nosniff"), ("Referrer-Policy", "no-referrer"),
                         ("X-Robots-Tag", "noindex, nofollow"),
                         ("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
                          "connect-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"), *headers):
                self.send_header(k, v)
            if self.close_connection:
                self.send_header("Connection", "close")
            if gz:
                self.send_header("Content-Encoding", "gzip")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)

        def body(self, limit=MAX_BODY):
            length = self.headers.get("Content-Length") or "0"
            if self.headers.get("Transfer-Encoding") or not length.isdigit():
                raise Refused("bad_request")
            n = int(length)
            if n > limit:
                raise Refused("too_large", 413)
            raw = self.rfile.read(n)
            self.body_read = len(raw) == n
            if (self.headers.get("Content-Encoding") or "").lower() == "gzip":
                try:
                    raw = gzip.GzipFile(fileobj=io.BytesIO(raw)).read(MAX_INFLATED + 1)
                except (OSError, EOFError):
                    raise Refused("bad_request") from None
                if len(raw) > MAX_INFLATED:
                    raise Refused("too_large", 413)
            try:
                value = json.loads(raw) if raw else {}
            except (ValueError, RecursionError):
                raise Refused("bad_request") from None
            if not isinstance(value, dict):
                raise Refused("bad_request")
            return value

        def credentials(self):
            """HTTP Basic, the format the app already sends to /updates, /maps and /packs: device id and key."""
            kind, _, value = (self.headers.get("Authorization") or "").partition(" ")
            if kind.lower() != "basic":
                return None, None
            try:
                login, _, key = base64.b64decode(value.strip(), validate=True).decode("utf-8").partition(":")
            except (binascii.Error, ValueError):
                return None, None
            return login, key

        def cookie(self):
            try:
                c = SimpleCookie(self.headers.get("Cookie") or "").get(COOKIE)
            except CookieError:
                return None
            return c.value if c else None

        def run(self, method):
            self.body_read = (self.headers.get("Content-Length") or "0") == "0" and not self.headers.get("Transfer-Encoding")
            url = urlparse(self.path)
            try:
                if url.path == "/healthz":
                    return self.reply(200, {"ok": True})
                if url.path == "/internal/auth":
                    return self.auth()
                addr = self.addr()
                if not limiter.allow(addr):
                    raise Refused("too_many", 429)
                if url.path.startswith("/admin"):
                    return self.admin(method, url, addr)
                if url.path.startswith("/api/v1/"):
                    return self.api(method, url.path[len("/api/v1/"):].strip("/").split("/"), addr)
                raise Refused("not_found", 404)
            except Refused as e:
                self.reply(e.status, {"error": e.reason})
            except (BrokenPipeError, ConnectionResetError, TimeoutError):
                self.close_connection = True
            except Exception:  # noqa: BLE001
                traceback.print_exc()
                self.reply(500, {"error": "internal"})

        def auth(self):
            """Caddy asks for each private file. 200 lets it through; any other answer is sent to the caller as is."""
            addr, asked = self.addr(), urlparse(self.headers.get("X-Forwarded-Uri") or "")
            ticket = (parse_qs(asked.query).get("t") or [None])[0]
            if ticket:
                if api.store.ticket_allows(ticket, asked.path):
                    return self.reply(200)
                return self.reply(403, {"error": "ticket_expired"})
            login, key = self.credentials()
            d = api.store.authenticate(login, key)
            if not d:
                # A revoked phone keeps asking: it must not lock out the others behind the same address, so a wrong
                # access is only slowed down here. Keys are 256 bits: there is nothing to guess.
                if not limiter.allow(addr):
                    return self.reply(429, {"error": "too_many"})
                return self.reply(401, {"error": "no_access"}, headers=[("WWW-Authenticate", 'Basic realm="VoltNav"')])
            if not api.store.device_may_download(d, asked.path):
                return self.reply(403, {"error": "version_held"})
            api.store.seen(d)
            return self.reply(200)

        def api(self, method, parts, addr):
            public = {"invitation": api.check, "enroll": api.enroll, "username": api.username, "recover": api.recover,
                      "profile": lambda b: api.register(b, b.get("username") or ""),
                      "volunteer": lambda b: api.register(b, None)}
            if parts == ["apply"] and method in ("GET", "POST"):
                if method == "GET":
                    return self.reply(200, api.apply_state())
                if not api.applications_open:
                    raise Refused("closed", 403)
                if (self.headers.get("Content-Type") or "").split(";")[0].strip() != "application/json" or self.headers.get("Content-Encoding"):
                    raise Refused("bad_request")
                if not applicants.allow(addr):
                    raise Refused("too_many", 429)
                return self.reply(200, api.apply(self.body(MAX_APPLY_BODY)))
            if method == "POST" and len(parts) == 1 and parts[0] in public:
                body = self.body()
                if parts[0] in ("profile", "volunteer") and not newcomers.allow(addr):
                    raise Refused("too_many", 429)
                try:
                    return self.reply(200, public[parts[0]](body))
                except Refused as e:
                    if e.reason == "unknown_code":
                        limiter.failed(addr)
                    raise
            d = api.store.authenticate(*self.credentials())
            if not d:
                # The answer to an erasure was lost on the way: asked again, the phone must hear that it is done.
                if method == "DELETE" and parts[0] == "me" and api.store.was_erased(self.credentials()[0]):
                    return self.reply(200, {"erased": True})
                raise Refused("no_access", 401)
            body = self.body() if method == "POST" else {}
            try:
                return self.reply(200, api.device(method, parts, d, body))
            except Refused as e:
                if e.reason == "unknown_code":
                    limiter.failed(addr)
                raise

        def admin(self, method, url, addr):
            if url.path == "/admin":
                return self.reply(308, headers=[("Location", "admin/")])
            if method == "GET" and url.path in STATIC:
                name, ctype = STATIC[url.path]
                with open(os.path.join(ADMIN, name), "rb") as f:
                    return self.reply(200, f.read(), ctype)
            if not url.path.startswith("/admin/api/"):
                raise Refused("not_found", 404)
            parts = url.path[len("/admin/api/"):].strip("/").split("/")
            if method != "GET" and (self.headers.get("Content-Type") or "").split(";")[0] != "application/json":
                raise Refused("bad_request")  # a form of another site cannot send this type
            if method == "POST" and parts == ["login"]:
                body = self.body()
                got = api.store.login(body.get("login"), body.get("password"), body.get("otp"))
                if not got:
                    limiter.failed(addr)
                    raise Refused("wrong_login", 401)
                api.store.audit(body["login"], "login")
                return self.reply(200, {"csrf": got[1]}, headers=[("Set-Cookie", self.set_cookie(got[0], 12 * 3600))])
            s = api.store.admin_session(self.cookie())
            if not s:
                raise Refused("no_session", 401)
            if method == "GET" and parts == ["session"]:
                return self.reply(200, {"login": s["login"], "csrf": s["csrf"]})
            if method != "GET" and self.headers.get("X-CSRF") != s["csrf"]:
                raise Refused("bad_csrf", 403)
            if parts == ["logout"]:
                api.store.logout(self.cookie())
                return self.reply(200, headers=[("Set-Cookie", self.set_cookie("", 0))])
            if method == "GET" and len(parts) == 4 and parts[0] == "reports" and parts[3] == "screenshot.jpg":
                shot = api.store.screenshot(parts[1], parts[2])
                if not shot:
                    raise Refused("not_found", 404)
                return self.reply(200, shot, "image/jpeg")
            return self.reply(200, api.admin(method, parts, parse_qs(url.query), self.body() if method == "POST" else {}, s["login"]))

        def set_cookie(self, value, age):
            return "%s=%s; Path=/; HttpOnly; SameSite=Strict; Max-Age=%d%s" % (COOKIE, value, age, "; Secure" if cookie_secure else "")

        def do_GET(self):  # noqa: N802
            self.run("GET")

        def do_HEAD(self):  # noqa: N802
            self.run("GET")

        def do_POST(self):  # noqa: N802
            self.run("POST")

        def do_DELETE(self):  # noqa: N802
            self.run("DELETE")

    return Handler


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 128


def secret_file(name):
    path = os.environ.get(name)
    if not path:
        return None
    with open(path, encoding="utf-8") as f:
        return f.read().strip()


def telemetry_link():
    return TelemetryLink(os.environ.get("TELEMETRY_URL"), secret_file("TELEMETRY_PROVISION_FILE"), secret_file("TELEMETRY_READER_FILE"))


def upkeep(api, every_s=3600):
    while True:
        try:
            api.clean_revoked()
            api.purge()
            api.settle()
        except Exception:  # noqa: BLE001
            traceback.print_exc()
        time.sleep(every_s)


def main():
    env = os.environ.get
    store = Store(env("DB_PATH", "/data/testers.db"))
    link = telemetry_link()
    api = Api(store, link, env("PUBLIC_URL", "https://volt.hexoria.fr"), env("PLAY_TEST_URL"), env("IOS_TEST_URL"),
              env("APPLICATIONS_OPEN") == "1")
    threading.Thread(target=upkeep, args=(api,), daemon=True).start()
    host, port = env("LISTEN_HOST", "127.0.0.1"), int(env("PORT", "8091"))
    limiter = Limiter(int(env("RATE_PER_MIN", "120")))
    httpd = Server((host, port), make_handler(api, limiter, env("TRUST_PROXY") == "1", env("COOKIE_SECURE", "1") == "1"))
    sys.stderr.write("tester server on %s:%d, telemetry link %s, applications %s\n" %
                     (host, port, "on" if link.base else "off", "open" if api.applications_open else "closed"))
    httpd.serve_forever()


if __name__ == "__main__":
    main()
