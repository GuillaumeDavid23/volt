#!/usr/bin/env python3
"""Unit tests for voltmaps.py: python3 -m unittest tools/volt/maps_pipeline/voltmaps_test.py"""

import json
import os
import shutil
import struct
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import voltmaps  # noqa: E402


def varuint(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def fake_mwm(path, sections):
    """Writes a FilesContainer-like file: u64 table offset, payloads, then the table."""
    payload = bytearray()
    table = bytearray(varuint(len(sections)))
    offset = 8
    for tag, size in sections.items():
        table += varuint(len(tag)) + tag.encode() + varuint(offset) + varuint(size)
        payload += b"x" * size
        offset += size
    with open(path, "wb") as f:
        f.write(struct.pack("<Q", 8 + len(payload)) + payload + table)


class MwmSectionsTest(unittest.TestCase):
    def test_reads_tags_and_sizes(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "A.mwm")
            fake_mwm(p, {"header": 32, "cross_mwm": 300})
            self.assertEqual(voltmaps.mwm_sections(p), {"header": 32, "cross_mwm": 300})


class PlanZonesTest(unittest.TestCase):
    def regions(self):
        # 4 x 3 grid of unit squares, weight 1 each.
        r = {}
        for i in range(4):
            for j in range(3):
                r[f"R{i}{j}"] = (i, j, i + 1, j + 1, j + 0.5, i + 0.5)
        return r

    def test_every_region_once_and_weight_bound(self):
        r = self.regions()
        w = {k: 1.0 for k in r}
        zones = voltmaps.plan_zones(r, w, 3)
        flat = [x for z in zones for x in z]
        self.assertEqual(sorted(flat), sorted(r))
        self.assertTrue(all(sum(w[x] for x in z) <= 3 for z in zones))

    def test_single_heavy_region_gets_its_own_zone(self):
        r = self.regions()
        w = {k: 1.0 for k in r}
        w["R00"] = 10
        zones = voltmaps.plan_zones(r, w, 3)
        self.assertIn(["R00"], zones)

    def test_bbox_has_buffer(self):
        r = self.regions()
        self.assertEqual(voltmaps.zone_bbox(r, ["R00", "R11"], 0.25), (-0.25, -0.25, 2.25, 2.25))


    def test_regions_added_after_the_plan_get_new_zones(self):
        with tempfile.TemporaryDirectory() as d:
            borders = os.path.join(d, "omim", "data", "borders")
            os.makedirs(borders)
            for n, x in (("A", 0), ("B", 1), ("C", 5)):
                with open(os.path.join(borders, n + ".poly"), "w") as f:
                    f.write(f"{n}\n1\n {x} 0\n {x + 1} 0\n {x + 1} 1\n {x} 1\nEND\nEND\n")
            with open(os.path.join(d, "regions.txt"), "w") as f:
                f.write("A\nB\nC\n")
            cfg = {"omim_path": os.path.join(d, "omim"), "regions_file": os.path.join(d, "regions.txt"),
                   "state_dir": d, "zone_max_weight": 700, "buffer_deg": 0.25}
            planned = [{"id": 1, "regions": ["A", "B"], "bbox": [0, 0, 2, 1], "weight": 120}]
            zones, added = voltmaps.plan_missing(cfg, planned)
            self.assertEqual([z["regions"] for z in added], [["C"]])
            self.assertEqual(added[0]["id"], 2)
            self.assertEqual(zones[0], planned[0])
            with open(os.path.join(d, "zones.json")) as f:
                self.assertEqual(len(json.load(f)), 2)
            self.assertEqual(voltmaps.plan_missing(cfg, zones)[1], [])


class ValidateTest(unittest.TestCase):
    def make_release(self, d, regions, sizes=None, drop=None):
        os.makedirs(d, exist_ok=True)
        for r in regions:
            secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS}
            secs["cross_mwm"] = 30000
            if sizes and r in sizes:
                secs["features"] = sizes[r]
            if drop:
                secs.pop(drop, None)
            fake_mwm(os.path.join(d, r + ".mwm"), secs)
        open(os.path.join(d, "countries.json"), "w").write("{}")

    def test_good_release_passes(self):
        with tempfile.TemporaryDirectory() as d:
            self.make_release(os.path.join(d, "new"), ["A", "B"])
            self.assertEqual(voltmaps.validate_release(os.path.join(d, "new"), "", ["A", "B"], 0.15), [])

    def test_missing_section_and_region(self):
        with tempfile.TemporaryDirectory() as d:
            self.make_release(os.path.join(d, "new"), ["A"], drop="altitudes")
            problems = voltmaps.validate_release(os.path.join(d, "new"), "", ["A", "B"], 0.15)
            self.assertIn("A: section altitudes missing or empty", problems)
            self.assertIn("B: missing", problems)

    def test_size_jump_against_last_release(self):
        with tempfile.TemporaryDirectory() as d:
            self.make_release(os.path.join(d, "old"), ["A"], sizes={"A": 100000})
            self.make_release(os.path.join(d, "new"), ["A"], sizes={"A": 50000})
            problems = voltmaps.validate_release(os.path.join(d, "new"), os.path.join(d, "old"), ["A"], 0.15)
            self.assertEqual(len(problems), 1)
            self.assertIn("size", problems[0])

    def test_small_cross_mwm_unless_exempt(self):
        with tempfile.TemporaryDirectory() as d:
            nd = os.path.join(d, "new")
            os.makedirs(nd)
            secs = {t: 100 for t in voltmaps.REQUIRED_SECTIONS}
            fake_mwm(os.path.join(nd, "Island.mwm"), secs)
            open(os.path.join(nd, "countries.json"), "w").write("{}")
            self.assertTrue(voltmaps.validate_release(nd, "", ["Island"], 0.15))
            self.assertEqual(voltmaps.validate_release(nd, "", ["Island"], 0.15, cross_mwm_exempt=["Island"]), [])


