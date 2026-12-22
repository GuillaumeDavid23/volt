#!/usr/bin/env python3
"""PC signs, VPS verifies: python3 -m unittest tools/volt/maps_pipeline/vps/voltmaps_vps_test.py

Uses real Ed25519 keys (openssl), real files and the real atomic switch."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.dirname(HERE))
import voltmaps  # noqa: E402
import voltmaps_vps  # noqa: E402


class SignedDistributionTest(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.key = os.path.join(self.d, "release.key")
        self.pub = os.path.join(self.d, "release.pub")
        subprocess.check_call(["openssl", "genpkey", "-algorithm", "ed25519", "-out", self.key])
        subprocess.check_call(["openssl", "pkey", "-in", self.key, "-pubout", "-out", self.pub])
        self.root = os.path.join(self.d, "publish")
        self.srv = voltmaps_vps.Server(self.root, self.pub, keep=2)

    def tearDown(self):
        shutil.rmtree(self.d)

    def upload(self, version, content=b"mwm", key=None):
        """What the PC does: sign the staged release, rsync it to releases/<v>.partial."""
        st = os.path.join(self.d, "staging", version)
        os.makedirs(st)
        with open(os.path.join(st, "France_Picardy_Somme.mwm"), "wb") as f:
            f.write(content + version.encode())
        with open(os.path.join(st, "countries.json"), "w") as f:
            f.write("{}")
        self.assertTrue(voltmaps.write_signed_manifest(st, version, key or self.key))
        shutil.copytree(st, os.path.join(self.root, "releases", version + ".partial"))
        return os.path.join(self.root, "releases", version + ".partial")

    def test_activate_switch_prune(self):
        for v in ["261101", "261201", "261218"]:
            self.upload(v)
            self.assertEqual(self.srv.activate(v), 0)
            self.assertEqual(self.srv.current(), v)
        self.assertEqual(sorted(os.listdir(os.path.join(self.root, "releases"))), ["261201", "261218"])
        self.assertEqual(self.srv.verify(None), 0)
        with open(os.path.join(self.root, "data_version.json")) as f:
            self.assertEqual(json.load(f), [{"0": 261218}])

    def test_deposit_serves_files_without_switching(self):
        self.upload("261220")
        self.assertEqual(self.srv.activate("261220"), 0)
        self.upload("261223")
        self.assertEqual(self.srv.deposit("261223"), 0)
        self.assertEqual(self.srv.current(), "261220")
        self.assertTrue(os.path.isdir(os.path.join(self.root, "releases", "261223")))
        with open(os.path.join(self.root, "data_version.json")) as f:
            self.assertEqual(json.load(f), [{"0": 261220}])
        self.assertEqual(self.srv.rollback(), 5)  # never towards the deposited version
        self.srv.prune()
        self.assertTrue(os.path.isdir(os.path.join(self.root, "releases", "261223")))
        part = self.upload("261224")
        with open(os.path.join(part, "France_Picardy_Somme.mwm"), "ab") as f:
            f.write(b"x")
        self.assertEqual(self.srv.deposit("261224"), 3)

    def test_altered_file_is_refused_and_previous_kept(self):
        self.upload("261201")
        self.srv.activate("261201")
        part = self.upload("261218")
        with open(os.path.join(part, "France_Picardy_Somme.mwm"), "ab") as f:
            f.write(b"corrupted in transit")
        self.assertEqual(self.srv.activate("261218"), 3)
        self.assertEqual(self.srv.current(), "261201")

    def test_foreign_key_is_refused(self):
        other = os.path.join(self.d, "other.key")
        subprocess.check_call(["openssl", "genpkey", "-algorithm", "ed25519", "-out", other])
        self.upload("261218", key=other)
        self.assertEqual(self.srv.activate("261218"), 3)
        self.assertIsNone(self.srv.current())

    def test_unlisted_file_is_refused(self):
        part = self.upload("261218")
        with open(os.path.join(part, "extra.mwm"), "w") as f:
            f.write("x")
        self.assertEqual(self.srv.activate("261218"), 3)

    def test_rollback_skips_broken_release(self):
        self.srv.keep = 3
        for v in ["261101", "261201", "261218"]:
            self.upload(v)
            self.srv.activate(v)
        # 261201 got damaged on disk after activation: rollback must skip it.
        with open(os.path.join(self.root, "releases", "261201", "countries.json"), "w") as f:
            f.write("damaged")
        self.assertEqual(self.srv.rollback(), 0)
        self.assertEqual(self.srv.current(), "261101")

    def test_rollback_after_activation(self):
        self.srv.keep = 3
        for v in ["261201", "261218"]:
            self.upload(v)
            self.srv.activate(v)
        self.assertEqual(self.srv.rollback(), 0)
        self.assertEqual(self.srv.current(), "261201")


class PacksAndCatalogTest(unittest.TestCase):
    BASE = "https://volt.hexoria.fr/"

    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.key, self.pub = os.path.join(self.d, "k"), os.path.join(self.d, "k.pub")
        subprocess.check_call(["openssl", "genpkey", "-algorithm", "ed25519", "-out", self.key])
        subprocess.check_call(["openssl", "pkey", "-in", self.key, "-pubout", "-out", self.pub])
        self.root = os.path.join(self.d, "publish")
        self.srv = voltmaps_vps.Server(self.root, self.pub, keep=2, base_url=self.BASE)
        st = os.path.join(self.d, "st", "261220")
        os.makedirs(st)
        for name, body in (("France_Picardy_Somme.mwm", "m"), ("countries.json", "{}"), ("zones.json", "{}")):
            open(os.path.join(st, name), "w").write(body)
        voltmaps.write_signed_manifest(st, "261220", self.key)
        shutil.copytree(st, os.path.join(self.root, "releases", "261220.partial"))
        self.assertEqual(self.srv.activate("261220"), 0)

    def tearDown(self):
        shutil.rmtree(self.d)

    def sign(self, path):
        subprocess.check_call(["openssl", "pkeyutl", "-sign", "-inkey", self.key, "-rawin", "-in", path,
                               "-out", path + ".sig"])

    def publish_packs(self, rid, files):
        """files: {relative path under packs/FR/: content}. Uploads only files not already there."""
        entries = []
        for rel, body in files.items():
            path = os.path.join(self.root, "packs", "FR", rel)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            if not os.path.exists(path):
                open(path, "w").write(body)
            entries.append({"id": rel.split("/")[0] + "/FR-80", "url": f"{self.BASE}packs/FR/{rel}",
                            "size": len(body), "sha256": voltmaps_vps.sha256(path)})
        rel_dir = os.path.join(self.root, "packs", "FR", "releases", rid + ".partial")
        os.makedirs(rel_dir)
        man = os.path.join(rel_dir, "manifest.json")
        json.dump({"schema": 2, "country": "FR", "issued_at": rid, "files": entries}, open(man, "w"))
        self.sign(man)
        return self.srv.packs("FR").activate(rid, "packs FR") or self.srv.prune_pack_files("FR")

    def catalog(self, rid, maps_version="261220", sign=True):
        served = lambda rel: os.path.join(self.root, rel)  # noqa: E731
        cat = {"schema": 2, "maps": {"version": int(maps_version), "countries": {
                   "url": f"{self.BASE}maps/{maps_version}/countries.json",
                   "sha256": voltmaps_vps.sha256(served(f"releases/{maps_version}/countries.json"))}},
               "zones": {"url": f"{self.BASE}zones.json", "sha256": voltmaps_vps.sha256(served("current/zones.json"))},
               "packs": [{"country": "FR", "url": f"{self.BASE}packs/FR/manifest.json",
                          "sha256": voltmaps_vps.sha256(served("packs/FR/current/manifest.json"))}]}
        rel_dir = os.path.join(self.root, "catalog", "releases", rid + ".partial")
        os.makedirs(rel_dir)
        path = os.path.join(rel_dir, "catalog.json")
        json.dump(cat, open(path, "w"))
        if sign:
            self.sign(path)
        return self.srv.catalog().activate(rid, "catalog")

    def test_packs_then_catalog(self):
        self.assertEqual(self.publish_packs("20261220160000", {"addresses/a-FR-80-2026-12-18.sqlite.gz": "a1"}), 0)
        self.assertEqual(self.catalog("20261220160100"), 0)
        self.assertEqual(self.srv.catalog().current(), "20261220160100")
        # New addresses: the old file is kept while a kept manifest lists it (keep=2), then removed.
        self.publish_packs("20261221090000", {"addresses/a-FR-80-2026-12-21.sqlite.gz": "a2"})
        self.publish_packs("20261222090000", {"addresses/a-FR-80-2026-12-21.sqlite.gz": "a2"})
        self.assertFalse(os.path.exists(os.path.join(self.root, "packs/FR/addresses/a-FR-80-2026-12-18.sqlite.gz")))
        self.assertEqual(sorted(os.listdir(os.path.join(self.root, "packs/FR/releases"))),
                         ["20261221090000", "20261222090000"])

    def test_catalog_pointing_to_stale_packs_is_refused(self):
        self.publish_packs("20261220160000", {"addresses/a.sqlite.gz": "a1"})
        rid = "20261220160100"
        path = os.path.join(self.root, "catalog", "releases", rid + ".partial", "catalog.json")
        self.assertEqual(self.catalog(rid), 0)
        self.publish_packs("20261221090000", {"addresses/b.sqlite.gz": "b1"})
        # The catalogue made before the new manifest no longer matches what is served.
        problems = voltmaps_vps.verify_catalog(self.root, os.path.join(self.root, "catalog", "releases", rid),
                                               self.pub, self.BASE)
        self.assertTrue(any("packs FR" in p for p in problems), problems)
        self.assertFalse(os.path.exists(path))  # the partial was renamed on activation

    def test_altered_pack_is_refused(self):
        os.makedirs(os.path.join(self.root, "packs/FR/addresses"))
        open(os.path.join(self.root, "packs/FR/addresses/x.gz"), "w").write("tampered")
        rel_dir = os.path.join(self.root, "packs/FR/releases/20261220160000.partial")
        os.makedirs(rel_dir)
        man = os.path.join(rel_dir, "manifest.json")
        json.dump({"schema": 2, "country": "FR", "files": [{"id": "addresses/FR-80", "url":
                   self.BASE + "packs/FR/addresses/x.gz", "size": 8, "sha256": "0" * 64}]}, open(man, "w"))
        self.sign(man)
        self.assertEqual(self.srv.packs("FR").activate("20261220160000", "packs FR"), 3)
        self.assertIsNone(self.srv.packs("FR").current())

    def test_unsigned_catalog_is_refused(self):
        self.publish_packs("20261220160000", {"addresses/a.sqlite.gz": "a1"})
        self.assertEqual(self.catalog("20261220160100", sign=False), 3)
        self.assertIsNone(self.srv.catalog().current())

    def test_url_escape_is_refused(self):
        self.assertIsNone(voltmaps_vps.url_to_path(self.root, self.BASE, self.BASE + "packs/FR/../../x"))
        self.assertIsNone(voltmaps_vps.url_to_path(self.root, self.BASE, "https://evil.example/packs/FR/x"))


if __name__ == "__main__":
    unittest.main()
