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


if __name__ == "__main__":
    unittest.main()