class PublishTest(unittest.TestCase):
    def test_atomic_switch_and_retention(self):
        with tempfile.TemporaryDirectory() as d:
            pub = os.path.join(d, "pub")
            for v in ["261101", "261201", "261218", "261225"]:
                st = os.path.join(d, "staging", v)
                os.makedirs(st)
                open(os.path.join(st, "A.mwm"), "w").write(v)
                voltmaps.write_signed_manifest(st, v, None)
                voltmaps.publish_local(st, pub, v, keep=2)
            self.assertEqual(os.readlink(os.path.join(pub, "current")), os.path.join("releases", "261225"))
            self.assertEqual(sorted(os.listdir(os.path.join(pub, "releases"))), ["261218", "261225"])
            manifest = json.load(open(os.path.join(pub, "current", "manifest.json")))
            self.assertEqual(manifest["version"], "261225")
            self.assertIn("A.mwm", manifest["files"])

    def test_external_signature_two_steps(self):
        import subprocess
        import types

        with tempfile.TemporaryDirectory() as d:
            key, pub = os.path.join(d, "k.pem"), os.path.join(d, "k.pub")
            subprocess.check_call(["openssl", "genpkey", "-algorithm", "ed25519", "-out", key])
            subprocess.check_call(["openssl", "pkey", "-in", key, "-pubout", "-out", pub])
            st = os.path.join(d, "staging", "261220")
            os.makedirs(st)
            open(os.path.join(st, "A.mwm"), "w").write("a")
            open(os.path.join(d, "zones.json"), "w").write("{}")
            cfg = {"staging_dir": os.path.join(d, "staging"), "state_dir": d, "publish_dir": os.path.join(d, "pub"),
                   "keep_releases": 2, "signing_pubkey": pub, "zones_file": os.path.join(d, "zones.json")}
            args = types.SimpleNamespace(version="261220")
            status = voltmaps.Status(os.path.join(d, "status.json"))
            # Not validated: refused.
            self.assertEqual(voltmaps.cmd_publish(cfg, args, status), 4)
            json.dump({"problems": []}, open(os.path.join(d, "staging", "validation-261220.json"), "w"))
            # Validated, not signed yet: manifest written, publication waits.
            self.assertEqual(voltmaps.cmd_publish(cfg, args, status), 5)
            man = os.path.join(st, "manifest.json")
            self.assertIn("zones.json", json.load(open(man))["files"])
            subprocess.check_call(["openssl", "pkeyutl", "-sign", "-inkey", key, "-rawin", "-in", man,
                                   "-out", man + ".sig"])
            # A file changed after the signature: refused by the signature check.
            open(os.path.join(st, "zones.json"), "w").write("{} ")
            self.assertEqual(voltmaps.cmd_publish(cfg, args, status), 4)
            open(os.path.join(st, "zones.json"), "w").write("{}")
            # A map changed after validation: validate again before publishing.
            open(os.path.join(st, "A.mwm"), "w").write("a")
            os.utime(os.path.join(d, "staging", "validation-261220.json"), (1, 1))
            self.assertEqual(voltmaps.cmd_publish(cfg, args, status), 4)
            os.utime(os.path.join(d, "staging", "validation-261220.json"))
            self.assertEqual(voltmaps.cmd_publish(cfg, args, status), 0)
            self.assertEqual(os.readlink(os.path.join(d, "pub", "current")), os.path.join("releases", "261220"))

    @unittest.skipIf(shutil.which("rsync") is None, "rsync not installed (it is in the image)")
    def test_archive_keeps_maps_and_their_sources(self):
        with tempfile.TemporaryDirectory() as d:
            cfg = {"staging_dir": os.path.join(d, "staging"), "state_dir": d, "osm_dir": os.path.join(d, "osm"),
                   "archive_target": os.path.join(d, "nas")}
            st = os.path.join(cfg["staging_dir"], "261226")
            src = voltmaps.sources_dir(cfg, "261226")
            for p in (st, os.path.join(src, "field_check"), os.path.join(src, "work"), cfg["osm_dir"]):
                os.makedirs(p)
            open(os.path.join(st, "A.mwm"), "w").write("map")
            open(os.path.join(src, "A.mwm.osm2ft.xz"), "w").write("ids")
            open(os.path.join(src, "A.poly"), "w").write("poly")
            open(os.path.join(src, "field_check", "A.tsv"), "w").write("report")
            open(os.path.join(src, "work", "A.mwm"), "w").write("work copy")
            open(os.path.join(cfg["osm_dir"], "source.o5m"), "w").write("osm")
            self.assertEqual(voltmaps.archive(cfg, st, "261226", voltmaps.Status(os.path.join(d, "s.json"))), 0)
            nas = os.path.join(d, "nas", "261226")
            self.assertEqual(open(os.path.join(nas, "A.mwm")).read(), "map")
            self.assertEqual(sorted(os.listdir(os.path.join(nas, "sources"))),
                             ["A.mwm.osm2ft.xz", "A.poly", "field_check", "source.o5m", "source.o5m.sha256"])
            self.assertIn(voltmaps.sha256(os.path.join(cfg["osm_dir"], "source.o5m")),
                          open(os.path.join(nas, "sources", "source.o5m.sha256")).read())

    def test_validated_needs_a_report_newer_than_the_maps(self):
        with tempfile.TemporaryDirectory() as d:
            st = os.path.join(d, "staging", "261220")
            os.makedirs(st)
            rep = os.path.join(d, "staging", "validation-261220.json")
            json.dump({"problems": []}, open(rep, "w"))
            open(os.path.join(st, "A.mwm"), "w").write("a")
            os.utime(rep, (1, 1))
            self.assertFalse(voltmaps.validated({"staging_dir": os.path.join(d, "staging")}, "261220"))


