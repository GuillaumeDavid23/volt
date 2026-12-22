#!/usr/bin/env python3
"""Tests of play_bundle.py on small bundles made here. Run: python3 tools/volt/play_bundle_test.py"""

import hashlib
import io
import struct
import unittest
import zipfile

import play_bundle

ENGINE = "base/lib/arm64-v8a/liborganicmaps.so"
TESTERS = "fr.hexoria.volt.app.testers.VoltTesterActivity"


def elf(align):
    head = bytearray(64)
    head[:5] = b"\x7fELF\x02"
    struct.pack_into("<Q", head, 32, 64)
    struct.pack_into("<HH", head, 54, 56, 1)
    return bytes(head) + struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 0, 0, align)


def field(name, value):
    return b"\x12" + bytes([len(name)]) + name.encode() + b"\x1a" + bytes([len(value)]) + value.encode()


def bundle(package="fr.hexoria.volt", code="200", extra=(TESTERS,), align=16384, engine=ENGINE, debuggable="false", files=(),
           commit="c" * 40, symbols=b"\x01" * 20, mapping=True):
    raw = io.BytesIO()
    with zipfile.ZipFile(raw, "w") as z:
        manifest = field("package", package) + field("versionCode", code) + field("versionName", "1-test")
        manifest += field("debuggable", debuggable) + b"".join(field("name", e) for e in extra)
        z.writestr("base/manifest/AndroidManifest.xml", manifest)
        note = b"\x04\0\0\0\x14\0\0\0\x03\0\0\0GNU\0"
        z.writestr(engine, elf(align) + note + b"\x01" * 20)
        if commit:
            z.writestr(play_bundle.VCS, 'repositories {\n  revision: "%s"\n}\n' % commit)
        if symbols:
            z.writestr(play_bundle.META + "debugsymbols/" + engine[len("base/lib/"):] + ".dbg", note + symbols)
        if mapping:
            z.writestr(play_bundle.META + "obfuscation/proguard.map", "")
        for name, data in files:
            z.writestr(name, data)
    return zipfile.ZipFile(raw)


class PlayBundle(unittest.TestCase):
    def refused(self, text, production=False, previous=100, **kw):
        wrong, _ = play_bundle.problems(bundle(**kw), production, previous)
        self.assertEqual(1, len(wrong), wrong)
        self.assertIn(text, wrong[0])

    def test_a_good_test_bundle_passes(self):
        wrong, facts = play_bundle.problems(bundle(), previous=199)
        self.assertEqual([], wrong)
        self.assertEqual((200, "1-test", ["arm64-v8a"]), (facts["version_code"], facts["version_name"], facts["abis"]))

    def test_a_crash_must_be_readable(self):
        facts = play_bundle.problems(bundle())[1]
        self.assertEqual(("c" * 40, {"arm64-v8a/liborganicmaps.so": "01" * 20}), (facts["commit"], facts["build_ids"]))
        self.refused("no commit", commit=None)
        self.refused("no C++ symbols", symbols=None)
        self.refused("another build", symbols=b"\x02" * 20)
        self.refused("no R8 mapping", mapping=False)

    def test_a_production_bundle_has_no_tester_programme(self):
        self.assertEqual([], play_bundle.problems(bundle(extra=()), production=True)[0])
        self.refused("production", production=True)
        self.refused("GooglePlaytest", extra=())

    def test_what_play_or_the_testers_must_never_get(self):
        self.refused("application ID", package="fr.hexoria.volt.debug")
        self.refused("debuggable", debuggable="true")
        self.refused("REQUEST_INSTALL", extra=(TESTERS, "android.permission.REQUEST_INSTALL_PACKAGES"))
        self.refused("does not exceed", previous=200)
        self.refused("aligned on 4096", align=4096)
        self.refused("no arm64", engine="base/lib/arm64-v8a/libother.so")

    def test_no_file_nor_server_of_organic_maps(self):
        self.refused("World.mwm: origin", files=[("base/assets/World.mwm", b"theirs")])
        self.refused("calls cdn-us1.organicmaps.app", files=[("base/dex/classes.dex", b"\0https://cdn-us1.organicmaps.app/")])
        ours = play_bundle.origins("# comment\nWorld.mwm\t%s\tVoltNav\tODbL" % hashlib.sha256(b"ours").hexdigest())
        for data, count in ((b"ours", 0), (b"theirs", 1)):
            wrong, _ = play_bundle.problems(bundle(files=[("base/assets/World.mwm", data)]), previous=100, allowed=ours)
            self.assertEqual(count, len(wrong), wrong)

    def test_the_attribution_link_and_the_listed_data_stay(self):
        files = [("base/dex/classes.dex", b"https://organicmaps.app/"), ("base/assets/drules_default.bin", b"x"),
                 ("base/assets/categories.txt", b"x")]
        self.assertEqual([], play_bundle.problems(bundle(files=files), previous=100)[0])


if __name__ == "__main__":
    unittest.main()
