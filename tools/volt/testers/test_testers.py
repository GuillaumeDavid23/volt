"""python3 -m unittest discover -s tools/volt/testers. Real servers on local ports: tester programme and telemetry."""

import base64
import contextlib
import http.client
import importlib
import io
import itertools
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import uuid
from http.server import ThreadingHTTPServer
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import codes  # noqa: E402
import insights  # noqa: E402
import manage  # noqa: E402
import server  # noqa: E402
from store import DAY_MS, Refused, Store, bucket  # noqa: E402
from telemetry_link import TelemetryLink  # noqa: E402


def load_telemetry():
    """The telemetry service has its own store.py and server.py: loaded under other names, then ours put back."""
    ours = {n: sys.modules.pop(n) for n in ("store", "server", "manage") if n in sys.modules}
    sys.path.insert(0, os.path.join(HERE, "..", "telemetry"))
    try:
        mods = importlib.import_module("server"), importlib.import_module("store")
        importlib.import_module("crash_report")
    finally:
        sys.path.pop(0)
        for n in ("store", "server", "manage"):
            sys.modules.pop(n, None)
        sys.modules.update(ours)
    return mods


TEL_SERVER, TEL_STORE = load_telemetry()
PASSWORD = "correct horse battery"
T0 = 1_798_000_000_000


class Clock:
    def __init__(self):
        self.ms = T0

    def __call__(self):
        return self.ms


_people = itertools.count(1)


def someone():
    """A user name nobody has yet."""
    return "Camille%d" % next(_people)