class StatusTest(unittest.TestCase):
    def test_status_and_events(self):
        with tempfile.TemporaryDirectory() as d:
            s = voltmaps.Status(os.path.join(d, "status.json"))
            s.update(state="generating", zone=2)
            s.event("zone_generated", zone=2, rc=0)
            self.assertEqual(json.load(open(os.path.join(d, "status.json")))["zone"], 2)
            self.assertIn("zone_generated", open(os.path.join(d, "events.jsonl")).read())


class WorkersTest(unittest.TestCase):
    def setUp(self):
        # Deterministic host: 64 CPUs, 128 GB, no container limit.
        self._orig = voltmaps.resources

        def fake(cfg):
            return int(min(cfg.get("cpus") or 64, 64)), min(cfg.get("memory_gb") or 128, 128)

        voltmaps.resources = fake

    def tearDown(self):
        voltmaps.resources = self._orig

    def test_memory_bounds_parallelism(self):
        self.assertEqual(voltmaps.adaptive_workers({"cpus": 6, "memory_gb": 5, "memory_per_region_gb": 2}), 2)
        self.assertEqual(voltmaps.adaptive_workers({"cpus": 4, "memory_gb": 64, "memory_per_region_gb": 1}), 4)
        self.assertEqual(voltmaps.adaptive_workers({"cpus": 4, "memory_gb": 0.5, "memory_per_region_gb": 1}), 1)


