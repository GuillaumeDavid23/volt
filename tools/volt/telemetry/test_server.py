"""Tests of the telemetry server: python3 -m unittest discover -s tools/volt/telemetry (no dependency)."""

import contextlib
import gzip
import io
import json
import os
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import analysis  # noqa: E402
import base64  # noqa: E402
import shutil  # noqa: E402
import demo_data  # noqa: E402
import store  # noqa: E402
import tombstone  # noqa: E402
from server import Api, Limiter, make_handler  # noqa: E402
from store import DAY_MS, Store, now_ms  # noqa: E402


class ServerBase(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = Store(os.path.join(self.tmp.name, "t.db"), retention_days=30)
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(Api(self.store)))
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()
        self.base = "http://127.0.0.1:%d" % self.httpd.server_address[1]
        self.dev, self.dev_token = self.store.add_client("S26 test", "device")
        _, self.reader = self.store.add_client("agent", "reader")
        _, self.admin = self.store.add_client("guillaume", "admin")

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
        self.tmp.cleanup()

    def call(self, method, path, token=None, body=None, gz=False, data_class="all"):
        if method == "GET" and data_class and path.startswith("/v1/") and "data=" not in path:
            path += ("&" if "?" in path else "?") + "data=" + data_class  # demo records are synthetic
        data = None
        headers = {}
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
            if gz:
                data = gzip.compress(data)
                headers["Content-Encoding"] = "gzip"
        if token:
            headers["Authorization"] = "Bearer " + token
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=10) as r:
                raw = r.read()
                ct = r.headers.get("Content-Type", "")
                return r.status, (json.loads(raw) if ct.startswith("application/json") else raw.decode())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"{}")

    def ingest(self, records, gz=False):
        return self.call("POST", "/v1/ingest", self.dev_token, {"schema": 1, "batch": "seg-1.jsonl", "events": records}, gz)


