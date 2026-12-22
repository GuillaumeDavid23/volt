#!/usr/bin/env python3
"""Tests of catalog_countries.py and pc/serve_maps.py (standard library; blake3 replaced by a fake hash)."""

import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "pc"))
import catalog_countries as cc  # noqa: E402
import serve_maps  # noqa: E402

BASE = {"v": 261110, "id": "Countries", "g": [
    {"id": "France", "g": [{"id": "France_A", "s": 10, "h": "omA"}, {"id": "France_B", "s": 20, "h": "omB"}]},
    {"id": "Spain_Castile and Leon", "s": 30, "h": "omS"},
    {"id": "World", "s": 40, "h": "omW"}]}


def fake_hash(path):
    return "h" + str(os.path.getsize(path))


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class CatalogTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        with open(os.path.join(self.dir, "France_A.mwm"), "wb") as f:
            f.write(b"x" * 1234)

    def test_replaces_only_staged_regions(self):
        out, fb, problems = cc.build(json.loads(json.dumps(BASE)), self.dir, 261220, fake_hash)
        self.assertEqual(problems, [])
        self.assertEqual(out["v"], 261220)
        leaves = {leaf["id"]: leaf for leaf in cc.leaves(out)}
        self.assertEqual((leaves["France_A"]["s"], leaves["France_A"]["h"]), (1234, "h1234"))
        self.assertEqual(leaves["France_B"]["h"], "omB")
        self.assertEqual(fb["fallback_version"], 261110)
        self.assertEqual(sorted(fb["files"]), ["France_B.mwm", "Spain_Castile and Leon.mwm", "World.mwm"])

    def test_only_served_drops_the_regions_we_do_not_host(self):
        for w in ("World", "WorldCoasts"):
            with open(os.path.join(self.dir, w + ".mwm"), "wb") as f:
                f.write(b"w" * 7)
        base = json.loads(json.dumps(BASE))
        base["g"].append({"id": "WorldCoasts", "s": 50, "h": "omC"})
        out, fb, problems = cc.build(base, self.dir, 261223, fake_hash, only_served=True)
        self.assertEqual(problems, [])
        self.assertEqual(out["v"], 261223)
        self.assertEqual(sorted(leaf["id"] for leaf in cc.leaves(out)), ["France_A", "World", "WorldCoasts"])
        self.assertEqual([g["id"] for g in out["g"]], ["France", "World", "WorldCoasts"])
        self.assertEqual((fb["files"], fb["fallback_url"], fb["removed"]), ([], None, 2))
        self.assertNotIn("omW", json.dumps(out))

    def test_only_served_needs_our_world(self):
        _, _, problems = cc.build(json.loads(json.dumps(BASE)), self.dir, 261223, fake_hash, only_served=True)
        self.assertIn("World.mwm: required with --only_served", " ".join(problems))

    def test_refuses_unknown_region_old_version_and_changed_file(self):
        open(os.path.join(self.dir, "Nowhere.mwm"), "wb").close()
        with open(os.path.join(self.dir, "countries.json"), "w") as f:
            json.dump({"v": 261220, "id": "Countries", "g": [{"id": "France_A", "s": 1234, "h": "other"}]}, f)
        _, _, problems = cc.build(json.loads(json.dumps(BASE)), self.dir, 261110, fake_hash)
        text = " ".join(problems)
        self.assertIn("not newer", text)
        self.assertIn("Nowhere.mwm: no such region", text)
        self.assertIn("France_A.mwm: differs from the generator", text)


class MirrorTest(unittest.TestCase):
    def test_mirror_and_rollback_without_regions(self):
        empty = tempfile.mkdtemp()
        for version in (261110, 261223):
            out, fb, problems = cc.build(json.loads(json.dumps(BASE)), empty, version, fake_hash)
            self.assertEqual(problems, [])
            self.assertEqual((out["v"], fb["served"], len(fb["files"])), (version, 0, 4))
        self.assertTrue(cc.build(json.loads(json.dumps(BASE)), empty, 261109, fake_hash)[2])


class ServerTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        with open(os.path.join(self.dir, "France_A.mwm"), "wb") as f:
            f.write(bytes(range(256)) * 4)
        out, fb, _ = cc.build(json.loads(json.dumps(BASE)), self.dir, 261220, fake_hash)
        json.dump(out, open(os.path.join(self.dir, "countries.json"), "w"))
        json.dump(fb, open(os.path.join(self.dir, "fallback.json"), "w"))
        self.srv = serve_maps.make_server({261220: self.dir}, "127.0.0.1", 0, "http://10.0.2.2:8080/", "u:p")
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()
        self.base = f"http://127.0.0.1:{self.srv.server_address[1]}"

    def tearDown(self):
        self.srv.shutdown()

    def get(self, path, rng=None, auth=True):
        req = urllib.request.Request(self.base + path)
        if auth:
            req.add_header("Authorization", "Basic dTpw")
        if rng:
            req.add_header("Range", rng)
        try:
            with urllib.request.build_opener(NoRedirect).open(req) as r:
                return r.status, r.headers, r.read()
        except urllib.error.HTTPError as e:
            return e.code, e.headers, b""

    def test_range_redirect_and_auth(self):
        self.assertEqual(self.get("/data_version.json", auth=False)[0], 401)
        self.assertEqual(json.loads(self.get("/data_version.json")[2]), [{"0": 261220}])
        code, headers, body = self.get("/maps/261220/France_A.mwm", "bytes=256-511")
        self.assertEqual((code, headers["Content-Range"], body), (206, "bytes 256-511/1024", bytes(range(256))))
        code, headers, _ = self.get("/maps/261220/Spain_Castile%20and%20Leon.mwm")
        self.assertEqual(code, 302)
        self.assertEqual(headers["Location"], "https://cdn.organicmaps.app/maps/261110/Spain_Castile%20and%20Leon.mwm")
        self.assertEqual(self.get("/maps/261220/Nowhere.mwm")[0], 404)
        self.assertEqual(self.get("/maps/261220/fallback.json")[0], 404)
        self.assertEqual(self.get("/maps/261110/France_A.mwm")[0], 404)


if __name__ == "__main__":
    unittest.main()
