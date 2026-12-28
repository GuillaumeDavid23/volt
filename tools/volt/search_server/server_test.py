"""Tests of the search prototype on a tiny address pack. Run: python3 -m unittest server_test.py"""
import io
import json
import os
import sqlite3
import struct
import sys
import tempfile
import threading
import time
import unittest
import unittest.mock
import urllib.request
from contextlib import redirect_stderr
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import server  # noqa: E402


def make_pack(path):
    db = sqlite3.connect(path)
    db.executescript("""
      CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
      CREATE TABLE street(id INTEGER PRIMARY KEY, voie TEXT, name TEXT, lieu_dit TEXT, city TEXT, old_city TEXT,
                          insee TEXT, postcode TEXT, lat INTEGER, lon INTEGER, numbers INTEGER, nums BLOB);
      CREATE TABLE rep(id INTEGER PRIMARY KEY, rep TEXT);
      CREATE VIRTUAL TABLE fts USING fts5(names, city, content='', prefix='2 3',
                                          tokenize='unicode61 remove_diacritics 2');
      INSERT INTO meta VALUES ('schema', '1'), ('kind', '"addresses"'), ('region', '"FR-80"'),
                              ('source_date', '"2026-12-18"');
      INSERT INTO fts(rowid, names, city) VALUES (1, 'chaussee saint pierre', 'amiens 80000');
    """)
    nums = struct.pack("<IHBii", 56, 0, 1, 49902674, 2303640)
    db.execute("INSERT INTO street VALUES (1, 'v', 'Chaussée Saint-Pierre', NULL, 'Amiens', NULL, '80021', '80000',"
               " 49902674, 2303640, 1, ?)", (nums,))
    db.commit()
    db.close()


class ServerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = tempfile.TemporaryDirectory()
        path = os.path.join(cls.dir.name, "addresses-FR-80.sqlite")
        make_pack(path)
        cls.log = io.StringIO()
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.make_handler(server.BanPackProvider([path])))
        cls.url = f"http://127.0.0.1:{cls.httpd.server_address[1]}"
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.dir.cleanup()

    def post(self, body):
        req = urllib.request.Request(self.url + "/v1/search", data=json.dumps(body).encode(), method="POST")
        with redirect_stderr(self.log):
            try:
                with urllib.request.urlopen(req) as r:
                    return r.status, json.load(r)
            except urllib.error.HTTPError as e:
                return e.code, json.load(e)

    def test_finds_the_address_with_its_batch_date(self):
        status, body = self.post({"q": "56 chaussee st pierre amiens", "lat": 49.9, "lon": 2.3})
        self.assertEqual(200, status)
        first = body["results"][0]
        self.assertEqual("56 Chaussée Saint-Pierre", first["name"])
        self.assertTrue(first["exact"])
        self.assertEqual("2026-12-18", first["source_date"])

    def test_bad_requests_and_short_queries(self):
        self.assertEqual(400, self.post({"lat": 1})[0])
        self.assertEqual([], self.post({"q": "ab"})[1]["results"])

    def test_the_query_is_never_logged(self):
        self.post({"q": "56 chaussee saint pierre amiens secret", "lat": 49.9, "lon": 2.3})
        self.assertNotIn("secret", self.log.getvalue())
        self.assertNotIn("49.9", self.log.getvalue())
        self.assertIn("POST /v1/search 200", self.log.getvalue())


class IgnProviderTest(unittest.TestCase):
    def test_the_ign_gets_the_text_alone_and_answers_are_ranked_near_the_zone(self):
        answer = {"results": [
            {"fulltext": "Rue de Paris, 75001 Paris", "x": 2.34, "y": 48.86, "country": "StreetAddress",
             "kind": "street"},
            {"fulltext": "Rue de Paris, 38200 Vienne", "x": 4.87, "y": 45.52, "country": "StreetAddress",
             "kind": "street"},
        ]}
        seen = []

        def fake(url, timeout):
            seen.append(url)
            return io.BytesIO(json.dumps(answer).encode())

        with unittest.mock.patch.object(server.urllib.request, "urlopen", fake):
            out = server.IgnProvider().search("rue de paris", (45.5, 4.9), 5)
        self.assertNotIn("lonlat", seen[0])
        self.assertNotIn("45.5", seen[0])
        self.assertEqual(out[0]["address"], "38200 Vienne")

    def test_a_slow_ign_answers_504_within_the_budget(self):
        def slow(url, timeout):
            self.assertLessEqual(timeout, server.IGN_BUDGET_S)
            raise server.urllib.error.URLError(TimeoutError("timed out"))

        with unittest.mock.patch.object(server.urllib.request, "urlopen", slow):
            with self.assertRaises(server.ProviderSlow):
                server.IgnProvider().search("rue de paris", None, 5)

    def test_an_ign_answer_after_the_budget_is_dropped(self):
        clock = iter([0.0, server.IGN_BUDGET_S + 0.1])

        def fake(url, timeout):
            return io.BytesIO(b'{"results": []}')

        with unittest.mock.patch.object(server.urllib.request, "urlopen", fake), \
                unittest.mock.patch.object(server.time, "monotonic", lambda: next(clock)):
            with self.assertRaises(server.ProviderSlow):
                server.IgnProvider().search("rue de paris", None, 5)


class FakeClock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now