class ServerTest(ServerBase):
    def test_auth_and_roles(self):
        self.assertEqual(self.call("GET", "/v1/sessions")[0], 401)
        self.assertEqual(self.call("GET", "/v1/sessions", "wrong")[0], 401)
        self.assertEqual(self.call("GET", "/v1/sessions", self.dev_token)[0], 403)  # device cannot read
        self.assertEqual(self.call("POST", "/v1/ingest", self.reader, {"schema": 1, "events": []})[0], 403)
        self.assertEqual(self.call("DELETE", "/v1/sessions/x", self.reader)[0], 403)
        self.assertEqual(self.call("GET", "/healthz")[0], 200)
        self.assertEqual(self.call("GET", "/")[0], 200)  # dashboard shell is public, data is not
        self.assertNotIn("token", json.dumps(self.store.clients()))

    def test_revoked_token_is_refused(self):
        cid, tok = self.store.add_client("old phone", "device")
        self.store.revoke_client(cid)
        self.assertEqual(self.call("POST", "/v1/ingest", tok, {"schema": 1, "events": []})[0], 401)

    def test_ingest_is_idempotent_and_gzip(self):
        recs = demo_data.session_records(n=40)
        s, r = self.ingest(recs, gz=True)
        self.assertEqual(s, 200)
        self.assertEqual(r["accepted"], len(recs))
        s, r = self.ingest(recs)  # same segment re-sent after a lost answer
        self.assertEqual((r["accepted"], r["duplicates"]), (0, len(recs)))
        st = self.call("GET", "/v1/stats", self.reader)[1]
        self.assertEqual(st["events"], len(recs))

    def test_invalid_records_are_rejected_one_by_one(self):
        good = demo_data.session_records(n=2)[:1]
        bad = [{"id": "x"}, {"id": "a:1", "sid": "a", "t": "nope", "type": "gps"}, {"id": "b:1", "sid": "b", "t": 1, "type": "Bad Type"}]
        s, r = self.ingest(good + bad)
        self.assertEqual((s, r["accepted"], r["rejected"]), (200, 1, 3))
        self.assertEqual(self.ingest([])[0], 200)
        self.assertEqual(self.call("POST", "/v1/ingest", self.dev_token, {"schema": 2, "events": []})[0], 400)

    def test_server_filters_personal_keys_and_coarsens_location(self):
        rec = [{"id": "p:1", "sid": "p", "seq": 1, "t": now_ms(), "type": "session_start", "f": {"location": "COARSE"}},
               {"id": "p:2", "sid": "p", "seq": 2, "t": now_ms(), "type": "gps",
                "f": {"lat": 50.123456, "lon": 2.123456, "home_address": "x", "authToken": "y", "driving": True}}]
        self.ingest(rec)
        evs = self.call("GET", "/v1/sessions/p/events?type=gps", self.reader)[1]
        self.assertEqual(evs[0]["f"], {"lat": 50.12, "lon": 2.12, "driving": True})

    def test_session_cannot_be_hijacked_by_another_device(self):
        self.ingest(demo_data.session_records(sid="mine", n=2))
        _, other = self.store.add_client("other", "device")
        rec = [{"id": "mine:999", "sid": "mine", "seq": 999, "t": now_ms(), "type": "error", "f": {}}]
        s, r = self.call("POST", "/v1/ingest", other, {"schema": 1, "events": rec})
        self.assertEqual(r["rejected"], 1)

    def test_trip_errors_and_analyses(self):
        self.ingest(demo_data.session_records(sid="a", n=200, pred_end=34, real_end=30, crash=True))
        trips = self.call("GET", "/v1/trips", self.reader)[1]
        self.assertEqual(len(trips), 1)
        t = trips[0]
        self.assertEqual((t["used_pct"], t["pred_used_pct"], t["error_pts"]), (7.0, 3.0, 4.0))
        self.assertAlmostEqual(t["error_rel"], 7 / 3 - 1, places=3)
        self.assertFalse(t["prudent_held"])  # prudent 31 % > real 30 %
        errs = self.call("GET", "/v1/analysis/prediction-errors", self.reader)[1]
        self.assertEqual(errs[0]["mean_error_pts"], 4.0)
        energy = self.call("GET", "/v1/sessions/a/energy", self.reader)[1]
        self.assertGreater(energy["integrated"]["kwh_used"], 0)
        self.assertEqual(energy["contrib"]["regen_wh"], -600)
        track = self.call("GET", "/v1/sessions/a/track", self.reader)[1]
        self.assertEqual(track["properties"]["points"], 200)
        crashes = self.call("GET", "/v1/crashes", self.reader)[1]
        self.assertEqual(len(crashes), 1)
        self.assertIn("route_recalc", crashes[0]["f"]["breadcrumbs"])
        obd = self.call("GET", "/v1/sessions/a/obd", self.reader)[1]
        self.assertIn({"state": "lost", "reason": "timeout", "when": "moving", "count": 1}, obd["links"])
        temp = [s for s in obd["signals"] if s["signal"] == "BATTERY_TEMP_AVG"][0]
        self.assertEqual(temp["invalid"], temp["samples"])
        versions = self.call("GET", "/v1/analysis/versions", self.reader)[1]
        self.assertEqual((versions[0]["crashes"], versions[0]["trips"]), (1, 1))
        perf = self.call("GET", "/v1/analysis/performance", self.reader)[1]
        self.assertGreater(perf[0]["frames"], 0)
        s, md = self.call("GET", "/v1/sessions/a/report.md", self.reader)
        self.assertEqual(s, 200)
        self.assertIn("Écart première prévision", md)
        self.assertIn("IllegalStateException", self.call("GET", "/v1/report.md", self.reader)[1])

    def test_csv_and_ndjson_exports(self):
        self.ingest(demo_data.session_records(sid="c", n=10))
        s, csv_text = self.call("GET", "/v1/sessions/c/events?type=gps&format=csv", self.reader)
        self.assertEqual(s, 200)
        self.assertTrue(csv_text.startswith("t,type,seq,trip,lat,lon"))
        self.assertEqual(len(csv_text.strip().splitlines()), 11)
        s, nd = self.call("GET", "/v1/sessions/c/events?format=ndjson&type=gps", self.reader)
        self.assertEqual(len(nd.strip().splitlines()), 10)
        self.assertTrue(self.call("GET", "/v1/trips?format=csv", self.reader)[1].startswith("trip,"))

    def test_deletion_and_retention(self):
        self.ingest(demo_data.session_records(sid="d", n=5))
        self.assertEqual(self.call("DELETE", "/v1/sessions/d", self.admin)[0], 200)
        self.assertEqual(self.call("GET", "/v1/sessions/d", self.reader)[0], 404)
        self.ingest(demo_data.session_records(sid="e", n=5))
        s, r = self.call("DELETE", "/v1/me/data", self.dev_token)
        self.assertGreater(r["deleted_events"], 0)
        self.ingest(demo_data.session_records(sid="f", n=5))
        self.assertEqual(self.store.purge(now_ms() + 29 * DAY_MS), 0)
        self.assertGreater(self.store.purge(now_ms() + 31 * DAY_MS), 0)
        self.assertEqual(self.call("GET", "/v1/stats", self.reader)[1]["sessions"], 0)

    def test_an_access_withdrawn_long_ago_is_forgotten(self):
        cid, _ = self.store.add_client("Paul", "device")
        self.store.revoke_client(cid)
        known = lambda: cid in [c["id"] for c in self.store.clients()]  # noqa: E731
        self.store.purge(now_ms() + 29 * DAY_MS)
        self.assertTrue(known())
        self.store.purge(now_ms() + 31 * DAY_MS)
        self.assertFalse(known())
        self.assertEqual(self.call("GET", "/v1/stats", self.reader)[0], 200)  # the live accesses stay
        self.assertEqual(self.store.db().execute("PRAGMA secure_delete").fetchone()[0], 1)

    def test_an_access_unused_for_a_year_is_forgotten(self):
        known = lambda: self.dev in [c["id"] for c in self.store.clients()]  # noqa: E731
        self.store.purge(now_ms() + 364 * DAY_MS)
        self.store.purge(now_ms() + 364 * DAY_MS + 31 * DAY_MS)  # withdrawn here, still known
        self.assertTrue(known())
        self.assertEqual(self.ingest([])[0], 401)
        self.store.purge(now_ms() + 800 * DAY_MS)
        self.assertFalse(known())
        self.assertEqual(self.call("GET", "/v1/stats", self.reader)[0], 200)  # readers do not expire

    def test_a_restored_backup_does_not_bring_back_what_was_erased(self):
        rec = lambda i, kind="gps", **f: {"id": "s%s:%s" % (i, kind), "sid": "s%s" % i, "t": now_ms(), "type": kind, "f": f}  # noqa: E731
        phones = {}
        for who in ("gone", "emptied", "narrowed", "cut", "kept"):
            cid, token = self.store.add_client(who, "device")
            self.store.set_consents(cid, {"levels": ["nav", "energy"], "t": 1, "text_version": 1})
            self.store.ingest(cid, {"schema": 1, "events": [rec(who, "route_built"), rec(who, "energy_sample", soc_pct=50)]})
            phones[who] = cid, token
        backup = os.path.join(self.tmp.name, "backup.db")
        self.store.db().execute("VACUUM INTO ?", (backup,))
        self.store.forget_device(phones["gone"][0])
        self.store.delete_device_data(phones["emptied"][0])
        self.store.set_consents(phones["narrowed"][0], {"levels": ["energy"], "t": 2, "text_version": 1, "erase": True})
        self.store.revoke_client(phones["cut"][0])
        # The documented restore: the copy over the database, its -wal and -shm away; the list of erasures stays.
        self.store.db().close()
        self.store._local.conn = None
        for end in ("-wal", "-shm"):
            if os.path.exists(self.store.path + end):
                os.remove(self.store.path + end)
        shutil.copy(backup, self.store.path)

        def check(st):
            held = lambda who: {r["type"] for r in st.db().execute("SELECT type FROM events WHERE device=?", (phones[who][0],))}  # noqa: E731
            self.assertEqual(held("gone"), set())
            self.assertNotIn(phones["gone"][0], [c["id"] for c in st.clients()])
            self.assertEqual(st.consents(phones["gone"][0]), [])
            self.assertEqual(held("narrowed"), {"energy_sample"})
            self.assertEqual(st.levels(phones["narrowed"][0]), ["energy"])
            self.assertIsNone(st.authenticate(phones["cut"][1]))
            self.assertEqual(held("kept"), {"route_built", "energy_sample"})
            return held("emptied")

        self.assertEqual(check(Store(self.store.path)), set())
        st = Store(self.store.path)
        time.sleep(0.01)
        st.ingest(phones["emptied"][0], {"schema": 1, "events": [rec("later", "route_built")]})  # what comes after an erasure stays
        self.assertEqual(check(Store(self.store.path)), {"route_built"})
        st.purge(now_ms() + 61 * DAY_MS)
        self.assertEqual(st.erasures.read(), [])

    def test_both_services_keep_erasures_the_same_way(self):
        here = os.path.dirname(os.path.abspath(__file__))
        with open(os.path.join(here, "erasures.py")) as a, open(os.path.join(here, "..", "testers", "erasures.py")) as b:
            self.assertEqual(a.read(), b.read())

    def test_body_limit(self):
        recs = [{"id": "z:%d" % i, "sid": "z", "t": now_ms(), "type": "gps", "f": {}} for i in range(5001)]
        self.assertEqual(self.ingest(recs)[0], 400)

    def test_battery_evidence_is_the_weaker_end(self):
        import store
        ev = lambda a, b, end=40.0: store.evidence({  # noqa: E731
            "soc_start_pct": 60.0, "soc_start_source": a, "soc_end_pct": end, "soc_end_source": b})
        self.assertEqual("measured", ev("MEASURED", "MEASURED"))
        self.assertEqual("confirmed", ev("MEASURED", "MANUAL"))
        self.assertEqual("estimated", ev("MEASURED", "ESTIMATED", None))
        self.assertEqual("simulated", ev("SIMULATED", "MEASURED"))
        self.assertEqual("unknown", ev(None, None))

    def test_a_car_with_an_engine_is_not_judged_by_the_battery_forecast(self):
        import store
        trip = {"soc_start_pct": 60.0, "soc_start_source": "MEASURED", "soc_end_pct": 40.0, "soc_end_source": "MEASURED",
                "soc_pred_end_pct": 45.0, "pred_wh": 7000, "usable_kwh": 46.3, "end_ms": 1, "end_reason": "arrived"}
        self.assertEqual(5.0, store.with_errors({**trip, "powertrain": "ELECTRIC"})["error_pts"])
        for kind in ("DIESEL", "PETROL", "HYBRID", "PLUG_IN_HYBRID"):
            t = store.with_errors({**trip, "powertrain": kind})
            self.assertEqual(("engine", None, None), (t["evidence"], t["error_pts"], t["error_energy_pts"]))

    def test_openapi_and_schema_are_served(self):
        self.assertEqual(self.call("GET", "/v1/openapi.json", self.reader)[1]["openapi"], "3.1.0")
        self.assertIn("energy_prediction", self.call("GET", "/v1/schema", self.reader)[1]["types"])


