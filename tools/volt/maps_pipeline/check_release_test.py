#!/usr/bin/env python3
"""Tests of check_release.py on a fake release (fake mwm sections, real BLAKE3 of the fake files)."""

import datetime
import json
import os
import shutil
import tempfile
import unittest

import catalog_countries
import check_release
import set_mwm_date
import voltmaps
from voltmaps_test import fake_mwm


def load(path):
    with open(path) as f:
        return json.load(f)


def save(obj, path):
    with open(path, "w") as f:
        json.dump(obj, f)


def world_mwm(path, day):
    """A fake World whose version section holds a real date (format v11, noon UTC of day)."""
    day_utc = datetime.datetime.strptime(f"{day}+0000", "%y%m%d%z")
    seconds = int(day_utc.replace(hour=12).timestamp())
    payload = set_mwm_date.PROLOG + set_mwm_date.write_varuint(10) + set_mwm_date.write_varuint(seconds)
    fake_mwm(path, {"header": 1, "features": 1, "version": len(payload)})
    with open(path, "r+b") as f:
        data = f.read()
        f.seek(set_mwm_date.version_section(data)[0])
        f.write(payload)


class CheckReleaseTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.base = os.path.join(self.dir, "base.json")
        tree = {
            "id": "Countries",
            "v": 261110,
            "g": [
                {"id": "France_A", "s": 10, "h": "aaaa"},
                {"id": "Belgium_B", "s": 20, "h": "bbbb"},
            ],
        }
        save(tree, self.base)
        self.rel = os.path.join(self.dir, "261220")
        os.makedirs(self.rel)
        secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS}
        secs["version"] = 10
        fake_mwm(os.path.join(self.rel, "France_A.mwm"), secs)
        out, _, problems = catalog_countries.build(load(self.base), self.rel, 261220)
        self.assertEqual(problems, [])
        save(out, os.path.join(self.rel, "countries.json"))

    def tearDown(self):
        shutil.rmtree(self.dir)

    def check(self):
        return check_release.check(self.rel, self.base, log=lambda *_: None)

    def test_good_release(self):
        self.assertEqual(self.check(), [])

    def test_changed_file_is_refused(self):
        with open(os.path.join(self.rel, "France_A.mwm"), "r+b") as f:
            f.seek(20)
            f.write(b"y")
        self.assertEqual(self.check(), ["France_A: BLAKE3 != h"])

    def test_missing_altitudes(self):
        secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS if t != "altitudes"}
        secs["version"] = 10
        fake_mwm(os.path.join(self.rel, "France_A.mwm"), secs)
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220)
        save(out, os.path.join(self.rel, "countries.json"))
        self.assertEqual(self.check(), ["France_A: section altitudes missing or empty"])

    def test_fallback_must_keep_base_hash(self):
        c = load(os.path.join(self.rel, "countries.json"))
        c["g"][1]["h"] = "cccc"
        save(c, os.path.join(self.rel, "countries.json"))
        self.assertEqual(
            self.check(), ["Belgium_B: not served here but s/h differ from the base"]
        )

    def test_only_served_release(self):
        for w in ("World", "WorldCoasts"):
            world_mwm(os.path.join(self.rel, w + ".mwm"), 261220)
        base = load(self.base)
        base["g"] += [{"id": "World", "s": 1, "h": "w"}, {"id": "WorldCoasts", "s": 1, "h": "c"}]
        save(base, self.base)
        out, _, problems = catalog_countries.build(load(self.base), self.rel, 261220, only_served=True)
        self.assertEqual(problems, [])
        save(out, os.path.join(self.rel, "countries.json"))
        ok = check_release.check(self.rel, self.base, log=lambda *_: None, only_served=True)
        self.assertEqual(ok, [])
        # Without --only_served the same release is a tree that lost Belgium_B.
        self.assertIn("tree differs from the base: 1 leaves", self.check())
        os.remove(os.path.join(self.rel, "WorldCoasts.mwm"))
        bad = check_release.check(self.rel, self.base, log=lambda *_: None, only_served=True)
        self.assertIn("WorldCoasts: in countries.json but not served", bad)
        self.assertIn("WorldCoasts.mwm: not served", bad)

    def test_world_dated_another_day_is_refused(self):
        for w in ("World", "WorldCoasts"):
            world_mwm(os.path.join(self.rel, w + ".mwm"), 261220)
        world_mwm(os.path.join(self.rel, "World.mwm"), 261219)
        base = load(self.base)
        base["g"] += [{"id": "World", "s": 1, "h": "w"}, {"id": "WorldCoasts", "s": 1, "h": "c"}]
        save(base, self.base)
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220, only_served=True)
        save(out, os.path.join(self.rel, "countries.json"))
        bad = check_release.check(self.rel, self.base, log=lambda *_: None, only_served=True)
        self.assertEqual(bad, ["World: version section 261219 != v 261220"])
        set_mwm_date.main([os.path.join(self.rel, "World.mwm"), "261220"])
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220, only_served=True)
        save(out, os.path.join(self.rel, "countries.json"))
        self.assertEqual(check_release.check(self.rel, self.base, log=lambda *_: None, only_served=True), [])

    def test_version_must_match_directory(self):
        os.rename(self.rel, os.path.join(self.dir, "261221"))
        self.rel = os.path.join(self.dir, "261221")
        self.assertIn("countries.json v 261220 != directory 261221", self.check())


if __name__ == "__main__":
    unittest.main()