class RunResumeTest(unittest.TestCase):
    """A run interrupted after fetch resumes the same release the next day, without fetching."""

    def test_resume_keeps_version_and_skips_fetch(self):
        import argparse
        import datetime as dt
        calls = []
        orig = (voltmaps.cmd_fetch, voltmaps.cmd_generate, voltmaps.cmd_validate, voltmaps.cmd_publish)

        def step(name, rc=0):
            def f(cfg, args, status):
                calls.append((name, args.version))
                return rc() if callable(rc) else rc
            return f

        fail = {"generate": True}
        voltmaps.cmd_fetch = step("fetch")
        voltmaps.cmd_generate = step("generate", lambda: 1 if fail["generate"] else 0)
        voltmaps.cmd_validate = step("validate")
        voltmaps.cmd_publish = step("publish")
        try:
            with tempfile.TemporaryDirectory() as d:
                cfg = {"state_dir": d}
                st = voltmaps.Status(os.path.join(d, "status.json"))
                a = argparse.Namespace(version="261201", explicit_version=False)
                self.assertEqual(voltmaps.cmd_run(cfg, a, st), 1)  # PC switched off during generate
                self.assertEqual(voltmaps.cmd_due(cfg, a, st), 0)
                fail["generate"] = False
                b = argparse.Namespace(version="261203", explicit_version=False)
                self.assertEqual(voltmaps.cmd_run(cfg, b, st), 0)
                self.assertEqual(calls[2:], [("generate", "261201"), ("validate", "261201"), ("publish", "261201")])
                self.assertFalse(os.path.exists(os.path.join(d, "run_version")))
                open(os.path.join(d, "last_published"), "w").write(dt.date.today().strftime("%y%m") + "01")
                self.assertEqual(voltmaps.cmd_due(cfg, b, st), 1)
        finally:
            voltmaps.cmd_fetch, voltmaps.cmd_generate, voltmaps.cmd_validate, voltmaps.cmd_publish = orig


class ResourcesTest(unittest.TestCase):
    def test_env_and_host_caps(self):
        os.environ["VOLTMAPS_CPUS"] = "1"
        try:
            cpus, mem = voltmaps.resources({"cpus": 99, "memory_gb": 1e6})
        finally:
            del os.environ["VOLTMAPS_CPUS"]
        self.assertEqual(cpus, 1)
        with open("/proc/meminfo") as f:
            self.assertLessEqual(mem, int(f.readline().split()[1]) / 1048576)


if __name__ == "__main__":
    unittest.main()