class PersistentConnectionTest(ServerBase):
    """Early answers must not leave an unread body on a kept-alive connection (401 then 501 seen on the VPS)."""

    def exchange(self, *requests, idle=0.5):
        import socket

        port = self.httpd.server_address[1]
        with socket.create_connection(("127.0.0.1", port), timeout=5) as sock:
            sock.sendall(b"".join(requests))
            sock.settimeout(idle)
            data = b""
            try:
                while True:
                    chunk = sock.recv(65536)
                    if not chunk:
                        return data.decode("latin-1"), True  # the server closed the connection
                    data += chunk
            except TimeoutError:
                return data.decode("latin-1"), False

    @staticmethod
    def post(path, body, token=None, extra=b""):
        head = "POST %s HTTP/1.1\r\nHost: t\r\nContent-Type: application/json\r\n" % path
        if token:
            head += "Authorization: Bearer %s\r\n" % token
        return head.encode() + extra + b"Content-Length: %d\r\n\r\n" % len(body) + body

    GET_HEALTH = b"GET /healthz HTTP/1.1\r\nHost: t\r\n\r\n"

    def statuses(self, text):
        import re

        return [int(m) for m in re.findall(r"HTTP/1\.1 (\d{3}) ", text)]

    def test_refused_token_closes_the_connection_before_the_unread_body(self):
        body = json.dumps({"schema": 1, "events": []}).encode()
        text, closed = self.exchange(self.post("/v1/ingest", body), self.GET_HEALTH)
        self.assertEqual(self.statuses(text), [401])
        self.assertIn("Connection: close", text)
        self.assertTrue(closed)

    def test_too_large_body_closes_the_connection(self):
        head = b"POST /v1/ingest HTTP/1.1\r\nHost: t\r\nAuthorization: Bearer " + self.dev_token.encode()
        head += b"\r\nContent-Length: %d\r\n\r\n" % (64 * 1024 * 1024)
        text, closed = self.exchange(head + b"x" * 1024)
        self.assertEqual(self.statuses(text), [413])
        self.assertTrue(closed)

    def test_bad_content_length_is_a_400_and_closes(self):
        head = b"POST /v1/ingest HTTP/1.1\r\nHost: t\r\nAuthorization: Bearer " + self.dev_token.encode()
        text, closed = self.exchange(head + b"\r\nContent-Length: abc\r\n\r\n{}", self.GET_HEALTH)
        self.assertEqual(self.statuses(text), [400])
        self.assertTrue(closed)

    def test_chunked_body_is_refused_and_closes(self):
        head = b"POST /v1/ingest HTTP/1.1\r\nHost: t\r\nAuthorization: Bearer " + self.dev_token.encode()
        text, closed = self.exchange(head + b"\r\nTransfer-Encoding: chunked\r\n\r\n2\r\n{}\r\n0\r\n\r\n")
        self.assertEqual(self.statuses(text), [400])
        self.assertTrue(closed)

    def test_bad_json_once_read_keeps_the_connection_alive(self):
        text, closed = self.exchange(self.post("/v1/ingest", b"{not json", self.dev_token), self.GET_HEALTH)
        self.assertEqual(self.statuses(text), [400, 200])
        self.assertFalse(closed)

    def test_valid_requests_share_one_connection(self):
        body = json.dumps({"schema": 1, "batch": "seg-1.jsonl", "events": []}).encode()
        text, closed = self.exchange(self.post("/v1/ingest", body, self.dev_token), self.GET_HEALTH,
                                     self.post("/v1/ingest", body), self.GET_HEALTH)
        self.assertEqual(self.statuses(text), [200, 200, 401])  # the 401 closes before the last request
        self.assertTrue(closed)
        self.assertNotIn("501", text)


