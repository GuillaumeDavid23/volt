"""Tests of the search prototype on a tiny address pack. Run: python3 -m unittest server_test.py"""
import io
import json
import os
import sqlite3
import struct
import sys
import tempfile
import threading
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


if __name__ == "__main__":
    unittest.main()