class LimitsTest(unittest.TestCase):
    def test_one_client_gets_its_burst_then_its_rate(self):
        clock = FakeClock()
        limits = server.Limits(upstream_rate=100, client_rate=1, client_burst=3, clock=clock)
        self.assertEqual([True, True, True, False], [limits.allow("192.0.2.1") for _ in range(4)])
        self.assertTrue(limits.allow("192.0.2.2"))
        clock.now += 1.0
        self.assertTrue(limits.allow("192.0.2.1"))
        self.assertFalse(limits.allow("192.0.2.1"))

    def test_all_clients_together_send_at_most_eight_a_second_to_the_ign(self):
        clock = FakeClock()
        limits = server.Limits(clock=clock)
        sent = sum(limits.allow(f"198.51.100.{i}") for i in range(50))
        self.assertEqual(8, sent)
        clock.now += 0.5
        self.assertEqual(0, sum(limits.allow(f"203.0.113.{i}") for i in range(50)))
        clock.now += 0.5
        self.assertEqual(8, sum(limits.allow(f"192.0.2.{i}") for i in range(50)))

    def test_never_more_than_eight_in_any_second_even_spread_out(self):
        clock = FakeClock()
        limits = server.Limits(client_burst=1000, clock=clock)
        sent = []
        for step in range(130):  # 1.3 s, one try every 10 ms
            if limits.allow(f"198.51.100.{step % 200}"):
                sent.append(clock.now)
            clock.now += 0.01
        self.assertLessEqual(len(sent), 16)
        for i, t in enumerate(sent):
            self.assertLessEqual(sum(1 for u in sent[i:] if u - t < 1.0), 8)

    def test_a_client_over_its_limit_does_not_spend_the_shared_budget(self):
        clock = FakeClock()
        limits = server.Limits(clock=clock)
        for _ in range(100):
            limits.allow("192.0.2.7")
        self.assertEqual(8 - server.PER_CLIENT_BURST, sum(limits.allow(f"198.51.100.{i}") for i in range(50)))

    def test_a_fingerprint_goes_within_a_minute_of_the_last_request(self):
        clock = FakeClock()
        limits = server.Limits(clock=clock)
        limits.allow("192.0.2.5")
        clock.now += 20
        limits.allow("192.0.2.6")
        self.assertEqual(2, len(limits.clients))
        clock.now += server.CLIENT_TTL_S
        limits.allow("192.0.2.6")
        self.assertEqual(1, len(limits.clients))

    def test_fingerprints_expire_with_no_new_request(self):
        clock = FakeClock()
        limits = server.Limits(clock=clock)
        limits.allow("192.0.2.5")
        clock.now += server.CLIENT_TTL_S
        limits.expire()
        self.assertEqual({}, limits.clients)

    def test_the_server_loop_expires_fingerprints_by_itself(self):
        clock = FakeClock()
        limits = server.Limits(clock=clock)
        limits.allow("192.0.2.8")
        provider = unittest.mock.Mock()
        provider.name = "fake"
        httpd = server.RelayServer(("127.0.0.1", 0), provider, limits)
        threading.Thread(target=httpd.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True).start()
        clock.now += server.CLIENT_TTL_S
        deadline = time.monotonic() + 2
        while limits.clients and time.monotonic() < deadline:
            time.sleep(0.05)
        httpd.shutdown()
        httpd.server_close()
        self.assertEqual({}, limits.clients)

    def test_no_address_is_kept(self):
        limits = server.Limits()
        limits.allow("192.0.2.99")
        self.assertNotIn(b"192.0.2.99", b"".join(limits.clients))

    def test_the_forwarded_address_is_the_one_caddy_saw(self):
        handler = unittest.mock.Mock()
        handler.headers = {"X-Forwarded-For": "10.0.0.1, 192.0.2.5"}
        handler.client_address = ("127.0.0.1", 1)
        self.assertEqual("192.0.2.5", server.client_address(handler))
        handler.headers = {}
        self.assertEqual("127.0.0.1", server.client_address(handler))


class LimitedServerTest(unittest.TestCase):
    def test_over_the_limit_the_answer_is_429_and_nothing_reaches_the_provider(self):
        provider = unittest.mock.Mock()
        provider.name = "fake"
        provider.search.return_value = []
        limits = server.Limits(upstream_rate=100, client_rate=0.001, client_burst=2)
        httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.make_handler(provider, limits))
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        url = f"http://127.0.0.1:{httpd.server_address[1]}/v1/search"
        statuses = []
        with redirect_stderr(io.StringIO()) as log:
            for _ in range(3):
                req = urllib.request.Request(url, data=b'{"q": "rue secrete"}', method="POST",
                                             headers={"X-Forwarded-For": "192.0.2.44"})
                try:
                    with urllib.request.urlopen(req) as r:
                        statuses.append(r.status)
                except urllib.error.HTTPError as e:
                    statuses.append(e.code)
                    self.assertEqual("1", e.headers["Retry-After"])
        httpd.shutdown()
        httpd.server_close()
        self.assertEqual([200, 200, 429], statuses)
        self.assertEqual(2, provider.search.call_count)
        self.assertNotIn("192.0.2.44", log.getvalue())
        self.assertNotIn("secrete", log.getvalue())


if __name__ == "__main__":
    unittest.main()