def _pb_varint(n):
    out = b""
    while True:
        b, n = n & 0x7F, n >> 7
        out += bytes([b | (0x80 if n else 0)])
        if not n:
            return out


def pb(num, value):
    """Minimal protobuf encoder for tests: int -> varint, bytes/str -> length-delimited."""
    if isinstance(value, int):
        return _pb_varint(num << 3) + _pb_varint(value)
    if isinstance(value, str):
        value = value.encode()
    return _pb_varint(num << 3 | 2) + _pb_varint(len(value)) + value


def fake_tombstone(abort="Assertion failed: false at logging.cpp:44 (pid 1234)"):
    frame = lambda pc, fn, lib: pb(1, pc) + pb(4, fn) + pb(5, 12) + pb(6, lib) + pb(8, "abcd1234")  # noqa: E731
    lib = "/data/app/~~x/app.organicmaps.debug-1/lib/arm64/libvolt.so"
    thread = pb(1, 77) + pb(2, "GLThread 12") + pb(4, frame(0x1000, "abort", "/apex/libc.so")) \
        + pb(4, frame(0x2000, "AndroidLogMessage", lib)) + pb(4, frame(0x3000, "dp::vulkan::Check", lib))
    log = pb(2, pb(1, "12-17 17:11:02.123") + pb(4, 6) + pb(5, "OMcore") + pb(6, "vkQueueSubmit VK_ERROR_DEVICE_LOST"))
    return (pb(1, 1) + pb(2, "samsung/S26/fp") + pb(4, "2026-12-17 17:11:02") + pb(6, 77)
            + pb(10, pb(1, 6) + pb(2, "SIGABRT") + pb(4, "SI_TKILL")) + pb(14, abort)
            + pb(16, pb(1, 77) + pb(2, thread)) + pb(18, pb(1, "main") + log))


