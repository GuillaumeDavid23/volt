#!/usr/bin/env python3
"""Tests of play_bundle.py on small bundles made here. Run: python3 tools/volt/play_bundle_test.py"""

import argparse
import http.server
import io
import json
import struct
import subprocess
import tempfile
import threading
import unittest
import unittest.mock
import zipfile
from pathlib import Path

import play_bundle
import release_content

ROOT = Path(__file__).resolve().parents[2]
FRANCE = ROOT / "data" / "volt-france"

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
        z.writestr("base/assets/copyright.html", b" ".join(release_content.CREDITS))
        for name in release_content.MAPS:  # the real ones of the Play build
            z.writestr("base/assets/" + name, (FRANCE / name).read_bytes())
        for name, data in files:
            z.writestr(name, data)
    return zipfile.ZipFile(raw)


def signed(folder, alias="k", name="b.aab"):
    """A small jar signed with a throwaway key: (path, keystore)."""
    path, store = Path(folder) / name, Path(folder) / (alias + ".p12")
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("a.txt", "a" * 100)
    subprocess.run(["keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", store, "-storepass", "throwaway", "-alias", alias, "-keyalg", "RSA",
                    "-dname", "CN=Test"], check=True, capture_output=True)
    subprocess.run(["jarsigner", "-keystore", store, "-storepass", "throwaway", path, alias], check=True, capture_output=True)
    return path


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
        self.refused("VoltScenarioReceiver", extra=(TESTERS, "fr.hexoria.volt.app.VoltScenarioReceiver"))
        self.refused("debug code", files=[("base/dex/classes2.dex", b"dex\n volt-simulated-position\0")])
        self.refused("does not exceed", previous=200)
        self.refused("aligned on 4096", align=4096)
        self.refused("no arm64", engine="base/lib/arm64-v8a/libother.so")

    def test_the_debug_code_looked_for_is_the_one_of_the_app(self):
        debug = ROOT / "android/app/src/debug/java/fr/hexoria/volt/app"
        for text in play_bundle.DEBUG_CODE:
            self.assertIn(b'"%s"' % text, (debug / "VoltSimulatedPosition.kt").read_bytes())
            others = [f for f in (ROOT / "android").glob("**/src/*/java/**/*") if f.suffix in (".kt", ".java")]
            self.assertGreater(len(others), 1000)
            self.assertEqual([], [f for f in others if "debug" not in f.relative_to(ROOT).as_posix().lower().split("/java/")[0]
                                  and text in f.read_bytes()])

    def test_the_commit_is_the_one_asked_for(self):
        self.assertEqual([], play_bundle.problems(bundle(), expected="c" * 40)[0])
        self.assertIn("expected " + "d" * 40, play_bundle.problems(bundle(), expected="d" * 40)[0][0])

    def test_a_number_already_handed_over_never_comes_back(self):
        ledger = json.loads(play_bundle.LEDGER.read_text(encoding="utf-8"))
        self.assertGreaterEqual(play_bundle.last_sent(ledger), 30514048)
        self.refused("does not exceed 30514048", previous=30514048, code="30514048")

    def test_the_signature_is_valid_complete_and_by_the_expected_key(self):
        with tempfile.TemporaryDirectory() as d:
            path = signed(d)
            key = play_bundle.signer(path)
            self.assertEqual([], play_bundle.signature_problems(path, key, key))
            self.assertIn("expected the upload key", play_bundle.signature_problems(path, key, "0" * 64)[0])
            self.assertIn("nothing to compare", play_bundle.signature_problems(path, key, None)[0])
            self.assertIn("not signed", play_bundle.signature_problems(path, None, key)[0])
            with zipfile.ZipFile(path, "a") as z:
                z.writestr("added.txt", "after the signature")
            self.assertIn("leaves files out", play_bundle.signature_problems(path, key, key)[0])

    def test_a_fingerprint_is_read_as_the_console_writes_it(self):
        self.assertEqual("ab" * 32, play_bundle.sha256(":".join(["AB"] * 32)))
        self.assertIsNone(play_bundle.sha256(None))
        self.assertRaises(argparse.ArgumentTypeError, play_bundle.sha256, "AB:CD")

    def test_the_content_is_checked_like_any_delivery(self):
        self.refused("06_code2000.ttf: origin", files=[("base/assets/fonts/06_code2000.ttf", b"x")])

    def test_every_map_of_the_bundled_list_is_served_without_a_login(self):
        listed = {"v": 7, "id": "Countries", "g": [{"id": "World", "s": 5}, {"id": "France", "g": [{"id": "Le Nord", "s": 9}]}]}
        raw = io.BytesIO()
        with zipfile.ZipFile(raw, "w") as z:
            z.writestr("base/assets/countries.json", json.dumps(listed))
        served = {"/maps/7/World.mwm": 5, "/maps/7/Le%20Nord.mwm": 9}

        class Maps(http.server.BaseHTTPRequestHandler):
            def do_HEAD(self):
                size = served.get(self.path)
                self.send_response(200 if size else 401)
                self.send_header("Content-Length", str(size or 0))
                self.end_headers()

            def log_message(self, *args):
                pass

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Maps)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        url = "http://127.0.0.1:%d/" % server.server_port
        with unittest.mock.patch.dict("os.environ", {"no_proxy": "127.0.0.1"}):
            self.assertEqual([], play_bundle.unserved(zipfile.ZipFile(raw), url))
            served["/maps/7/World.mwm"] = 6
            self.assertIn("6 bytes served, 5 listed", play_bundle.unserved(zipfile.ZipFile(raw), url)[0])
            served.clear()
            self.assertIn("2 of 2 maps not served", play_bundle.unserved(zipfile.ZipFile(raw), url)[0])


if __name__ == "__main__":
    unittest.main()