class Base(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.clock = Clock()
        self.store = Store(os.path.join(self.dir.name, "t.db"), self.clock)

    def tearDown(self):
        self.dir.cleanup()

    def join(self, code=None, **kw):
        if code is None:
            _, code = self.store.create_invitation("Camille", **kw)
        return self.store.enroll(code, str(uuid.uuid4()), someone(), age_15=True)

    def refused(self, reason, f, *a, **k):
        with self.assertRaises(Refused) as e:
            f(*a, **k)
        self.assertEqual(reason, e.exception.reason)


class Invitations(Base):
    def test_typed_code_is_forgiving(self):
        code = "0123456789AB"
        for typed in ("0123-4567-89ab", " o123 4567 89AB ", "OI23-4567-89AB", "0l23456789ab"):
            self.assertEqual(code, codes.normalize_code(typed))
        for bad in ("", "0123-4567-89A", "0123-4567-89AU", None, 12, "x" * 100):
            self.assertIsNone(codes.normalize_code(bad))

    def test_official_links_follow_the_invitation(self):
        api = server.Api(self.store, TelemetryLink(None, None, None), play_url="https://play.google.com/apps/internaltest/1", ios_url="http://x")
        ask = lambda **k: api.check({"code": self.store.create_invitation("A", **k)[1]})  # noqa: E731
        self.assertEqual("https://play.google.com/apps/internaltest/1", ask(channel="play")["play"])
        self.assertIsNone(ask()["play"])
        self.assertIsNone(ask()["ios"])  # only https links are given out

    def test_a_tester_needs_a_user_name_nobody_has(self):
        _, first = self.store.create_invitation("Camille")
        _, code = self.store.create_invitation("Zoe")
        self.store.enroll(first, str(uuid.uuid4()), "Zoé", age_15=True)
        install = str(uuid.uuid4())
        for name, why in ((None, "username_required"), ("", "username_required"), ("zo", "bad_username"), ("Volt_Nav", "reserved"), ("z.o.e", "taken")):
            self.refused(why, self.store.enroll, code, install, name, age_15=True)
        self.assertEqual([0, 1], sorted(i["uses"] for i in self.store.invitations()))  # a refusal uses nothing up
        self.assertEqual(1, self.store.one("SELECT count(*) AS n FROM testers")["n"])
        d = self.store.enroll(code, install, "Zoe80", age_15=True)[0]
        self.assertEqual(("Zoe80", "Zoe80"), (d["username"], d["name"]))
        # The answer was lost and the name corrected meanwhile: same person, the last name typed.
        again, _, new = self.store.enroll(code, install, "Zoe62", age_15=True)
        self.assertEqual((d["tester"], "Zoe62", False), (again["tester"], again["username"], new))
        self.refused("taken", self.store.enroll, code, install, "Zoé", age_15=True)

    def test_code_is_never_stored(self):
        _, code = self.store.create_invitation("Camille")
        self.store.db().execute("PRAGMA wal_checkpoint(TRUNCATE)")
        with open(self.store.path, "rb") as f:
            self.assertNotIn(code.encode(), f.read())

    def test_expired_revoked_unknown_used_up(self):
        inv, code = self.store.create_invitation("Camille", max_uses=1, days=1)
        self.refused("unknown_code", self.store.invitation, "0000-0000-0000")
        self.join(code)
        self.refused("used_up", self.join, code)
        self.clock.ms += DAY_MS
        self.refused("expired", self.join, code)
        inv, code = self.store.create_invitation("Paul")
        self.assertTrue(self.store.revoke_invitation(inv["id"]))
        self.refused("revoked", self.join, code)

    def test_lost_answer_uses_nothing_and_cancels_the_first_key(self):
        _, code = self.store.create_invitation("Camille", max_uses=1)
        install = str(uuid.uuid4())
        d1, k1, new1 = self.store.enroll(code, install, "Cam", age_15=True)
        d2, k2, new2 = self.store.enroll(code, install, "Cam", age_15=True)
        self.assertEqual((d1["id"], True, False), (d2["id"], new1, new2))
        self.assertIsNone(self.store.authenticate(d1["id"], k1))
        self.assertTrue(self.store.authenticate(d2["id"], k2))
        self.assertEqual(1, self.store.invitations()[0]["uses"])

    def test_a_personal_link_opens_one_phone_and_a_group_link_makes_other_people(self):
        for asked in (1, 2, 9):
            _, code = self.store.create_invitation("Camille", max_uses=asked)
            first = self.join(code)[0]
            self.refused("used_up", self.store.enroll, code, str(uuid.uuid4()), "Someone else", "else@example.org", age_15=True)
            self.assertEqual((first["username"], None), tuple(self.store.device(first["id"])[k] for k in ("username", "email")))
        _, code = self.store.create_invitation("Club e-208", max_uses=3, kind="group")
        self.assertNotEqual(self.join(code)[0]["tester"], self.join(code)[0]["tester"])

    def test_links_made_when_they_opened_two_phones(self):
        inv, code = self.store.create_invitation("Camille")
        with self.store.tx() as db:
            db.execute("UPDATE invitations SET max_uses=2 WHERE id=?", (inv["id"],))
        self.store = Store(self.store.path, self.clock)
        self.join(code)
        self.refused("used_up", self.join, code)

    def test_three_phones_at_most(self):
        first = self.join()[0]
        another = lambda: self.store.create_invitation("Camille", tester=first["tester"])[1]  # noqa: E731
        self.assertEqual({first["tester"]}, {self.join(another())[0]["tester"] for _ in range(2)})
        code = another()
        self.refused("too_many_devices", self.join, code)
        self.store.revoke_device(first["id"])
        self.join(code)

    def test_transfer_moves_the_access(self):
        d, key, _ = self.join()
        _, code = self.store.create_invitation("x", kind="transfer", tester=d["tester"], from_device=d["id"], max_uses=1, ttl_ms=900_000)
        n, nkey, _ = self.join(code)
        self.assertEqual(d["tester"], n["tester"])
        self.assertIsNone(self.store.authenticate(d["id"], key))
        self.assertTrue(self.store.authenticate(n["id"], nkey))
        self.refused("used_up", self.join, code)

    def test_concurrent_enrolments_never_exceed_the_limit(self):
        _, code = self.store.create_invitation("Club", max_uses=3, kind="group")
        got = []

        def one():
            try:
                got.append(self.join(code))
            except Refused as e:
                got.append(e.reason)
        ts = [threading.Thread(target=one) for _ in range(12)]
        [t.start() for t in ts]
        [t.join() for t in ts]
        self.assertEqual(9, got.count("used_up"))

    def test_fifteen_at_least_and_no_date_of_birth(self):
        _, code = self.store.create_invitation("Camille")
        for said in (False, None, "true", 1, 15):
            self.refused("age_required", self.store.enroll, code, str(uuid.uuid4()), "Camille", age_15=said)
            self.refused("age_required", self.store.register, "zoe", str(uuid.uuid4()), age_15=said)
            self.refused("age_required", self.store.register, None, str(uuid.uuid4()), age_15=said)
        self.assertEqual([], self.store.testers())

    def test_a_suspension_can_be_contested_and_lifted(self):
        d, key, _ = self.join()
        self.refused("bad_request", self.store.suspend, d["tester"], "mood", "x")
        self.refused("bad_request", self.store.suspend, d["tester"], "terms", " ")
        self.refused("appeal_waiting", self.store.appeal, d["tester"], "not suspended")
        self.store.suspend(d["tester"], "api_abuse", "10 000 appels en une heure.")
        self.assertEqual(("api_abuse", "10 000 appels en une heure.", None),
                         tuple(self.store.suspension(d["tester"])[k] for k in ("reason", "message", "appeal")))
        self.store.appeal(d["tester"], "C'était un essai.")
        self.refused("appeal_waiting", self.store.appeal, d["tester"], "Encore")
        self.store.answer_appeal(d["tester"], "Nous vérifions.")
        self.store.appeal(d["tester"], "Voici la preuve.")
        self.assertIsNone(self.store.suspension(d["tester"])["answer"])
        self.store.lift(d["tester"])
        self.assertIsNone(self.store.suspension(d["tester"]))
        self.assertTrue(self.store.authenticate(d["id"], key))


class Releases(Base):
    def release(self, vc=200, **k):
        return self.store.put_release({"version_code": vc, "name": "5.1", "channel": "alpha", "state": "active",
                                       "file": "VoltNav-%d-abc-arm64.apk" % vc, "size": 1, "sha256": "0" * 64, **k})

    def test_pause_groups_channel(self):
        d, _, _ = self.join(grp="famille")
        path = "/updates/v1/apk/VoltNav-200-abc-arm64.apk"
        self.assertTrue(self.store.device_may_download(d, path))  # unknown here: the signed manifest decides
        self.release(state="paused")
        self.assertFalse(self.store.device_may_download(d, path))
        self.assertEqual([200], self.store.held(d))
        self.store.set_rollout(200, "active", ["amis"])
        self.assertFalse(self.store.offered(d, 200))
        self.store.set_rollout(200, groups_=["amis", "famille"])
        self.assertTrue(self.store.offered(d, 200))
        self.release(201, channel="dev")
        self.assertFalse(self.store.offered(d, 201))
        self.assertTrue(self.store.device_may_download(d, "/maps/261220/France.mwm"))

    def test_play_and_private_versions_never_mix(self):
        self.store.put_release({"version_code": 300, "name": "Play", "channel": "play", "state": "active"})
        self.store.put_release({"version_code": 200, "name": "Alpha", "channel": "alpha", "state": "active", "file": "VoltNav-200-x-arm64.apk"})
        _, code = self.store.create_invitation("Camille", channel="play")
        self.assertIsNone(self.store.apk_for(self.store.invitation(code)))
        play, alpha = self.join(code)[0], self.join()[0]
        self.assertEqual([200], self.store.held(play))
        self.assertEqual([300], self.store.held(alpha))
        self.assertFalse(self.store.device_may_download(play, "/updates/v1/apk/VoltNav-200-x-arm64.apk"))
        self.assertEqual((300, 200), (self.store.newest(play["id"]), self.store.newest(alpha["id"])))
        self.store.set_rollout(300, "withdrawn")  # the app then asks to update from Play
        self.assertEqual([300, 200], self.store.held(play))

    def test_percentage_only_adds_devices(self):
        ids = ["d-%d" % i for i in range(2000)]
        at = lambda p: {i for i in ids if bucket(i, 200) < p}  # noqa: E731
        self.assertTrue(at(10) < at(50) < at(100))
        self.assertAlmostEqual(200, len(at(10)), delta=60)
        self.assertEqual(2000, len(at(100)))

    def test_withdrawn_is_final(self):
        self.release()
        self.store.set_rollout(200, "withdrawn")
        self.refused("withdrawn_is_final", self.store.set_rollout, 200, "active")

    def test_ticket_opens_one_apk_for_an_hour(self):
        t = self.store.ticket(200)
        self.assertTrue(self.store.ticket_allows(t, "/updates/v1/apk/VoltNav-200-abc-arm64.apk"))
        self.assertFalse(self.store.ticket_allows(t, "/updates/v1/apk/VoltNav-201-abc-arm64.apk"))
        self.assertFalse(self.store.ticket_allows(t, "/maps/261220/France.mwm"))
        self.assertFalse(self.store.ticket_allows("guess", "/updates/v1/apk/VoltNav-200-abc-arm64.apk"))
        self.clock.ms += 3_600_000
        self.assertFalse(self.store.ticket_allows(t, "/updates/v1/apk/VoltNav-200-abc-arm64.apk"))

    def test_manifest_versions_arrive_paused(self):
        m = {"channel": "alpha", "releases": [{"version_code": 300, "version_name": "5.1", "size": 5, "sha256": "a" * 64,
             "url": "https://volt.hexoria.fr/updates/v1/apk/VoltNav-300-x-arm64.apk", "notes": {"fr": {"title": "T", "highlights": ["a"]}}}]}
        self.assertEqual([300], manage.register(self.store, m))
        self.assertEqual("paused", self.store.release(300)["state"])
        self.store.set_rollout(300, "active")
        self.assertEqual([], manage.register(self.store, m))  # published again: the opening is kept
        self.assertEqual("active", self.store.release(300)["state"])

    def test_comparison_needs_a_sample(self):
        old = {"crash_free": 1.0, "sessions_tech": 50, "route_p95_ms": 2000, "routes": 40}
        self.assertEqual("worse", insights.compare({"crash_free": 0.9, "sessions_tech": 30}, old)[0]["verdict"])
        self.assertEqual("too_few", insights.compare({"crash_free": 0.5, "sessions_tech": 4}, old)[0]["verdict"])
        self.assertEqual("same", insights.compare({"route_p95_ms": 2300, "routes": 40}, old)[0]["verdict"])
        self.assertEqual("better", insights.compare({"route_p95_ms": 1000, "routes": 40}, old)[0]["verdict"])


class Reports(Base):
    def report(self, **k):
        return {"id": str(uuid.uuid4()), "t": self.clock(), "category": "route", "consent": 1, "comment": "Sortie ratée", **k}

    def test_stored_once_limited_and_followed(self):
        d, _, _ = self.join()
        r = self.report(context={"trip": "x", "version": 1})
        self.assertTrue(self.store.add_report(d, r))
        self.assertFalse(self.store.add_report(d, r))
        self.refused("fixed_in_required", self.store.update_report, d["id"], r["id"], {"status": "fixed"})
        self.store.update_report(d["id"], r["id"], {"status": "fixed", "fixed_in": 210, "topic": "Sortie A29", "answer": "Merci"})
        mine = self.store.my_reports(d)[0]
        self.assertEqual(("fixed", 210, "Merci"), (mine["status"], mine["fixed_in"], mine["answer"]))
        for bad in ({"category": "x"}, {"id": "x"}, {"context": []}, {"t": "now"}):
            self.refused("bad_request", self.store.add_report, d, self.report(**bad))
        for none in (None, 0, True, "yes"):
            self.refused("consent_required", self.store.add_report, d, self.report(consent=none))
        self.refused("bad_screenshot", self.store.add_report, d, self.report(), b"<svg onload=alert(1)>")
        self.refused("too_large", self.store.add_report, d, self.report(context={"x": "y" * 20000}))
        for _ in range(39):
            self.store.add_report(d, self.report())
        self.refused("too_many", self.store.add_report, d, self.report())

    def test_problem_seen_again_after_its_fix(self):
        d, _, _ = self.join()
        away = TelemetryLink(None, None, None)
        for vc in (200, 215):
            r = self.report(version_code=vc)
            self.store.add_report(d, r)
            self.store.update_report(d["id"], r["id"], {"topic": "Sortie A29", "status": "fixed" if vc == 200 else "new",
                                                        "fixed_in": 210 if vc == 200 else None})
        topic = insights.issues(self.store, away)["topics"][0]
        self.assertEqual((2, 1, True), (topic["count"], topic["open"], topic["back"]))

    def test_retention(self):
        d, _, _ = self.join()
        r = self.report()
        self.store.add_report(d, r, b"\xff\xd8\xff rest")
        self.store.update_report(d["id"], r["id"], {"status": "closed"})
        self.clock.ms += 91 * DAY_MS
        self.store.purge()
        self.assertIsNone(self.store.screenshot(d["id"], r["id"]))
        self.assertEqual(1, len(self.store.reports()))
        self.clock.ms += 300 * DAY_MS
        self.store.purge()
        self.assertEqual([], self.store.reports())


    def test_the_durations_announced(self):
        """The figures of the privacy pages, a day before and a day after. Copies: DeployBackup."""
        d, key, _ = self.join()
        open_one, closed = self.report(), self.report()
        for r in (open_one, closed):
            self.store.add_report(d, r, b"\xff\xd8\xff rest")
        self.store.update_report(d["id"], closed["id"], {"status": "closed"})
        self.store.create_invitation("Never used", days=30)

        def after(days):
            self.clock.ms = start + days * DAY_MS
            self.store.purge()

        start = self.clock.ms
        self.store.audit("guillaume", "sheet_opened", d["tester"])
        self.store.revoke_device(self.join()[0]["id"])

        def journals():
            return any(r["action"] == "sheet_opened" for r in self.store.all("SELECT * FROM audit")), any(e["act"] == "revoke_device" for e in self.store.erasures.read())

        after(59)
        self.assertEqual((True, True), journals())
        after(61)
        self.assertEqual((True, False), journals())
        after(89)
        self.assertIsNotNone(self.store.screenshot(d["id"], closed["id"]))
        after(91)
        self.assertIsNone(self.store.screenshot(d["id"], closed["id"]))
        self.assertIsNotNone(self.store.screenshot(d["id"], open_one["id"]))
        after(119)
        self.assertIn("Never used", [i["label"] for i in self.store.invitations()])
        after(121)
        self.assertNotIn("Never used", [i["label"] for i in self.store.invitations()])
        after(364)
        self.assertEqual(2, len(self.store.reports()))
        self.assertTrue(journals()[0])
        after(366)
        self.assertFalse(journals()[0])
        self.assertEqual([], self.store.reports())
        self.assertIsNone(self.store.authenticate(d["id"], key))  # unused for a year
        after(395)
        self.assertEqual(1, len(self.store.testers()))
        after(397)
        self.assertEqual([], self.store.testers())


class HttpBase(Base):
    """Through real sockets, telemetry service included."""

    def setUp(self):
        super().setUp()
        self.tel = TEL_STORE.Store(os.path.join(self.dir.name, "tel.db"))
        self.tel_http = self.serve(ThreadingHTTPServer, TEL_SERVER.make_handler(TEL_SERVER.Api(self.tel, admin_http=False), None, True))
        _, prov = self.tel.add_client("testers", "provisioner")
        _, reader = self.tel.add_client("back office", "reader")
        self.prov = prov
        self.link = TelemetryLink("http://127.0.0.1:%d" % self.tel_http.server_port, prov, reader)
        self.link.CACHE_S = 0
        self.limiter = server.Limiter(1000)
        self.http = self.serve(server.Server, server.make_handler(server.Api(self.store, self.link), self.limiter, True, True))

    def serve(self, kind, handler):
        s = kind(("127.0.0.1", 0), handler)
        s.daemon_threads = True
        threading.Thread(target=s.serve_forever, args=(0.02,), daemon=True).start()
        self.addCleanup(s.server_close)
        self.addCleanup(s.shutdown)
        return s

    def call(self, method, path, body=None, headers=None, port=None, addr="192.0.2.1"):
        c = http.client.HTTPConnection("127.0.0.1", port or self.http.server_port, timeout=10)
        h = {"X-Forwarded-For": addr, "Content-Type": "application/json", **(headers or {})}
        c.request(method, path, None if body is None else json.dumps(body), h)
        r = c.getresponse()
        raw = r.read()
        c.close()
        self.headers = r.headers
        try:
            return r.status, json.loads(raw)
        except ValueError:
            return r.status, raw

    @staticmethod
    def basic(e):
        return {"Authorization": "Basic " + base64.b64encode(("%s:%s" % (e["device"], e["key"])).encode()).decode()}

    def enroll(self, **kw):
        _, code = self.store.create_invitation("Camille", **kw)
        s, e = self.call("POST", "/api/v1/enroll", {"code": code, "install_id": str(uuid.uuid4()), "username": someone(), "version_code": 200, "age_15": True})
        self.assertEqual(200, s)
        return e

    def tel_call(self, method, path, token, body=None, **h):
        return self.call(method, path, body, {"Authorization": "Bearer " + token, **h}, self.tel_http.server_port)

    def login(self):
        secret = self.store.set_admin("guillaume", PASSWORD)
        otp = codes.totp(secret, self.clock() // 30000)
        s, r = self.call("POST", "/admin/api/login", {"login": "guillaume", "password": PASSWORD, "otp": otp})
        self.assertEqual(200, s)
        cookie = self.headers["Set-Cookie"]
        for flag in ("HttpOnly", "Secure", "SameSite=Strict"):
            self.assertIn(flag, cookie)
        return {"Cookie": cookie.split(";")[0], "X-CSRF": r["csrf"]}, otp


class Http(HttpBase):
    def opened(self, e):
        """The telemetry token, asked for as the app does once a level is chosen."""
        return self.call("POST", "/api/v1/me/telemetry", {}, self.basic(e))[1]["telemetry_token"]

    def test_invitation_to_private_files_and_revocation(self):
        self.store.put_release({"version_code": 200, "name": "5.1", "channel": "alpha", "state": "active",
                                "file": "VoltNav-200-a-arm64.apk", "size": 9, "sha256": "0" * 64})
        _, code = self.store.create_invitation("Camille")
        s, page = self.call("POST", "/api/v1/invitation", {"code": codes.show_code(code).lower()})
        self.assertEqual((200, None), (s, page["label"]))  # the name typed by the inviter stays here
        uri = page["apk"]["url"].replace("https://volt.hexoria.fr", "")
        self.assertEqual(200, self.call("GET", "/internal/auth", headers={"X-Forwarded-Uri": uri})[0])
        self.assertEqual(403, self.call("GET", "/internal/auth", headers={"X-Forwarded-Uri": uri + "x"})[0])
        e = self.enroll()
        maps = {"X-Forwarded-Uri": "/maps/261220/France_Hauts-de-France.mwm", "Range": "bytes=0-9"}
        self.assertEqual(200, self.call("GET", "/internal/auth", headers={**maps, **self.basic(e)})[0])
        self.assertEqual(401, self.call("GET", "/internal/auth", headers=maps)[0])
        self.assertIn("Basic", self.headers["WWW-Authenticate"])
        self.assertFalse(e["telemetry"])  # joining opens nothing
        token = self.opened(e)
        admin, _ = self.login()
        self.assertEqual(200, self.call("POST", "/admin/api/devices/%s/revoke" % e["device"], {}, admin)[0])
        self.assertEqual(401, self.call("GET", "/internal/auth", headers={**maps, **self.basic(e)})[0])
        self.assertEqual(401, self.tel_call("GET", "/v1/me", token)[0])

    def test_imported_access_keeps_working(self):
        self.store.import_access("guillaume", "p" * 24, "Guillaume")
        old = self.basic({"device": "guillaume", "key": "p" * 24})
        self.assertEqual(200, self.call("GET", "/internal/auth", headers={"X-Forwarded-Uri": "/updates/v1/alpha.json", **old})[0])

    def test_telemetry_away_does_not_block_enrolment(self):
        real, self.link.base = self.link.base, "http://127.0.0.1:9"
        e = self.enroll()
        self.assertEqual(503, self.call("POST", "/api/v1/me/telemetry", {}, self.basic(e))[0])
        self.link.base = real
        self.assertEqual(200, self.tel_call("GET", "/v1/me", self.opened(e))[0])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me/telemetry", headers=self.basic(e))[0])
        me = self.call("POST", "/api/v1/me", {"version_code": 201}, self.basic(e))[1]
        self.assertEqual((True, False), (me["tester"], me["telemetry"]))  # a sync does not open it again

    def event(self, etype, seq, **f):
        return {"id": "s1:%d" % seq, "sid": "s1", "seq": seq, "t": TEL_STORE.now_ms(), "type": etype, "f": f}

    def test_nothing_is_stored_without_a_level_and_withdrawal_applies(self):
        e = self.enroll()
        tok = self.opened(e)
        send = lambda *evs: self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": list(evs)})[1]  # noqa: E731
        choose = lambda lv, **k: self.tel_call("POST", "/v1/me/consents", tok, {"levels": lv, "t": T0, "text_version": 2, **k})  # noqa: E731
        crash = self.event("crash", 1, exception="X", stack="s")
        self.assertEqual(1, send(crash)["rejected"])
        choose(["tech"])
        self.assertEqual(1, send(crash)["accepted"])
        self.assertEqual(1, send(self.event("route_built", 2, outcome="ready"))["rejected"])
        self.assertEqual(1, send(self.event("something_new", 3))["rejected"])
        choose(["tech", "energy", "trace"])
        send(self.event("session_start", 4, version_code=200, location="PRECISE", vehicle="v", device_model="S26", android_sdk=36),
             self.event("gps", 5, lat=49.89412, lon=2.30211, bearing_deg=10, speed_mps=20))
        self.assertEqual(49.89412, self.tel.events("s1", ["gps"])[0]["f"]["lat"])
        self.assertEqual("S26", self.tel.session("s1")["phone_model"])
        s, r = choose(["energy"], erase=True)
        self.assertEqual({"speed_mps": 20}, self.tel.events("s1", ["gps"])[0]["f"])
        self.assertEqual([], self.tel.events("s1", ["crash"]))
        self.assertIsNone(self.tel.session("s1")["phone_model"])
        send(self.event("gps", 6, lat=1.23456, lon=2.3, speed_mps=5, t=1))
        self.assertNotIn("lat", self.tel.events("s1", ["gps"])[1]["f"])
        self.assertEqual(3, len(self.tel_call("GET", "/v1/me/consents", tok)[1]["history"]))
        s, out = self.tel_call("GET", "/v1/me/export", tok)
        self.assertIn(b'"kind": "consents"', out)
        self.assertEqual(400, choose(["everything"])[0])

    def test_provisioner_reads_nothing_and_stays_inside(self):
        c = lambda *a, **k: self.link._call(*a, **k)  # noqa: E731
        phone, _ = self.tel.add_client("S26 of Guillaume", "device")
        for method, path in (("GET", "/v1/sessions"), ("GET", "/v1/stats"), ("DELETE", "/v1/clients/" + phone)):
            with self.assertRaises(OSError):
                c(method, path, self.prov)
        self.assertEqual(401, self.tel_call("POST", "/v1/clients", self.prov, {"label": "d-1"})[0])  # through the proxy
        self.assertTrue(self.tel.authenticate(self.link.create("d-1")[1]))

    def test_older_devices_are_not_filtered(self):
        cid, tok = self.tel.add_client("S26", "device")
        self.assertEqual(1, self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": [self.event("something_new", 1)]})[1]["accepted"])

    def test_erasure_reaches_both_databases(self):
        e = self.enroll()
        tok = self.opened(e)
        self.tel_call("POST", "/v1/me/consents", tok, {"levels": ["tech"], "t": T0, "text_version": 2})
        self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": [self.event("error", 1)]})
        real, self.link.base = self.link.base, "http://127.0.0.1:9"
        self.assertEqual(503, self.call("DELETE", "/api/v1/me", headers=self.basic(e))[0])
        self.assertEqual(200, self.call("GET", "/api/v1/me", headers=self.basic(e))[0])  # nothing half erased
        self.link.base = real
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=self.basic(e))[0])
        self.assertEqual([], self.tel.events("s1"))
        self.assertEqual([], [c for c in self.tel.clients() if c["role"] == "device"])
        self.assertEqual([], self.store.testers())
        self.assertNotIn("Camille", json.dumps(self.store.all("SELECT * FROM audit")))

    # What an erasure has to reach (review of 24/12): every telemetry client a person ever had, not the last one only.
    TABLES = ("events", "sessions", "trips", "corpus", "crash_reports", "consents")

    def sharing(self, e, seq=1):
        """This phone shares, and something of it is in every table of the telemetry. Returns the token."""
        tok, sid = self.opened(e), "s-%s-%d" % (e["device"], seq)
        self.tel_call("POST", "/v1/me/consents", tok, {"levels": ["tech", "nav", "energy", "trace", "corpus"], "t": T0, "text_version": 2})
        events = [{**self.event(kind, n, trip="t-" + sid), "id": "%s:%d" % (sid, n), "sid": sid}
                  for n, kind in enumerate(("session_start", "error", "trip_start"))]
        self.assertEqual(3, self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": events})[1]["accepted"])
        with self.tel.writing() as db:
            cid = self.store.device(e["device"])["telemetry_client"]
            db.execute("INSERT INTO corpus VALUES(?,?,?,?,'{}')", (uuid.uuid4().hex, cid, sid, TEL_STORE.now_ms()))
            db.execute("INSERT INTO crash_reports(device,id,sid,received_ms,report) VALUES(?,?,?,?,'{}')", (cid, sid, sid, TEL_STORE.now_ms()))
        return tok

    def held(self):
        """Rows per table, clients included, as a service started again on the same file sees them."""
        tel = TEL_STORE.Store(self.tel.path)
        n = {t: tel.db().execute("SELECT count(*) FROM " + t).fetchone()[0] for t in self.TABLES}
        return {**n, "clients": sum(c["role"] == "device" for c in tel.clients())}

    NOTHING = {**dict.fromkeys(TABLES, 0), "clients": 0}

    def transferred(self, e):
        code = self.call("POST", "/api/v1/transfer", {}, self.basic(e))[1]["code"]
        return self.call("POST", "/api/v1/enroll", {"code": code, "install_id": str(uuid.uuid4())})[1]

    def test_erasing_everything_directly(self):
        e = self.enroll()
        self.sharing(e)
        self.assertTrue(all(self.held().values()))  # the test would prove nothing with an empty table
        self.assertEqual((200, {"erased": True}), self.call("DELETE", "/api/v1/me", headers=self.basic(e)))
        self.assertEqual(self.NOTHING, self.held())
        self.assertEqual([], Store(self.store.path, self.clock).testers())

    def test_erasing_everything_after_a_transfer(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        self.assertTrue(self.held()["events"])
        self.assertEqual((200, {"erased": True}), self.call("DELETE", "/api/v1/me", headers=self.basic(new)))
        self.assertEqual(self.NOTHING, self.held())
        self.assertEqual([], Store(self.store.path, self.clock).testers())

    def test_erasing_everything_after_the_token_was_renewed(self):
        e = self.enroll()
        for seq in (1, 2, 3):
            self.sharing(e, seq)
        self.assertEqual(3, self.held()["clients"])
        self.assertEqual((200, {"erased": True}), self.call("DELETE", "/api/v1/me", headers=self.basic(e)))
        self.assertEqual(self.NOTHING, self.held())

    def test_erasing_the_telemetry_alone_after_a_transfer(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        self.sharing(new)
        self.assertEqual((200, {"erased": True}), self.call("DELETE", "/api/v1/me/telemetry", headers=self.basic(new)))
        self.assertEqual(self.NOTHING, self.held())
        self.assertEqual(200, self.call("GET", "/api/v1/me", headers=self.basic(new))[0])  # the profile stays

    def test_another_person_keeps_everything(self):
        e, other = self.enroll(), self.enroll()
        self.sharing(e)
        tok = self.sharing(other)
        self.call("DELETE", "/api/v1/me", headers=self.basic(e))
        self.assertEqual({"clients": 1, "events": 3}, {k: self.held()[k] for k in ("clients", "events")})
        self.assertEqual(200, self.tel_call("GET", "/v1/me", tok)[0])

    def test_no_confirmation_while_the_telemetry_is_away_even_after_a_transfer(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        real = self.link.base
        for path in ("me", "me/telemetry", "me/programme"):
            self.link.base = "http://127.0.0.1:9"
            self.assertEqual(503, self.call("DELETE", "/api/v1/" + path, headers=self.basic(new))[0])
            self.link.base = real
            self.assertTrue(self.held()["events"])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=self.basic(new))[0])
        self.assertEqual(self.NOTHING, self.held())

    def test_leaving_ends_the_tests_sharing_of_the_former_phone_too(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        self.assertEqual(200, self.call("POST", "/api/v1/me/profile", {"username": "camille80"}, self.basic(new))[0])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me/programme", headers=self.basic(new))[0])
        self.assertEqual(0, self.held()["corpus"])

    def test_what_an_older_version_left_is_erased_or_listed(self):
        e = self.enroll()
        self.sharing(e)
        self.store.erase_tester(e["user_id"])  # as before 24/12: confirmed while the telemetry still had records
        self.link.create("d-unknown")
        api = server.Api(self.store, self.link)
        self.assertEqual({e["device"]: True, "d-unknown": False}, {c["label"]: c["erased"] for c in api.orphans()})
        api.settle()
        self.assertEqual({**self.NOTHING, "clients": 1}, self.held())  # nobody is known behind the other one: listed, not guessed
        with mock.patch.dict(os.environ, {"DB_PATH": self.store.path}), mock.patch.object(server, "telemetry_link", lambda: self.link), \
                contextlib.redirect_stdout(io.StringIO()) as out:
            manage.main(["manage.py", "orphans"])
            self.assertIn("d-unknown", out.getvalue())
            with self.assertRaises(SystemExit):
                manage.main(["manage.py", "orphans", "erase", self.enroll()["device"]])  # a known phone is not an orphan
            manage.main(["manage.py", "orphans", "erase", "d-unknown"])
        self.assertEqual(self.NOTHING, self.held())

    def test_a_restored_telemetry_brings_nothing_back(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        copy = os.path.join(self.dir.name, "copy.db")
        with contextlib.closing(sqlite3.connect(copy)) as dst:
            self.tel.db().backup(dst)
        self.call("DELETE", "/api/v1/me", headers=self.basic(new))
        os.replace(self.tel.path + ".erasures", copy + ".erasures")  # never restored: the one of the day
        self.tel = TEL_STORE.Store(copy)
        self.assertEqual(self.NOTHING, self.held())

    def test_a_phone_is_forgotten_only_once_the_telemetry_has_nothing_of_it(self):
        e = self.enroll()
        self.sharing(e)
        new = self.transferred(e)
        api = server.Api(self.store, self.link)
        phones = lambda: {d["id"] for d in self.store.tester_devices(new["user_id"])}  # noqa: E731
        self.clock.ms += 31 * DAY_MS
        real, self.link.base = self.link.base, "http://127.0.0.1:9"
        api.purge()
        self.assertEqual({e["device"], new["device"]}, phones())
        self.link.base = real
        api.purge()
        self.assertEqual({new["device"]}, phones())
        self.assertEqual(self.NOTHING, self.held())

    def test_nothing_arrives_after_the_erasure(self):
        e = self.enroll()
        tok = self.sharing(e)
        client = self.tel.authenticate(tok)["id"]
        self.call("DELETE", "/api/v1/me", headers=self.basic(e))
        late = {"schema": 1, "events": [self.event("error", 9)]}  # let in just before, written just after
        self.assertEqual(1, self.tel.ingest(client, late, authenticated=True)["rejected"])
        self.tel.add_crash_reports(client, {"schema": 1, "reports": [{"id": "r"}]}, authenticated=True)
        self.assertEqual(self.NOTHING, self.held())
        d = {"id": e["device"], "tester": e["user_id"]}
        self.refused("no_access", server.Api(self.store, self.link).open_telemetry, d)  # nor a new token

    def test_an_erasure_whose_answer_was_lost_is_confirmed(self):
        e, other = self.enroll(), self.enroll()
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=self.basic(e))[0])
        for path in ("me", "me/telemetry", "me/programme"):
            self.assertEqual((200, {"erased": True}), self.call("DELETE", "/api/v1/" + path, headers=self.basic(e))[:2])
        self.assertEqual(401, self.call("GET", "/api/v1/me", headers=self.basic(e))[0])  # and nothing else is
        self.store.revoke_device(other["device"])
        self.assertEqual(401, self.call("DELETE", "/api/v1/me", headers=self.basic(other))[0])  # withdrawn is not erased

    def test_a_request_by_email_erases_everything_from_the_shell(self):
        _, code = self.store.create_invitation("Camille")
        e = self.call("POST", "/api/v1/enroll", {"code": code, "install_id": str(uuid.uuid4()), "username": someone(),
                                                 "email": "Camille@example.org", "age_15": True})[1]
        tok = self.opened(e)
        found = self.store.find("camille@EXAMPLE.org")
        self.assertEqual([(e["user_id"], 1)], [(t["id"], t["phones"]) for t in found])
        self.assertEqual([], self.store.find("someone@example.org"))
        with mock.patch.dict(os.environ, {"DB_PATH": self.store.path}), mock.patch.object(server, "telemetry_link", lambda: self.link), \
                contextlib.redirect_stdout(io.StringIO()):
            manage.main(["manage.py", "erase", e["user_id"]])
            with self.assertRaises(SystemExit):
                manage.main(["manage.py", "erase", e["user_id"]])
        self.assertEqual([], self.store.find("camille@example.org"))
        self.assertFalse(self.tel.authenticate(tok))

    def test_asking_the_shell_for_help_creates_no_invitation(self):
        with mock.patch.dict(os.environ, {"DB_PATH": self.store.path}):
            with self.assertRaises(SystemExit):
                manage.main(["manage.py", "invite", "--help"])
        self.assertEqual([], self.store.invitations())

    def test_admin_login_is_strict(self):
        admin, otp = self.login()
        again = {"login": "guillaume", "password": PASSWORD, "otp": otp}
        self.assertEqual(401, self.call("POST", "/admin/api/login", again)[0])  # a code works once
        self.assertEqual(401, self.call("GET", "/admin/api/overview")[0])
        self.assertEqual(200, self.call("GET", "/admin/api/overview", headers=admin)[0])
        self.assertEqual(403, self.call("POST", "/admin/api/invitations", {"label": "x"}, {"Cookie": admin["Cookie"]})[0])
        self.assertEqual(400, self.call("POST", "/admin/api/invitations", {"label": "x"}, {**admin, "Content-Type": "text/plain"})[0])
        self.assertEqual(200, self.call("POST", "/admin/api/invitations", {"label": "x"}, admin)[0])
        e = self.enroll()
        self.assertEqual(401, self.call("GET", "/admin/api/overview", headers=self.basic(e))[0])  # a tester is no admin
        self.clock.ms += 3 * 3_600_000
        self.assertEqual(401, self.call("GET", "/admin/api/overview", headers=admin)[0])

    def test_guessing_is_stopped_for_that_address_only(self):
        for _ in range(10):
            self.call("POST", "/api/v1/invitation", {"code": "0000-0000-0000"}, addr="2001:db8:1:2::%x" % _)
        self.assertEqual(429, self.call("POST", "/api/v1/invitation", {"code": "x"}, addr="2001:db8:1:2::ffff")[0])
        self.assertEqual(404, self.call("POST", "/api/v1/invitation", {"code": "x"}, addr="192.0.2.9")[0])

    def test_every_admin_page_answers(self):
        admin, _ = self.login()
        e = self.enroll()
        self.call("POST", "/api/v1/reports", {"id": str(uuid.uuid4()), "t": T0, "category": "voice", "consent": 1, "comment": "Secret words",
                                              "screenshot_b64": base64.b64encode(b"\xff\xd8\xff.").decode()}, self.basic(e))
        for page in ("overview", "testers", "reports", "releases", "issues", "equipment", "energy", "missions", "audit", "export"):
            s, r = self.call("GET", "/admin/api/" + page, headers=admin)
            self.assertEqual(200, s, page)
        self.assertEqual(200, self.call("GET", "/admin/api/export", headers=admin)[0])
        text = json.dumps(self.call("GET", "/admin/api/export", headers=admin)[1])
        for private in ("Camille", "Secret words", e["device"]):
            self.assertNotIn(private, text)
        r = self.store.reports()[0]
        self.assertEqual(200, self.call("GET", "/admin/api/reports/%s/%s/screenshot.jpg" % (r["device"], r["id"]), headers=admin)[0])
        self.assertEqual("image/jpeg", self.headers["Content-Type"])

    def test_missions(self):
        admin, _ = self.login()
        s, m = self.call("POST", "/admin/api/missions", {"kind": "search", "title": "Chercher", "body": "Un lieu", "groups": ["proches"]}, admin)
        e, other = self.enroll(), self.enroll(grp="club")
        self.assertEqual([], other["missions"])
        self.assertEqual(m["id"], e["missions"][0]["id"])
        self.assertEqual(200, self.call("POST", "/api/v1/missions/%s/answer" % m["id"], {"result": "done"}, self.basic(e))[0])
        self.assertEqual([], self.call("GET", "/api/v1/me", headers=self.basic(e))[1]["missions"])

    def test_release_health_reaches_the_back_office(self):
        e = self.enroll()
        tok = self.opened(e)
        self.tel_call("POST", "/v1/me/consents", tok, {"levels": ["tech", "nav"], "t": T0, "text_version": 2})
        self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": [
            self.event("session_start", 1, version_code=200, app_version="5.1", device_model="S26", android_sdk=36),
            self.event("route_built", 2, outcome="ready", route_ms=900), self.event("search_quality", 3, first_ms=120, results=0),
            self.event("search_quality", 4, first_ms=120, results=6, chosen_rank=1, reworded=True)]})
        admin, _ = self.login()
        latest = self.call("GET", "/admin/api/overview", headers=admin)[1]["latest"]
        self.assertEqual((1.0, 900, 120, 1), (latest["crash_free"], latest["route_p50_ms"], latest["search_p50_ms"], latest["search_empty"]))
        self.assertEqual((1, 1, 1), (latest["search_first_rank"], latest["search_left"], latest["search_reworded"]))
        self.call("POST", "/api/v1/reports", {"id": str(uuid.uuid4()), "t": T0, "category": "display", "consent": 1, "context": {"phone": "S26"}}, self.basic(e))
        phones = self.call("GET", "/admin/api/equipment", headers=admin)[1]["phones"]
        self.assertEqual([("S26", 1, 1)], [(p["name"], p["sessions"], p["reports"]) for p in phones])

    def test_a_sheet_needs_an_agreement_and_shows_no_place(self):
        e, old = self.enroll(), self.enroll()
        for one, version in ((e, 2), (old, 1)):
            tok, sid = self.opened(one), one["device"]
            ev = lambda n, etype, **f: {**self.event(etype, n, **f), "id": "%s:%d" % (sid, n), "sid": sid}  # noqa: E731, B023
            self.tel_call("POST", "/v1/me/consents", tok, {"levels": ["energy", "trace"], "t": T0, "text_version": version})
            r = self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": [
                ev(1, "session_start", version_code=200, location="PRECISE", vehicle="v", vehicle_profile="kona", device_model="S26"),
                ev(2, "trip_start", trip=sid + "t", vehicle="v", vehicle_profile="kona", soc_start_pct=80, soc_source="MEASURED", powertrain="ELECTRIC", usable_kwh=46),
                ev(3, "gps", lat=49.89412, lon=2.30211, speed_mps=20),
                ev(4, "trip_end", trip=sid + "t", soc_end_pct=60, soc_source="MEASURED", distance_m=61000, duration_ms=3600000, reason="arrived")]})
            self.assertEqual(4, r[1]["accepted"])
        admin, _ = self.login()
        got = self.call("GET", "/admin/api/profiles", headers=admin)[1]
        self.assertEqual(([e["user_id"]], 1), ([p["id"] for p in got["rows"]], got["others"]))
        phone = got["rows"][0]["phones"][0]
        self.assertEqual((["kona"], ["ELECTRIC"], 1, 61), (phone["vehicles"], phone["powertrains"], phone["trips"], phone["km"]))
        self.assertNotIn("crash_free", phone)  # the technical level was not chosen
        self.assertNotIn("phone_model", phone)
        s, sheet = self.call("GET", "/admin/api/profiles/" + e["user_id"], headers=admin)
        self.assertEqual(200, s)
        trip = sheet["phones"][0]["trip_list"][0]
        self.assertEqual((61000, "measured", 0), (trip["distance_m"], trip["evidence"], trip["day"] % 86_400_000))
        for word in ("49.8", "2.30", '"lat"', "track"):
            self.assertNotIn(word, json.dumps(sheet))
        self.assertIn("sheet_opened", [a["action"] for a in self.call("GET", "/admin/api/audit", headers=admin)[1]])
        self.assertEqual(409, self.call("GET", "/admin/api/profiles/" + old["user_id"], headers=admin)[0])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me/telemetry", headers=self.basic(e))[0])
        self.assertEqual(409, self.call("GET", "/admin/api/profiles/" + e["user_id"], headers=admin)[0])

    def test_a_sheet_gives_the_litres_of_a_car_with_an_engine(self):
        e = self.enroll()
        tok, sid = self.opened(e), e["device"]
        ev = lambda n, etype, **f: {**self.event(etype, n, **f), "id": "%s:%d" % (sid, n), "sid": sid}  # noqa: E731
        self.tel_call("POST", "/v1/me/consents", tok, {"levels": ["energy"], "t": T0, "text_version": 2})
        self.tel_call("POST", "/v1/ingest", tok, {"schema": 1, "events": [
            ev(1, "session_start", version_code=200),
            ev(2, "trip_start", trip="d", powertrain="DIESEL", fuel="DIESEL", fuel_start_l=40, fuel_pred_l=5.5, fuel_source="MANUAL"),
            ev(3, "trip_end", trip="d", distance_m=100000, reason="arrived", fuel_end_l=34, fuel_used_l=6, fuel_source="MEASURED")]})
        trip = self.call("GET", "/admin/api/profiles/" + e["user_id"], headers=self.login()[0])[1]["phones"][0]["trip_list"][0]
        self.assertEqual(("engine", "DIESEL", 5.5, 6.0, "MANUAL", "MEASURED", None),
                         tuple(trip[k] for k in ("evidence", "fuel", "fuel_pred_l", "fuel_used_l", "fuel_start_source", "fuel_end_source", "wh_per_km")))

    def test_a_suspended_person_keeps_the_maps_and_every_right(self):
        e = self.enroll()
        me = self.basic(e)
        self.opened(e)
        admin, _ = self.login()
        self.assertEqual(200, self.call("POST", "/admin/api/testers/%s/suspend" % e["user_id"], {"reason": "attack", "message": "Balayage du serveur."}, admin)[0])
        s, m = self.call("POST", "/api/v1/me", {"version_code": 200}, me)
        self.assertEqual((200, "attack", "Balayage du serveur.", []), (s, m["suspension"]["reason"], m["suspension"]["message"], m["missions"]))
        for method, path in (("GET", "reports"), ("POST", "reports"), ("POST", "transfer"), ("POST", "me/telemetry"), ("POST", "me/join")):
            self.assertEqual((403, {"error": "suspended"}), self.call(method, "/api/v1/" + path, {} if method == "POST" else None, me), path)
        self.assertEqual("Balayage du serveur.", self.call("GET", "/api/v1/me/export", headers=me)[1]["suspension"]["message"])
        self.assertEqual(200, self.call("GET", "/internal/auth", headers={**me, "X-Forwarded-Uri": "/maps/261223/World.mwm"})[0])
        self.assertEqual(403, self.call("GET", "/internal/auth", headers={**me, "X-Forwarded-Uri": "/updates/v1/apk/VoltNav-200-abc-arm64.apk"})[0])
        self.assertEqual("Erreur.", self.call("POST", "/api/v1/me/appeal", {"message": "Erreur."}, me)[1]["suspension"]["appeal"])
        self.assertEqual(200, self.call("POST", "/admin/api/testers/%s/answer" % e["user_id"], {"message": "Maintenue."}, admin)[0])
        self.assertEqual("Maintenue.", self.call("GET", "/api/v1/me", headers=me)[1]["suspension"]["answer"])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me/telemetry", headers=me)[0])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=me)[0])
        self.assertNotIn("Balayage", json.dumps(self.call("GET", "/admin/api/audit", headers=admin)[1]))

    def test_odd_requests(self):
        for raw in (b"POST /api/v1/enroll HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n",
                    b"POST /api/v1/enroll HTTP/1.1\r\nHost: x\r\nContent-Length: -5\r\n\r\n"):
            import socket
            with socket.create_connection(("127.0.0.1", self.http.server_port), timeout=5) as c:
                c.sendall(raw)
                self.assertIn(b" 400 ", c.recv(200))
        for body in ([], "x", 5):
            self.assertEqual(400, self.call("POST", "/api/v1/enroll", body)[0])
        self.assertEqual(404, self.call("GET", "/admin/../store.py")[0])