class TripsAndCrashReportsTest(ServerBase):
    def rec(self, sid, i, t, typ, f):
        return {"id": "%s:%d" % (sid, i), "sid": sid, "seq": i, "t": t, "type": typ, "f": f}

    def real_trip(self, sid, end_reason="arrived", charge=True):
        t0 = now_ms() - 3_600_000
        r = [self.rec(sid, 1, t0, "session_start", {"app_version": "a4", "usable_kwh": 46.3, "engine_version": "energy-2.0"}),
             self.rec(sid, 2, t0 + 10, "trip_start", {"trip": sid + "-t", "soc_start_pct": 80.0, "usable_kwh": 46.3}),
             self.rec(sid, 3, t0 + 20, "energy_prediction", {"trip": sid + "-t", "reason": "initial",
                                                              "soc_arrival_pct": None if charge else 40.0,
                                                              "soc_arrival_prudent_pct": 15.0, "charge_stops": 1 if charge else 0}),
             self.rec(sid, 4, t0 + 30, "energy_contrib", {"trip": sid + "-t", "reason": "initial", "predicted_wh": 30000.0})]
        levels = [80, 60, 40, 20, 30, 45, 60, 45, 25] if charge else [80, 60, 45, 38]
        for k, lv in enumerate(levels):
            r.append(self.rec(sid, 10 + k, t0 + 60_000 * (k + 1), "vehicle", {"soc_pct": float(lv), "source": "OBD2"}))
        r.append(self.rec(sid, 30, t0 + 60_000 * 20, "trip_end", {"trip": sid + "-t", "soc_end_pct": float(levels[-1]),
                                                                  "reason": end_reason, "distance_m": 300000.0,
                                                                  "duration_ms": 3 * 3_600_000}))
        return r

    def test_synthetic_sessions_are_hidden_by_default(self):
        self.ingest(demo_data.session_records(sid="syn", n=5))
        self.assertEqual(self.call("GET", "/v1/trips", self.reader, data_class=None)[1], [])
        st = self.call("GET", "/v1/stats", self.reader, data_class=None)[1]
        self.assertEqual((st["sessions"], st["sessions_by_class"]), (0, {"synthetic": 1}))
        self.assertIn("synthetic", self.call("GET", "/v1/report.md?data=synthetic", self.reader, data_class=None)[1])

    def test_trip_with_charges_gets_an_energy_error_not_an_arrival_error(self):
        self.ingest(self.real_trip("ch"))
        t = self.call("GET", "/v1/trips", self.reader, data_class=None)[1][0]
        self.assertEqual((t["charges"], t["charged_pct"], t["with_charges"]), (1, 40.0, True))
        self.assertIsNone(t["error_pts"])
        self.assertEqual(t["used_pct"], 95.0)                     # 80 + 40 - 25
        self.assertEqual(t["pred_energy_pct"], round(30000 / 46300 * 100, 2))
        self.assertEqual(t["error_energy_pts"], round(95.0 - 30000 / 46300 * 100, 2))
        d = self.call("GET", "/v1/trips/ch-t", self.reader, data_class=None)[1]
        self.assertEqual(len(d["charges"]), 1)
        self.assertEqual(d["predictions"][0]["charge_stops"], 1)

    def test_interrupted_trip_is_never_compared_with_the_full_forecast(self):
        self.ingest(self.real_trip("cut", end_reason="stopped", charge=False))
        t = self.call("GET", "/v1/trips", self.reader, data_class=None)[1][0]
        self.assertFalse(t["complete"])
        self.assertIsNone(t["error_pts"])
        self.assertIsNone(t["error_energy_pts"])
        self.ingest(self.real_trip("ok", charge=False))
        t = [x for x in self.call("GET", "/v1/trips", self.reader, data_class=None)[1] if x["trip"] == "ok-t"][0]
        self.assertEqual(t["error_pts"], 2.0)                      # forecast 40 %, arrived 38 %
        for path in ("error-trend", "conditions", "trip-types", "memory", "android-auto", "telemetry-cost", "crash-groups"):
            self.assertEqual(self.call("GET", "/v1/analysis/" + path, self.reader)[0], 200, path)

    def crash_body(self, rid, abort=None):
        raw = fake_tombstone(abort) if abort else fake_tombstone()
        return {"schema": 1, "reports": [{
            "id": rid, "sid": None, "exit_ms": now_ms() - 1000, "kind": "CRASH_NATIVE", "app_version": "2026.12.17-128",
            "version_code": 30505189, "commit": "39e88c3f",
            "exit_text": "VoltNav process exit\nreason: CRASH_NATIVE (5)\nstatus: 6\n",
            "native_log": "W OMcore: surface lost\n", "app_breadcrumbs": "pid: 1234\ngraphics: vulkan\n",
            "tombstone_gz_b64": base64.b64encode(gzip.compress(raw)).decode()}]}, raw

    def test_native_crash_report_is_stored_parsed_and_grouped(self):
        body, raw = self.crash_body("exit-20261217-171102-CRASH_NATIVE")
        s, r = self.call("POST", "/v1/crash-reports", self.dev_token, body, gz=True)
        self.assertEqual((s, r["accepted"]), (200, 1))
        self.assertEqual(self.call("POST", "/v1/crash-reports", self.dev_token, body)[1]["duplicates"], 1)
        self.assertEqual(self.call("POST", "/v1/crash-reports", self.reader, body)[0], 403)
        lst = self.call("GET", "/v1/crash-reports", self.reader)[1]
        self.assertEqual(len(lst), 1)
        self.assertIn("logging.cpp:44", lst[0]["abort_message"])
        base = "/v1/crash-reports/%s/%s" % (self.dev, lst[0]["id"])
        text = self.call("GET", base + "/text", self.reader)[1]
        for needle in ("SIGABRT", "AndroidLogMessage", "BuildId: abcd1234", "VK_ERROR_DEVICE_LOST", "reason: CRASH_NATIVE",
                       "surface lost", "graphics: vulkan", "libvolt.so abcd1234"):
            self.assertIn(needle, text)
        req = urllib.request.Request(self.base + base + "/tombstone.pb", headers={"Authorization": "Bearer " + self.reader})
        with urllib.request.urlopen(req, timeout=10) as resp:
            self.assertEqual(resp.read(), raw)
        body2, _ = self.crash_body("exit-20261217-190000-CRASH_NATIVE", abort="Assertion failed: false at logging.cpp:44 (pid 999)")
        self.call("POST", "/v1/crash-reports", self.dev_token, body2)
        groups = self.call("GET", "/v1/analysis/crash-groups", self.reader)[1]
        self.assertEqual([g["reports"] for g in groups], [2])     # numbers in the abort message do not split groups

    def test_bad_crash_reports_are_rejected(self):
        body, _ = self.crash_body("../../etc/passwd")
        self.assertEqual(self.call("POST", "/v1/crash-reports", self.dev_token, body)[1]["rejected"], 1)
        body, _ = self.crash_body("exit-20261217-171102-CRASH_NATIVE")
        body["reports"][0]["tombstone_gz_b64"] = "not base64!"
        self.assertEqual(self.call("POST", "/v1/crash-reports", self.dev_token, body)[1]["rejected"], 1)


