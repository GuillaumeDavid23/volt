#!/usr/bin/env python3
"""Tests of check_release.py on a fake release (fake mwm sections, real BLAKE3 of the fake files)."""

import datetime
import json
import os
import shutil
import struct
import tempfile
import unittest

import catalog_countries
import check_release
import set_mwm_date
import voltmaps
import voltmaps_test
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
        secs["speedcams"] = 100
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
        secs["speedcams"] = 100
        fake_mwm(os.path.join(self.rel, "France_A.mwm"), secs)
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220)
        save(out, os.path.join(self.rel, "countries.json"))
        self.assertEqual(self.check(), ["France_A: section altitudes missing or empty"])

    def test_release_without_any_camera_is_refused(self):
        secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS}
        secs["version"] = 10
        secs["speedcams"] = check_release.EMPTY_SPEEDCAMS
        fake_mwm(os.path.join(self.rel, "France_A.mwm"), secs)
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220)
        save(out, os.path.join(self.rel, "countries.json"))
        self.assertEqual(self.check(), ["speedcams: empty in all 1 regions (camera nodes dropped by the generator)"])

    def test_section_lost_since_previous_release_is_refused(self):
        old = os.path.join(self.dir, "261110")
        os.makedirs(old)
        secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS}
        secs.update({"version": 10, "speedcams": 1000, "volt_tags": 5000, "metalines": 300})
        fake_mwm(os.path.join(old, "France_A.mwm"), secs)
        problems = check_release.check(self.rel, self.base, log=lambda *_: None, previous=old)
        self.assertEqual(
            problems,
            [
                "France_A: section metalines gone (was 300 bytes in the previous release)",
                "France_A: section speedcams 100 bytes, 1000 in the previous release",
                "France_A: section volt_tags gone (was 5000 bytes in the previous release)",
            ],
        )

        # An allowed section may shrink, never vanish.
        problems = check_release.check(self.rel, self.base, log=lambda *_: None, previous=old,
                                       allow_shrink=["speedcams", "volt_tags"])
        self.assertEqual(
            problems,
            [
                "France_A: section metalines gone (was 300 bytes in the previous release)",
                "France_A: section volt_tags gone (was 5000 bytes in the previous release)",
            ],
        )

    def test_expected_section_is_required(self):
        problems = check_release.check(self.rel, self.base, log=lambda *_: None, expect=["volt_tags"])
        self.assertEqual(problems, ["France_A: section volt_tags missing or empty"])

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

    def test_world_must_lead_only_to_listed_regions(self):
        for w in ("World", "WorldCoasts"):
            world_mwm(os.path.join(self.rel, w + ".mwm"), 261220)
        world = os.path.join(self.rel, "World.mwm")
        hashes = [check_release.region_hash(r) for r in ("Belgium_B", "France_A")]
        payload = struct.pack("<III", 1, len(hashes), 0) + b"".join(struct.pack("<I", h) for h in sorted(hashes))
        with open(world, "rb") as f:
            data = f.read()
        # Append routing_world after the existing payloads and rewrite the table.
        table_at = int.from_bytes(data[:8], "little")
        secs, i = [], 0
        b = data[table_at:]
        count, i = voltmaps.read_varuint(b, 0)
        for _ in range(count):
            n, i = voltmaps.read_varuint(b, i)
            tag = b[i:i + n]
            i += n
            off, i = voltmaps.read_varuint(b, i)
            size, i = voltmaps.read_varuint(b, i)
            secs.append((tag, off, size))
        secs.append((b"routing_world", table_at, len(payload)))
        table = voltmaps_test.varuint(len(secs)) + b"".join(
            voltmaps_test.varuint(len(t)) + t + voltmaps_test.varuint(o) + voltmaps_test.varuint(s) for t, o, s in secs
        )
        with open(world, "wb") as f:
            f.write(struct.pack("<Q", table_at + len(payload)) + data[8:table_at] + payload + table)
        self.assertEqual(sorted(check_release.world_regions(world)), sorted(hashes))
        base = load(self.base)
        base["g"] += [{"id": "World", "s": 1, "h": "w"}, {"id": "WorldCoasts", "s": 1, "h": "c"}]
        save(base, self.base)
        out, _, _ = catalog_countries.build(load(self.base), self.rel, 261220, only_served=True)
        save(out, os.path.join(self.rel, "countries.json"))
        bad = check_release.check(self.rel, self.base, log=lambda *_: None, only_served=True)
        self.assertEqual(bad, ["World: roads to 1 regions outside countries.json: Belgium_B"])

    def test_region_hash_matches_the_core(self):
        # CrossBorderGraph_RegionsOutsideTheList hash of Switzerland_Lake Geneva region (World 261223 log).
        self.assertEqual(check_release.region_hash("Switzerland_Lake Geneva region"), 178713655)

    def test_version_must_match_directory(self):
        os.rename(self.rel, os.path.join(self.dir, "261221"))
        self.rel = os.path.join(self.dir, "261221")
        self.assertIn("countries.json v 261220 != directory 261221", self.check())


if __name__ == "__main__":
    unittest.main()