class Profiles(HttpBase):
    """docs/volt/IDENTITY.md"""

    def make(self, username="Zoé", **kw):
        return self.call("POST", "/api/v1/profile", {"username": username, "install_id": str(uuid.uuid4()), "version_code": 200, "platform": "android", "age_15": True, **kw})

    def test_a_username_is_one_whatever_its_spelling(self):
        self.assertEqual({"available": True, "reason": None}, self.call("POST", "/api/v1/username", {"username": "Zoé"})[1])
        self.assertEqual(200, self.make()[0])
        for name, why in (("zoe", "taken"), ("Z.o.E", "taken"), ("VoltNav", "reserved"), ("v.o.l.t", "reserved"), ("ab", "bad_username"),
                          ("...", "bad_username"), ("a" * 21, "bad_username"), ("z\u043e\u0435x", "bad_username"), ("a b c", "bad_username"),
                          (None, "bad_username"), (["zoe"], "bad_username")):
            self.assertEqual({"available": False, "reason": why}, self.call("POST", "/api/v1/username", {"username": name})[1], name)
        self.assertEqual((409, {"error": "taken"}), self.make("zoé"))
        self.assertEqual(200, self.make("Straße")[0])
        self.assertEqual(409, self.make("strasse")[0])
        self.assertEqual((400, {"error": "bad_username"}), self.make(""))

    def test_a_profile_opens_neither_the_telemetry_nor_the_private_files(self):
        s, e = self.make(email="zoe@example.org")
        self.assertEqual((200, "Zoé", False, False), (s, e["username"], e["telemetry"], e["tester"]))
        self.assertEqual(4, uuid.UUID(e["user_id"]).version)
        self.assertIsNone(self.store.device(e["device"])["telemetry_client"])
        self.assertEqual(403, self.call("GET", "/internal/auth", headers={**self.basic(e), "X-Forwarded-Uri": "/updates/v1/x"})[0])
        self.assertFalse(self.call("POST", "/api/v1/me", {"version_code": 201}, self.basic(e))[1]["telemetry"])
        self.assertEqual([], self.store.testers())

    def test_each_kind_of_access_opens_what_the_table_says(self):
        """docs/volt/TESTERS.md §7, table of the rights. The maps are public: they do not come through this door."""
        files = {"packs": "/packs/FR/addresses.sqlite.gz", "prices": "/packs/fuel/fuel-prices-FR.json", "traffic": "/traffic/traffic-FR.json",
                 "apk": "/updates/v1/apk/VoltNav-200-abc-arm64.apk"}
        def opens(e):
            return {k: self.call("GET", "/internal/auth", headers={**(self.basic(e) if e else {}), "X-Forwarded-Uri": u})[0] for k, u in files.items()}
        def all_(code, **but):
            return {**dict.fromkeys(files, code), **but}
        self.assertEqual(all_(401), opens(None))
        self.assertEqual(all_(403), opens(self.make()[1]))
        play, alpha = (self.call("POST", "/api/v1/enroll", {"code": self.store.create_invitation("x", channel=c)[1], "username": someone(), "version_code": 200,
                       "install_id": str(uuid.uuid4()), "platform": "android", "age_15": True})[1] for c in ("play", "alpha"))
        self.assertEqual(all_(200, apk=403), opens(play))
        self.assertEqual(all_(200), opens(alpha))
        self.store.suspend(alpha["user_id"], "terms", "x")
        self.assertEqual(all_(200, apk=403), opens(alpha))
        self.store.revoke_device(play["device"])
        self.assertEqual(all_(401), opens(play))

    def test_the_name_alone_opens_nothing(self):
        _, e = self.make()
        for login in ("Zoé", "zoe", e["user_id"], e["device"]):
            self.assertEqual(401, self.call("GET", "/api/v1/me", headers=self.basic({"device": login, "key": "Zoé"}))[0])
        for code in ("Zoé", "", None, "0" * 20):
            self.assertEqual(404, self.call("POST", "/api/v1/recover", {"recovery_code": code, "install_id": str(uuid.uuid4())})[0])

    def test_recovery_code_works_once_and_changes(self):
        _, e = self.make()
        s, back = self.call("POST", "/api/v1/recover", {"recovery_code": codes.show_code(e["recovery_code"]).lower(), "install_id": str(uuid.uuid4())})
        self.assertEqual((200, e["user_id"], "Zoé"), (s, back["user_id"], back["username"]))
        self.assertEqual(404, self.call("POST", "/api/v1/recover", {"recovery_code": e["recovery_code"], "install_id": str(uuid.uuid4())})[0])
        _, new = self.call("POST", "/api/v1/me/recovery", {}, self.basic(back))
        self.assertEqual(404, self.call("POST", "/api/v1/recover", {"recovery_code": back["recovery_code"], "install_id": str(uuid.uuid4())})[0])
        for _ in range(3):  # a lost phone never locks its owner out: the oldest access leaves
            s, new = self.call("POST", "/api/v1/recover", {"recovery_code": new["recovery_code"], "install_id": str(uuid.uuid4())})
            self.assertEqual(200, s)
        self.assertEqual(3, sum(1 for d in self.store.tester_devices(e["user_id"]) if not d["revoked_ms"]))
        with open(self.store.path, "rb") as f:
            self.assertNotIn(new["recovery_code"].encode(), f.read())

    def test_name_and_email_change(self):
        _, e = self.make(email="zoe@example.org")
        self.make("Paul")
        me = self.basic(e)
        self.assertEqual(409, self.call("POST", "/api/v1/me/profile", {"username": "paul"}, me)[0])
        s, p = self.call("POST", "/api/v1/me/profile", {"username": "Zoe_80", "email": ""}, me)
        self.assertEqual((200, "Zoe_80", None, e["user_id"]), (s, p["username"], p["email"], p["user_id"]))
        self.assertEqual(400, self.call("POST", "/api/v1/me/profile", {"email": "nope"}, me)[0])
        self.assertEqual(200, self.make("zoe")[0])  # the old name is free

    def test_an_invited_tester_takes_a_name(self):
        """One who came in before a name was required."""
        _, code = self.store.create_invitation("Camille")
        e = self.call("POST", "/api/v1/enroll", {"code": code, "install_id": str(uuid.uuid4()), "username": someone(), "age_15": True})[1]
        self.assertEqual(200, self.call("POST", "/api/v1/recover", {"recovery_code": e["recovery_code"], "install_id": str(uuid.uuid4())})[0])
        with self.store.tx() as db:
            db.execute("UPDATE testers SET username=NULL, username_key=NULL, recovery_hash=NULL WHERE id=?", (e["user_id"],))
        me = self.basic(e)
        self.make("Paul")
        self.assertEqual((409, {"error": "no_profile"}), self.call("POST", "/api/v1/me/profile", {"email": "a@example.org"}, me))
        self.assertEqual((409, {"error": "taken"}), self.call("POST", "/api/v1/me/profile", {"username": "paul"}, me))
        s, p = self.call("POST", "/api/v1/me/profile", {"username": "Camille"}, me)
        self.assertEqual((200, "Camille", True, e["user_id"]), (s, p["username"], p["tester"], p["user_id"]))
        self.assertNotIn("recovery_code", self.call("POST", "/api/v1/me/profile", {"username": "Camille2"}, me)[1])  # the first name only
        s, back = self.call("POST", "/api/v1/recover", {"recovery_code": p["recovery_code"], "install_id": str(uuid.uuid4())})
        self.assertEqual((200, e["user_id"]), (s, back["user_id"]))
        # An access set up by hand never declared an age.
        self.store.import_access("guest", "x" * 32, "Invité")
        got = self.call("POST", "/api/v1/me/profile", {"username": "Invite"}, self.basic({"device": "guest", "key": "x" * 32}))
        self.assertEqual((400, {"error": "age_required"}), got)

    def test_a_volunteer_takes_a_name_before_joining(self):
        v = self.call("POST", "/api/v1/volunteer", {"install_id": str(uuid.uuid4()), "age_15": True, "platform": "android"})[1]
        body = {"code": self.store.create_invitation("Lou")[1]}
        self.assertEqual((409, {"error": "username_required"}), self.call("POST", "/api/v1/me/join", body, self.basic(v)))
        self.assertEqual(200, self.call("POST", "/api/v1/me/profile", {"username": "Lou62"}, self.basic(v))[0])
        self.assertTrue(self.call("POST", "/api/v1/me/join", body, self.basic(v))[1]["tester"])

    def test_a_lost_answer_does_not_lose_the_name(self):
        install = str(uuid.uuid4())
        _, lost = self.make(install_id=install)
        s, again = self.make(install_id=install)
        self.assertEqual((200, lost["user_id"]), (s, again["user_id"]))
        self.assertEqual(401, self.call("GET", "/api/v1/me", headers=self.basic(lost))[0])
        self.assertEqual(200, self.call("GET", "/api/v1/me", headers=self.basic(again))[0])
        self.assertEqual(409, self.make()[0])  # another phone

    def test_account_telemetry_and_programme_end_apart(self):
        _, e = self.make()
        me = self.basic(e)
        s, t = self.call("POST", "/api/v1/me/telemetry", {}, me)
        self.assertEqual(200, s)
        first = self.store.device(e["device"])["telemetry_client"]
        _, code = self.store.create_invitation("Zoé")
        s, p = self.call("POST", "/api/v1/me/join", {"code": code}, me)
        self.assertEqual((200, True, e["user_id"]), (s, p["tester"], p["user_id"]))
        s, p = self.call("DELETE", "/api/v1/me/programme", headers=me)
        self.assertEqual((200, False, True, "Zoé"), (s, p["tester"], p["telemetry"], p["username"]))
        self.assertEqual(200, self.call("DELETE", "/api/v1/me/telemetry", headers=me)[0])
        self.assertNotIn(first, [c["id"] for c in self.tel.clients()])
        s, p = self.call("GET", "/api/v1/me", headers=me)
        self.assertEqual((200, False, "Zoé"), (s, p["telemetry"], p["username"]))
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=me)[0])
        self.assertEqual(401, self.call("GET", "/api/v1/me", headers=me)[0])
        self.assertIsNone(self.store.username_problem("Zoé"))

    def test_leaving_the_programme_takes_the_reports_not_the_profile(self):
        _, e = self.make()
        me = self.basic(e)
        inv, code = self.store.create_invitation("Zoé Martin")
        self.call("POST", "/api/v1/me/join", {"code": code}, me)

        def send(words):
            self.assertEqual(200, self.call("POST", "/api/v1/reports", {"id": str(uuid.uuid4()), "t": T0, "category": "voice", "consent": 1, "comment": words}, me)[0])

        send("before leaving")
        copy = os.path.join(self.dir.name, "copy.db")
        self.store.backup(copy)
        s, p = self.call("DELETE", "/api/v1/me/programme", headers=me)
        self.assertEqual((200, False, "Zoé"), (s, p["tester"], p["username"]))
        self.assertEqual([], self.call("GET", "/api/v1/me/export", headers=me)[1]["reports"])
        s, r = self.call("POST", "/api/v1/reports", {"id": str(uuid.uuid4()), "t": T0, "category": "voice"}, me)  # another phone
        self.assertEqual((409, "not_tester"), (s, r["error"]))
        self.assertNotIn(inv["id"], [i["id"] for i in self.store.invitations()])
        for f in os.listdir(self.dir.name):
            if not f.startswith("copy.db"):
                with open(os.path.join(self.dir.name, f), "rb") as h:
                    self.assertNotIn(b"before leaving", h.read(), f)
        # Back later: a restart applies the departure again, and must not touch what came after it.
        self.clock.ms += DAY_MS
        self.call("POST", "/api/v1/me/join", {"code": self.store.create_invitation("Zoé")[1]}, me)
        send("after coming back")
        self.assertEqual(["after coming back"], [r["comment"] for r in Store(self.store.path, self.clock).reports()])
        shutil.copy(self.store.path + ".erasures", copy + ".erasures")
        self.assertEqual([], Store(copy, self.clock).reports())

    def test_leaving_stops_what_was_shared_for_the_tests_on_every_phone(self):
        # The telemetry has the real clock here: so has the tester service.
        self.store.clock = TEL_STORE.now_ms
        _, e = self.make()
        me = self.basic(e)
        _, back = self.call("POST", "/api/v1/recover", {"recovery_code": e["recovery_code"], "install_id": str(uuid.uuid4())})
        phones = [me, self.basic(back)]
        toks = [self.call("POST", "/api/v1/me/telemetry", {}, p)[1]["telemetry_token"] for p in phones]
        ids = [self.store.device(x["device"])["telemetry_client"] for x in (e, back)]

        def choose(i, levels, t=None):
            time.sleep(0.003)
            t = t or TEL_STORE.now_ms()
            self.assertEqual(200, self.tel_call("POST", "/v1/me/consents", toks[i], {"levels": levels, "t": t, "text_version": 2})[0])
            time.sleep(0.003)

        def join():
            self.assertEqual(200, self.call("POST", "/api/v1/me/join", {"code": self.store.create_invitation("Zoé")[1]}, me)[0])

        def leave():
            time.sleep(0.003)
            s, p = self.call("DELETE", "/api/v1/me/programme", headers=me)
            self.assertEqual((200, False, "Zoé"), (s, p["tester"], p["username"]))
            return [self.tel.levels(i) for i in ids]

        # Shared as a plain profile before joining: goes on. Added for the tests: stops, the kept trips with it.
        choose(0, ["tech", "nav"])
        join()
        choose(0, ["tech", "energy", "trace", "corpus"])
        choose(1, ["tech", "nav", "energy"])
        self.assertEqual([["tech"], []], leave())
        self.assertEqual(TEL_STORE.PROGRAMME_END, self.tel.consents(ids[1])[-1]["text_version"])
        # A choice made before the departure, by a phone without network, opens nothing; a new one does.
        choose(1, ["energy"], t=TEL_STORE.now_ms() - DAY_MS)
        self.assertEqual([], self.tel.levels(ids[1]))
        choose(1, ["energy"])
        self.assertEqual(["energy"], self.tel.levels(ids[1]))
        # A restart applies the departure again without touching the choice made after it.
        self.assertEqual(["energy"], TEL_STORE.Store(self.tel.path).levels(ids[1]))
        join()
        choose(1, ["energy", "nav"])
        self.assertEqual([["tech"], ["energy"]], leave())

    def test_leaving_waits_for_the_telemetry(self):
        _, e = self.make()
        me = self.basic(e)
        self.call("POST", "/api/v1/me/telemetry", {}, me)
        self.call("POST", "/api/v1/me/join", {"code": self.store.create_invitation("Zoé")[1]}, me)
        base, self.link.base = self.link.base, "http://127.0.0.1:1"
        self.assertEqual((503, {"error": "telemetry_unreachable"}), self.call("DELETE", "/api/v1/me/programme", headers=me))
        self.assertTrue(self.call("GET", "/api/v1/me", headers=me)[1]["tester"])
        self.link.base = base
        self.assertFalse(self.call("DELETE", "/api/v1/me/programme", headers=me)[1]["tester"])

    def test_only_its_own_provisioner_ends_a_programme(self):
        _, t = self.call("POST", "/api/v1/me/telemetry", {}, self.basic(self.make()[1]))
        cid = self.tel.authenticate(t["telemetry_token"])["id"]
        other = self.tel.add_client("other", "provisioner")[1]
        path = "/v1/clients/%s/programme-end" % cid
        for token, since, status in ((other, 1, 404), (self.prov, "x", 400), (t["telemetry_token"], 1, 405), (self.prov, 1, 200)):
            with self.subTest(status=status):
                if status == 200:
                    self.assertEqual({"ended": True}, self.link._call("POST", path, token, {"since": since}))
                    continue
                with self.assertRaises(urllib.error.HTTPError) as e:
                    self.link._call("POST", path, token, {"since": since})
                self.assertEqual(status, e.exception.code)
                e.exception.close()
        self.assertEqual(401, self.tel_call("POST", path, self.prov, {"since": 1})[0])  # never from outside

    def test_one_report_is_taken_back_for_good(self):
        a, b = self.enroll(), self.enroll()
        ids = [str(uuid.uuid4()) for _ in range(2)]
        for i in ids:
            self.call("POST", "/api/v1/reports", {"id": i, "t": T0, "category": "voice", "consent": 1, "comment": "words of " + i}, self.basic(a))
        copy = os.path.join(self.dir.name, "copy.db")
        self.store.backup(copy)
        path = "/api/v1/reports/" + ids[0]
        self.assertEqual(404, self.call("DELETE", path, headers=self.basic(b))[0])
        self.store.suspend(a["user_id"], "fraud", "Essai")
        self.assertEqual((200, {"erased": True}), self.call("DELETE", path, headers=self.basic(a)))
        self.assertEqual(404, self.call("DELETE", path, headers=self.basic(a))[0])
        self.assertEqual([ids[1]], [r["id"] for r in self.store.reports()])
        for f in (os.path.basename(self.store.path), os.path.basename(self.store.path) + "-wal"):
            full = os.path.join(self.dir.name, f)
            if os.path.exists(full):
                with open(full, "rb") as h:
                    self.assertNotIn(("words of " + ids[0]).encode(), h.read(), f)
        shutil.copy(self.store.path + ".erasures", copy + ".erasures")
        self.assertEqual([ids[1]], [r["id"] for r in Store(copy, self.clock).reports()])

    def test_a_volunteer_without_profile(self):
        s, e = self.call("POST", "/api/v1/volunteer", {"install_id": str(uuid.uuid4()), "email": "kept@nowhere.fr", "age_15": True})
        self.assertEqual((200, None, None, None, False), (s, e["username"], e["email"], e["recovery_code"], e["telemetry"]))
        self.assertEqual(200, self.call("POST", "/api/v1/me/telemetry", {}, self.basic(e))[0])
        self.assertEqual(409, self.call("POST", "/api/v1/me/recovery", {}, self.basic(e))[0])
        self.assertEqual(200, self.call("DELETE", "/api/v1/me", headers=self.basic(e))[0])

    def test_profiles_are_not_made_by_the_hundred(self):
        got = [self.make("name%d" % i)[0] for i in range(8)]
        self.assertEqual(({200, 429}, 5), (set(got), got.count(200)))

    def test_a_restored_backup_keeps_an_erased_email_away(self):
        _, e = self.make(email="zoe@example.org")
        path = os.path.join(self.dir.name, "copy.db")
        self.store.backup(path)
        self.call("POST", "/api/v1/me/profile", {"email": ""}, self.basic(e))
        os.replace(self.store.path + ".erasures", path + ".erasures")
        self.assertIsNone(Store(path, self.clock).device(e["device"])["email"])