class ConsentTableTest(ServerBase):
    def test_whatever_is_chosen_a_field_needs_its_own_level(self):
        fields = {k: 1 for k in [*store.FIELD_LEVEL, *store.SHARED, "a_new_field"]}
        names = ("tech", "nav", "energy", "trace")
        for bits in range(16):
            chosen = [n for i, n in enumerate(names) if bits >> i & 1]
            for etype in ("session_start", "trip_start", "gps"):
                want = {k for k, lv in store.FIELD_LEVEL.items() if lv in chosen} | store.SHARED
                got = store.keep_consented(etype, fields, chosen)
                self.assertEqual(want if set(store.TYPE_LEVELS[etype]) & set(chosen) else None, got and set(got), (etype, chosen))

    def test_traces_alone_hold_neither_speed_nor_altitude(self):
        cid, _ = self.store.add_client("phone", "device", made_by="x")
        self.store.set_consents(cid, {"levels": ["trace", "energy"], "t": 1, "text_version": 2})
        fix = {"lat": 49.12345, "lon": 2.12345, "speed_mps": 20.5, "alt_m": 80.0, "accel_mps2": 0.1, "nav": True}

        def send(seq):
            e = {"id": "s:%d" % seq, "sid": "s", "seq": seq, "t": store.now_ms(), "type": "gps", "f": fix}
            self.assertEqual(1, self.store.ingest(cid, {"schema": 1, "events": [e]})["accepted"])

        send(1)
        self.store.set_consents(cid, {"levels": ["trace"], "t": 2, "text_version": 2, "erase": True})
        send(2)
        for r in self.store.db().execute("SELECT f FROM events"):
            self.assertEqual({"lat", "lon", "nav"}, set(json.loads(r["f"])))


