#!/usr/bin/env python3
"""Tests of release_content.py on small packages made here. Run: python3 tools/volt/release_content_test.py"""

import hashlib
import io
import json
import tempfile
import unittest
from functools import partial
import zipfile
from pathlib import Path

import release_content as rc

problems = partial(rc.problems, require_maps=False)  # the other rules, on packages without maps

PAGE = b" ".join(rc.CREDITS) + b" ICU Noto minizip"
ROOTS = {"aab": "base/assets/", "apk": "assets/", "ipa": "Payload/VoltNav.app/"}
MACH_O = b"\xcf\xfa\xed\xfe"


def package(kind, files=(), page=PAGE):
    raw = io.BytesIO()
    with zipfile.ZipFile(raw, "w") as z:
        z.writestr(ROOTS[kind] + "categories.txt", "x")
        if page is not None:
            z.writestr(ROOTS[kind] + "copyright.html", page)
        for name, content in files:
            z.writestr(name, content)
    return zipfile.ZipFile(raw)


class ReleaseContent(unittest.TestCase):
    def refused(self, text, z, **kw):
        wrong = problems(z, **kw)
        self.assertEqual(1, len(wrong), wrong)
        self.assertIn(text, wrong[0])

    def test_same_rules_on_the_two_systems(self):
        ours = rc.origins("# comment\nWorld.mwm\t%s\tVoltNav\tODbL\t-" % hashlib.sha256(b"ours").hexdigest())
        for kind, root in ROOTS.items():
            self.assertEqual([], problems(package(kind, [(root + "drules_default.bin", b"x"), (root + "icudt78l.dat", b"x")])))
            self.refused("World.mwm: not the file recorded", package(kind, [(root + "World.mwm", b"theirs")]))
            self.refused("06_code2000.ttf: origin", package(kind, [(root + "fonts/06_code2000.ttf", b"x")]))
            self.assertEqual([], problems(package(kind, [(root + "World.mwm", b"ours")]), ours))
            self.refused("not the file recorded", package(kind, [(root + "World.mwm", b"theirs")]), allowed=ours)

    def test_credits_are_required(self):
        self.refused("no copyright.html", package("ipa", page=None))
        self.refused("ODbL", package("aab", page=PAGE.replace(b"ODbL", b"")))
        noto = [("assets/fonts/00_NotoSansThai-Regular.ttf", b"x")]
        self.refused("mention Noto", package("apk", noto, PAGE.replace(b"Noto", b"")))
        self.assertEqual([], problems(package("apk", noto)))

    def test_servers_of_organic_maps(self):
        app = ROOTS["ipa"] + "VoltNav"
        self.refused("calls meta.omaps.app", package("ipa", [(app, MACH_O + b"https://meta.omaps.app/")]))
        self.refused("calls 162.55.100.169", package("apk", [("lib/arm64-v8a/liborganicmaps.so", b"http://162.55.100.169/")]))
        self.refused("calls cdn-us1.organicmaps.app", package("aab", [("base/dex/classes.dex", b"https://cdn-us1.organicmaps.app/")]))
        self.assertEqual([], problems(package("ipa", [(app, MACH_O + b"https://organicmaps.app/")])))
        self.assertEqual([], problems(package("aab", [("BUNDLE-METADATA/x/liborganicmaps.so", b"meta.omaps.app")])))

    def test_lists_of_maps_and_terrain_match_the_files(self):
        ours = [("World.mwm", "*", "-")]
        for kind, root in ROOTS.items():
            def z(size, grid):
                return package(kind, [(root + "World.mwm", b"ours"), (root + "twm_grid.json", grid),
                                      (root + "countries.json", '{"v":1,"g":[{"id":"World","s":%d}]}' % size)])
            self.assertEqual([], problems(z(4, '{"v":1}'), ours))
            self.refused("another World.mwm", z(5, '{"v":1}'), allowed=ours)
            self.refused("terrain", z(4, '{"v":1,"blocks":[{"id":"N48E002"}]}'), allowed=ours)

    def test_the_world_map_has_the_version_of_the_list(self):
        # 8 bytes: where the sections are listed; then the version section (format 11, 22/12/2026) and that list.
        section = b"MWM\0" + b"\x0a" + bytes([1797964501 >> s & 127 | 128 for s in (0, 7, 14, 21)] + [1797964501 >> 28])
        world = (8 + len(section)).to_bytes(8, "little") + section + b"\x01\x07version\x08" + bytes([len(section)])
        self.assertEqual(261222, rc.map_version(world))
        self.assertIsNone(rc.map_version(b"ours"))
        ours = [("World.mwm", "*", "-")]

        def z(version):
            return package("apk", [("assets/World.mwm", world), ("assets/countries.json", '{"v":%d,"g":[{"id":"World","s":%d}]}' % (version, len(world)))])
        self.assertEqual([], problems(z(261222), ours))
        self.refused("offer an update at once", z(261223), allowed=ours)

    def test_every_region_of_the_list_has_its_borders(self):
        # The real files of the private build: each of the 89 regions is found under a point.
        france = Path(__file__).resolve().parents[2] / "data" / "volt-france"
        borders, listed = (france / "packed_polygons.bin").read_bytes(), json.loads((france / "countries.json").read_text())
        self.assertEqual(89, len(rc.borders(borders)))
        ours = [("*", "*", "-")]

        def z(catalogue):
            return package("apk", [("assets/packed_polygons.bin", borders), ("assets/countries.json", json.dumps(catalogue))])
        self.assertNotIn("packed_polygons", " ".join(problems(z(listed), ours)))
        listed["g"].append({"id": "Belgium_Hainaut", "s": 1})
        self.refused("1 without borders (Belgium_Hainaut)", z(listed), allowed=ours)

    def test_a_delivery_without_list_or_borders_is_refused(self):
        france = Path(__file__).resolve().parents[2] / "data" / "volt-france"
        real = {n: (france / n).read_bytes() for n in rc.MAPS}
        ours = [("*", "*", "-")]
        for kind, root in ROOTS.items():
            def z(*names):
                return package(kind, [(root + n, real[n]) for n in names])
            self.assertEqual([], rc.problems(z(*rc.MAPS), ours))
            for gone in ("countries.json", "packed_polygons.bin"):
                self.refused("no %s" % gone, z(*(n for n in rc.MAPS if n != gone)), allowed=ours, require_maps=True)
            self.assertEqual(4, len(rc.problems(z(), ours)))

    def test_every_ios_framework_and_extension_has_an_origin(self):
        root = ROOTS["ipa"] + "Frameworks/"
        known = [(root + "minizip.framework/minizip", MACH_O), (root + "minizip.framework/Info.plist", b"")]
        self.assertEqual([], problems(package("ipa", known)))
        self.refused("Frameworks/Tracker.framework: origin", package("ipa", [(root + "Tracker.framework/Tracker", MACH_O)]))

    def test_an_app_folder_and_an_unknown_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            app = Path(tmp, "VoltNav.app")
            app.mkdir()
            (app / "copyright.html").write_bytes(PAGE)
            self.assertEqual([], problems(rc.Folder(app)))
            (app / "World.mwm").write_bytes(b"theirs")
            self.refused("World.mwm: not the file recorded", rc.Folder(app))
        raw = io.BytesIO()
        zipfile.ZipFile(raw, "w").close()
        self.refused("neither", zipfile.ZipFile(raw))

    def test_the_real_page_credits_what_the_list_asks_for(self):
        page = Path(__file__).resolve().parents[2].joinpath("data/copyright.html").read_bytes()
        for words in [*rc.CREDITS, *(r[2].encode() for r in rc.origins() if r[2] != "-")]:
            self.assertIn(words, page)


if __name__ == "__main__":
    unittest.main()