class Applications(HttpBase):
    """The site's /devenir-testeur: closed by default, one neutral answer, a person decides."""

    def setUp(self):
        super().setUp()
        self.api = server.Api(self.store, self.link, applications_open=True)
        self.http = self.serve(server.Server, server.make_handler(self.api, self.limiter, True, True))
        self.addrs = ("198.51.100.%d" % (n % 250 + 1) for n in itertools.count())

    def form(self, **change):
        return {"email": "camille@example.org", "phone_model": "Pixel 8", "vehicle": "Hyundai Kona 64 kWh", "powertrain": "electric",
                "android_auto": "yes", "obd": "unknown", "consent": True, "notice": 1, "website": "", **change}

    def send(self, wait_ms=5000, addr=None, headers=None, **change):
        s, state = self.call("GET", "/api/v1/apply")
        self.assertEqual((200, True, 1), (s, state["open"], state["notice"]))
        self.clock.ms += wait_ms
        return self.call("POST", "/api/v1/apply", self.form(**{"token": state["token"], **change}), headers, addr=addr or next(self.addrs))

    def rows(self):
        return self.store.applications()

    def test_closed_by_default_nothing_is_read_or_stored(self):
        closed = self.serve(server.Server, server.make_handler(server.Api(self.store, self.link), self.limiter, True, True))
        self.assertEqual((200, {"open": False}), self.call("GET", "/api/v1/apply", port=closed.server_port))
        self.assertEqual((403, {"error": "closed"}), self.call("POST", "/api/v1/apply", self.form(), port=closed.server_port))
        self.assertEqual([], self.rows())
        for value, is_open in ((None, False), ("0", False), ("true", False), ("1", True)):  # the service as it starts
            env = {k: v for k, v in os.environ.items() if k != "APPLICATIONS_OPEN"} | {"DB_PATH": self.store.path} | ({"APPLICATIONS_OPEN": value} if value else {})
            with mock.patch.dict(os.environ, env, clear=True), mock.patch.object(server, "Server"), mock.patch.object(server.threading, "Thread"), \
                    mock.patch.object(server, "make_handler") as made, contextlib.redirect_stderr(io.StringIO()):
                server.main()
            self.assertEqual(is_open, made.call_args[0][0].applications_open, value)

    def test_an_application_is_stored_once_and_always_answered_the_same(self):
        first = self.send()
        self.assertEqual((200, {"status": "received"}), first)
        self.assertEqual(first, self.send(email=" Camille@Example.ORG ", vehicle="Another car"))
        (a,) = self.rows()
        self.assertEqual(("camille@example.org", "Hyundai Kona 64 kWh", "pending", 1, None), (a["email"], a["vehicle"], a["state"], a["notice"], a["decided_ms"]))
        columns = {r["name"] for r in self.store.db().execute("PRAGMA table_info(applications)")}
        self.assertEqual({"id", "email", "phone_model", "vehicle", "powertrain", "android_auto", "obd", "created_ms", "notice", "state",
                          "decided_ms", "invitation"}, columns)  # no name, no phone number, no address of any kind
        self.assertNotIn("198.51.100", json.dumps(self.store.all("SELECT * FROM audit")) + json.dumps(self.rows()))
        self.assertNotIn("example.org", json.dumps(self.store.all("SELECT * FROM audit")))

    def test_every_field_is_checked(self):
        for change, why in (({"email": "camille"}, "bad_email"), ({"email": "a@b"}, "bad_email"), ({"email": "a b@example.org"}, "bad_email"),
                            ({"email": "x" * 250 + "@example.org"}, "bad_email"), ({"email": None}, "bad_email"), ({"email": 5}, "bad_email"),
                            ({"phone_model": "x"}, "bad_phone_model"), ({"phone_model": "x" * 61}, "bad_phone_model"), ({"phone_model": ["Pixel"]}, "bad_phone_model"),
                            ({"vehicle": ""}, "bad_vehicle"), ({"vehicle": "x" * 81}, "bad_vehicle"), ({"powertrain": "nuclear"}, "bad_powertrain"),
                            ({"powertrain": ["electric"]}, "bad_powertrain"), ({"android_auto": "maybe"}, "bad_android_auto"), ({"obd": True}, "bad_obd"),
                            ({"consent": False}, "consent_required"), ({"consent": "true"}, "consent_required"), ({"consent": 1}, "consent_required"),
                            ({"notice": 2}, "bad_notice"), ({"notice": True}, "bad_notice"), ({"name": "Camille"}, "bad_request"),
                            ({"token": "5.abc"}, "stale"), ({"token": None}, "stale")):
            self.assertEqual((400 if why != "stale" else 409, {"error": why}), self.send(**change), change)
        self.assertEqual(409, self.send(wait_ms=3 * 3600_000)[0])  # a page left open for hours asks for a new token
        self.assertEqual(400, self.send(headers={"Content-Type": "text/plain"})[0])  # what a form of another site could send
        self.assertEqual(400, self.send(headers={"Content-Type": "application/x-www-form-urlencoded"})[0])
        self.assertEqual(413, self.send(vehicle="x" * 5000)[0])
        self.assertEqual(400, self.call("POST", "/api/v1/apply", [], addr=next(self.addrs))[0])
        self.assertEqual([], self.rows())
        self.assertEqual(200, self.send(phone_model="x" * 60, vehicle="é" * 80)[0])
        self.assertEqual(1, len(self.rows()))

    def test_a_script_is_answered_like_anyone_and_leaves_nothing(self):
        self.assertEqual((200, {"status": "received"}), self.send(website="https://spam.example.org"))
        self.assertEqual((200, {"status": "received"}), self.send(wait_ms=500))  # sent half a second after the page opened
        self.assertEqual(400, self.send(wait_ms=500, email="x")[0])
        self.assertEqual([], self.rows())

    def test_few_from_one_address_and_a_ceiling_for_all(self):
        self.assertLess(server.APPLY_PER_MIN, server.NEW_PER_MIN)
        got = [self.send(addr="203.0.113.7", email="a%d@example.org" % i)[0] for i in range(4)]
        self.assertEqual([200, 200, 429, 429], got)
        with mock.patch("store.MAX_APPLICATIONS_PER_DAY", 3):
            self.assertEqual(200, self.send(email="c@example.org")[0])
            self.assertEqual((429, {"error": "daily_limit"}), self.send(email="d@example.org"))
            self.assertEqual(200, self.send(email="c@example.org")[0])  # already known: still the neutral answer
            self.clock.ms += DAY_MS
            self.assertEqual(200, self.send(email="d@example.org")[0])
        self.assertEqual(4, len(self.rows()))

    def test_a_person_decides_and_nothing_is_sent(self):
        admin, _ = self.login()
        self.send()
        self.send(email="zoe@example.org")
        self.assertEqual(401, self.call("GET", "/admin/api/applications")[0])
        s, rows = self.call("GET", "/admin/api/applications?state=pending", headers=admin)
        self.assertEqual((200, 2), (s, len(rows)))
        zoe, camille = (r["id"] for r in rows)
        no_csrf = {"Cookie": admin["Cookie"]}
        for method, path in (("POST", "/accept"), ("POST", "/refuse"), ("POST", "/invite"), ("DELETE", "")):
            self.assertEqual((403, {"error": "bad_csrf"}), self.call(method, "/admin/api/applications/" + camille + path, {}, no_csrf), path)
        self.assertEqual(["pending", "pending"], [r["state"] for r in self.rows()])
        self.assertEqual(409, self.call("POST", "/admin/api/applications/%s/invite" % camille, {"label": "Camille"}, admin)[0])  # not accepted yet
        self.assertEqual(200, self.call("POST", "/admin/api/applications/%s/accept" % camille, {}, admin)[0])
        self.assertEqual(200, self.call("POST", "/admin/api/applications/%s/refuse" % zoe, {}, admin)[0])
        self.assertEqual(404, self.call("POST", "/admin/api/applications/a-nobody/accept", {}, admin)[0])
        self.assertEqual(400, self.call("GET", "/admin/api/applications?state=lost", headers=admin)[0])
        self.assertEqual([], self.store.invitations())  # accepting records the decision, nothing more
        s, made = self.call("POST", "/admin/api/applications/%s/invite" % camille, {"label": "Candidature de décembre"}, admin)
        self.assertEqual(200, s)
        self.assertTrue(made["link"].startswith("https://volt.hexoria.fr/invitation#" + made["code"]))
        self.assertEqual("play", self.call("POST", "/api/v1/invitation", {"code": made["code"]})[1]["channel"])
        self.assertEqual(409, self.call("POST", "/admin/api/applications/%s/invite" % camille, {"label": "x"}, admin)[0])
        self.assertEqual(409, self.call("POST", "/admin/api/applications/%s/refuse" % camille, {}, admin)[0])  # its invitation first
        s, accepted = self.call("GET", "/admin/api/applications?state=accepted", headers=admin)
        self.assertEqual([(camille, 1, self.clock())], [(r["id"], r["invited"], r["decided_ms"]) for r in accepted])
        s, export = self.call("GET", "/admin/api/applications/export", headers=admin)
        self.assertEqual({"camille@example.org", "zoe@example.org"}, {r["email"] for r in export["applications"]})
        self.assertEqual((200, {"deleted": True}), self.call("DELETE", "/admin/api/applications/" + zoe, None, admin))
        self.assertEqual(404, self.call("DELETE", "/admin/api/applications/" + zoe, None, admin)[0])
        self.assertEqual([camille], [r["id"] for r in self.rows()])
        actions = [(a["action"], a["target"]) for a in self.store.all("SELECT * FROM audit")]
        for done in (("application_accept", camille), ("application_refuse", zoe), ("application_deleted", zoe), ("applications_export", None)):
            self.assertIn(done, actions)
        self.assertNotIn("example.org", json.dumps(self.store.all("SELECT * FROM audit")))
        self.assertEqual(200, self.send(email="zoe@example.org")[0])  # deleted, so unknown again
        self.assertEqual(2, len(self.rows()))

    def test_how_long_an_application_is_kept(self):
        """The figures of the privacy pages, a day before and a day after."""
        start = self.clock.ms
        for who in ("waiting", "refused", "accepted", "invited", "tester"):
            self.store.apply(self.form(email=who + "@example.org"))
        ids = {a["email"].split("@")[0]: a["id"] for a in self.rows()}
        self.store.decide(ids["refused"], "refused")
        for who in ("accepted", "invited", "tester"):
            self.store.decide(ids[who], "accepted")
        self.store.invite_applicant(ids["invited"], "Never used", days=30)
        _, code = self.store.invite_applicant(ids["tester"], "Used")
        d, _, _ = self.store.enroll(code, str(uuid.uuid4()), someone(), age_15=True)

        def after(days):
            self.clock.ms = start + days * DAY_MS
            self.store.seen(d)  # the tester keeps using the app
            self.store.purge()
            return sorted(a["email"].split("@")[0] for a in self.rows())

        self.assertEqual(["accepted", "invited", "refused", "tester", "waiting"], after(29))
        self.assertEqual(["accepted", "invited", "tester", "waiting"], after(31))
        self.assertEqual(["accepted", "invited", "tester", "waiting"], after(119))
        self.assertEqual(["accepted", "tester", "waiting"], after(121))  # its invitation expired 90 days ago, unused
        self.assertEqual(["accepted", "tester", "waiting"], after(364))
        self.assertEqual(["tester"], after(366))
        self.assertEqual(["tester"], after(800))  # as long as the access it opened
        self.store.erase_tester(d["tester"])
        self.assertEqual([], self.rows())  # at once, without waiting for the next purge

    def test_leaving_the_programme_takes_the_application_too(self):
        aid = self.store.apply(self.form())
        self.store.decide(aid, "accepted")
        _, code = self.store.invite_applicant(aid, "Camille")
        d, _, _ = self.store.enroll(code, str(uuid.uuid4()), someone(), age_15=True)
        self.store.leave(d["tester"])
        self.assertEqual([], self.rows())

    def test_a_restored_backup_does_not_bring_a_deleted_application_back(self):
        gone, kept = self.store.apply(self.form()), self.store.apply(self.form(email="zoe@example.org"))
        path = os.path.join(self.dir.name, "copy.db")
        self.store.backup(path)
        self.store.delete_application(gone)
        os.replace(self.store.path + ".erasures", path + ".erasures")
        self.assertEqual([kept], [a["id"] for a in Store(path, self.clock).applications()])
        with open(path + ".erasures", encoding="utf-8") as f:
            self.assertNotIn("example.org", f.read())

    def test_a_database_made_before_the_applications_gets_the_table(self):
        d, key, _ = self.join()
        with self.store.tx() as db:
            db.execute("DROP TABLE applications")
        st = Store(self.store.path, self.clock)
        self.assertTrue(st.authenticate(d["id"], key))
        self.assertTrue(st.apply(self.form()))