class TombstoneTest(unittest.TestCase):
    def test_truncated_file_is_read_as_far_as_it_goes(self):
        raw = fake_tombstone()
        full = tombstone.parse(raw)
        self.assertFalse(full["truncated"])
        self.assertEqual(full["crashing_thread"]["frames"][1]["function_name"], "AndroidLogMessage")
        cut = tombstone.parse(raw[:-10])
        self.assertTrue(cut["truncated"])
        self.assertEqual(cut["signal"]["name"], "SIGABRT")
        self.assertEqual(tombstone.parse(b"\xff\xff\xff")["threads_total"], 0)


class PublicExposureTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = Store(os.path.join(self.tmp.name, "t.db"), retention_days=30)
        self.limiter = Limiter(per_min=5, max_failures=3)
        api = Api(self.store, admin_http=False)
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(api, self.limiter, trust_proxy=True))
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()
        self.base = "http://127.0.0.1:%d" % self.httpd.server_address[1]
        _, self.admin = self.store.add_client("guillaume", "admin")
        _, self.dev = self.store.add_client("S26", "device")

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
        self.tmp.cleanup()

    def status(self, method, path, token=None, ip="203.0.113.1"):
        headers = {"X-Forwarded-For": "1.2.3.4, " + ip}
        if token:
            headers["Authorization"] = "Bearer " + token
        req = urllib.request.Request(self.base + path, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=10) as r:
                return r.status
        except urllib.error.HTTPError as e:
            return e.code

    def test_admin_deletions_are_refused_over_http_but_device_self_deletion_works(self):
        self.assertEqual(self.status("DELETE", "/v1/sessions/abc", self.admin), 403)
        self.assertEqual(self.status("DELETE", "/v1/devices/x/data", self.admin), 403)
        self.assertEqual(self.status("DELETE", "/v1/me/data", self.dev), 200)

    def test_rate_limit_is_per_proxy_reported_address(self):
        codes = [self.status("GET", "/v1/me", self.admin) for _ in range(7)]
        self.assertEqual(codes[:5], [200] * 5)
        self.assertEqual(codes[5:], [429, 429])
        self.assertEqual(self.status("GET", "/v1/me", self.admin, ip="203.0.113.2"), 200)
        self.assertEqual(self.status("GET", "/healthz"), 200)

    def test_repeated_bad_tokens_ban_the_address(self):
        for _ in range(3):
            self.assertEqual(self.status("GET", "/v1/me", "vt_wrong", ip="198.51.100.7"), 401)
        self.assertEqual(self.status("GET", "/v1/me", self.admin, ip="198.51.100.7"), 429)


