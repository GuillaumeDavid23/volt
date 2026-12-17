"""Tests of the telemetry server: python3 -m unittest discover -s tools/volt/telemetry (no dependency)."""

import gzip
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import analysis  # noqa: E402
import demo_data  # noqa: E402
from server import Api, Limiter, make_handler  # noqa: E402
from store import DAY_MS, Store, now_ms  # noqa: E402


class ServerTest(unittest.TestCase):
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

    def call(self, method, path, token=None, body=None, gz=False):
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

    def test_body_limit(self):
        recs = [{"id": "z:%d" % i, "sid": "z", "t": now_ms(), "type": "gps", "f": {}} for i in range(5001)]
        self.assertEqual(self.ingest(recs)[0], 400)

    def test_openapi_and_schema_are_served(self):
        self.assertEqual(self.call("GET", "/v1/openapi.json", self.reader)[1]["openapi"], "3.1.0")
        self.assertIn("energy_prediction", self.call("GET", "/v1/schema", self.reader)[1]["types"])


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


if __name__ == "__main__":
    unittest.main()