class Backup(Base):
    def test_backup_restores_a_working_service(self):
        d, key, _ = self.join()
        path = os.path.join(self.dir.name, "copy.db")
        self.store.backup(path)
        self.assertEqual(1, manage.check(path)["devices"])
        self.store.erase_tester(d["tester"])
        self.assertTrue(Store(path, self.clock).authenticate(d["id"], key))

    def test_an_erased_person_leaves_the_disk_at_once(self):
        d, _, _ = self.join()
        self.store.erase_tester(d["tester"])
        for f in os.listdir(self.dir.name):
            with open(os.path.join(self.dir.name, f), "rb") as h:
                self.assertNotIn(b"Camille", h.read(), f)

    def test_a_restored_backup_does_not_bring_back_what_was_erased(self):
        inv, late_code = self.store.create_invitation("Paul")
        gone, gone_key, _ = self.join()
        cut, cut_key, _ = self.join()
        kept, kept_key, _ = self.join()
        path = os.path.join(self.dir.name, "copy.db")
        self.store.backup(path)
        late, _, _ = self.store.enroll(late_code, str(uuid.uuid4()), someone(), age_15=True)
        self.store.erase_tester(gone["tester"])
        self.store.erase_tester(late["tester"])  # enrolled after the backup: only the invitation is in it, with the name
        self.store.revoke_device(cut["id"])
        os.replace(self.store.path + ".erasures", path + ".erasures")
        st = Store(path, self.clock)
        self.assertEqual([False, False, True], [bool(st.authenticate(d["id"], k)) for d, k in (
            (gone, gone_key), (cut, cut_key), (kept, kept_key))])
        self.assertNotIn(gone["tester"], [t["id"] for t in st.testers()])
        self.assertNotIn(inv["id"], [i["id"] for i in st.invitations()])
        with open(path + ".erasures", encoding="utf-8") as f:
            self.assertNotIn("Camille", f.read())

    def test_an_access_unused_for_a_year_leaves_with_its_tester(self):
        d, key, _ = self.join()
        self.store.set_telemetry_client(d["id"], "device-1")
        self.clock.ms += 366 * DAY_MS
        self.store.purge()
        self.assertIsNone(self.store.authenticate(d["id"], key))
        self.clock.ms += 31 * DAY_MS
        self.store.purge()
        self.assertEqual(1, len(self.store.testers()))  # the telemetry has not cut its side yet
        self.store.set_telemetry_client(d["id"], None)
        self.store.purge()
        self.assertEqual([], self.store.testers())
        self.assertEqual([], self.store.invitations())

    def test_a_damaged_backup_is_seen(self):
        self.join()
        path = os.path.join(self.dir.name, "copy.db")
        self.store.backup(path)
        with open(path, "r+b") as f:
            f.seek(4096)
            f.write(b"\xff" * 4096)
        with self.assertRaises((SystemExit, sqlite3.DatabaseError)):
            manage.check(path)