class LimiterTest(unittest.TestCase):
    def test_budget_refills_over_time_and_ban_expires(self):
        now = [0.0]
        lim = Limiter(per_min=60, max_failures=2, clock=lambda: now[0])
        self.assertTrue(all(lim.allow("a") for _ in range(60)))
        self.assertFalse(lim.allow("a"))
        now[0] += 1.0
        self.assertTrue(lim.allow("a"))
        lim.failed_auth("b")
        lim.failed_auth("b")
        self.assertFalse(lim.allow("b"))
        now[0] += Limiter.BAN_S + 1
        self.assertTrue(lim.allow("b"))


class AnalysisTest(unittest.TestCase):
    def test_integration_skips_holes_without_extrapolating(self):
        # 10 kW for 10 s, a 60 s hole, then -5 kW (regen) for 10 s
        s = [(0, 10), (5000, 10), (10000, 10), (70000, -5), (75000, -5), (80000, -5)]
        r = analysis.integrate_power(s)
        self.assertAlmostEqual(r["kwh_used"], 10 * 10 / 3600, places=4)
        self.assertAlmostEqual(r["kwh_regen"], 5 * 10 / 3600, places=4)
        self.assertEqual((r["covered_s"], r["holes_s"]), (20, 60))

    def test_power_from_obd_voltage_and_current_pairs_only_when_synchronised(self):
        evs = [{"t": 0, "type": "obd_sample", "f": {"signal": "HV_VOLTAGE", "value": 400}},
               {"t": 500, "type": "obd_sample", "f": {"signal": "HV_CURRENT", "value": 25}},
               {"t": 10000, "type": "obd_sample", "f": {"signal": "HV_VOLTAGE", "value": 400}},
               {"t": 15000, "type": "obd_sample", "f": {"signal": "HV_CURRENT", "value": 25}}]
        self.assertEqual(analysis.power_samples(evs), [(500, 10.0)])

    def test_unknown_current_sign_is_never_integrated(self):
        # The app sends raw_power_kw while the current sign is unknown: no power, even from the raw obd_sample pairs.
        evs = [{"t": 0, "type": "obd_sample", "f": {"signal": "PACK_VOLTAGE", "value": 391}},
               {"t": 40, "type": "obd_sample", "f": {"signal": "PACK_CURRENT", "value": 0.8}},
               {"t": 40, "type": "energy_sample", "f": {"raw_power_kw": 0.31, "current_sign": "UNKNOWN"}}]
        self.assertEqual(analysis.power_samples(evs), [])


class RequestLogTest(ServerBase):
    def test_no_identifier_in_the_request_log(self):
        log = io.StringIO()
        with contextlib.redirect_stderr(log):
            self.call("GET", "/v1/trips/trip-0123456789", self.reader)
            self.call("DELETE", "/v1/devices/%s/data" % self.dev, self.admin)
            self.call("GET", "/v1/me", self.dev_token)
        text = log.getvalue()
        self.assertIn("GET /v1/trips\n", text)
        self.assertIn("DELETE /v1/devices\n", text)
        self.assertNotIn("0123456789", text)
        self.assertNotIn(self.dev, text)


if __name__ == "__main__":
    unittest.main()