class DeployBackup(unittest.TestCase):
    def test_no_copy_is_older_than_14_days(self):
        """deploy/backup.sh as it is, night after night, with one night missed; only docker is replaced."""
        here = os.path.dirname(os.path.abspath(__file__))
        with tempfile.TemporaryDirectory() as d:
            shutil.copy(os.path.join(here, "deploy", "backup.sh"), d)
            folder = os.path.join(d, "testers-data", "backup")
            os.makedirs(folder)
            fake = os.path.join(d, "docker")
            with open(fake, "w", encoding="utf-8") as f:  # docker exec voltnav-testers python3 manage.py backup /data/backup/NAME
                f.write('#!/bin/sh\n[ -z "$FAIL" ] && : > "%s/$(basename "$6")"\n' % folder)
            os.chmod(fake, 0o755)
            now = time.time()

            def night(ages, **env):
                for f in os.listdir(folder):
                    os.remove(os.path.join(folder, f))
                for days in ages:
                    p = os.path.join(folder, "testers-%s.db" % days)
                    with open(p, "w", encoding="utf-8"):
                        pass
                    os.utime(p, (now - days * 86400, now - days * 86400))
                r = subprocess.run([os.path.join(d, "backup.sh")], env={**os.environ, "PATH": d + ":" + os.environ["PATH"], **env})
                return r.returncode, sorted(f for f in os.listdir(folder) if f in ["testers-%s.db" % a for a in ages])

            self.assertEqual((0, ["testers-1.db", "testers-12.db"]), night([1, 12, 13, 14, 15, 40]))
            self.assertEqual((0, ["testers-1.db"]), night([1, 13.99]))  # a missed night: gone before the 14th day ends
            self.assertEqual([], night([13, 14], FAIL="1")[1])  # a copy that fails does not keep the old ones


class Totp(unittest.TestCase):
    def test_rfc_6238_vectors(self):
        secret = base64.b32encode(b"12345678901234567890").decode()
        for at, want in ((59, "287082"), (1111111109, "081804"), (20000000000, "353130")):
            self.assertEqual(want, codes.totp(secret, at // 30))

    def test_a_code_works_once(self):
        s = codes.new_totp_secret()
        step = codes.totp_step(s, codes.totp(s, 100), 0, 3000)
        self.assertEqual(100, step)
        self.assertIsNone(codes.totp_step(s, codes.totp(s, 100), step, 3000))
        self.assertIsNone(codes.totp_step(s, codes.totp(s, 90), 0, 3000))


if __name__ == "__main__":
    unittest.main()
