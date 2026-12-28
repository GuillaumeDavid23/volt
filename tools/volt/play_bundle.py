#!/usr/bin/env python3
"""Checks a VoltNav bundle (.aab) before it is uploaded by hand to Google Play (docs/volt/PLAY_INTERNAL_TEST_PREP.md).

  play_bundle.py <bundle.aab> [--production] [--previous N] [--commit SHA] [--certificate SHA256] [--unsigned] [--served URL]
                 [--report F.json]

Refuses: another application ID, a debuggable build, the private updater or a development screen, the tester programme
in a production bundle (or its absence in a test one), a 64-bit library not aligned on 16 KB, a versionCode that does
not exceed the last one sent to Play, a crash that Android vitals could not read (C++ symbols, R8 mapping, commit:
docs/volt/ANDROID_VITALS.md), another commit than the one asked for (default: HEAD), no signature, one that does not
verify or does not cover every file, another certificate than the expected upload key; and everything release_content.py refuses in any
delivery (origin and licence of the files, servers of Organic Maps, credits). Prints the figures to write down, kept in
--report with the refusals.
--served also asks the map server, without any login, for each map of the bundled list: the only list a Play build knows.
Nothing is sent anywhere else. Python 3.9+; keytool (any JDK) reads the signature.
"""

import argparse
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import urllib.parse
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import release_content

PACKAGE = "fr.hexoria.volt"
# android/app/debug.keystore: a key everyone has, whose password is in the repository.
PUBLIC_KEY = "96d62881"
PAGE = 16 * 1024
FORBIDDEN = ("fr.hexoria.volt.app.update.", "fr.hexoria.volt.app.telemetry.", "REQUEST_INSTALL_PACKAGES", "omaps.app", "ge0.me",
             "permission.CAR_FUEL", "permission.RECORD_AUDIO", "VoltScenarioReceiver")
DEBUG_CODE = (b"volt-simulated-position",)  # texts of src/debug, which R8 cannot rename
META = "BUNDLE-METADATA/com.android.tools.build."
VCS = "base/root/META-INF/version-control-info.textproto"
BUILD_ID = re.compile(rb"\x04\0\0\0\x14\0\0\0\x03\0\0\0GNU\0(.{20})", re.S)  # GNU build id note, SHA-1
OWN_LIBS = ("liborganicmaps.so",)  # ONNX Runtime ships without symbols
TESTERS = "fr.hexoria.volt.app.testers."
LEDGER = Path(__file__).resolve().parents[2] / "docs/volt/releases/RELEASES.json"


def alignment(elf):
    """Smallest alignment of the loadable segments of a 64-bit little-endian ELF file; None for a 32-bit one."""
    if elf[:4] != b"\x7fELF" or elf[4] != 2:
        return None
    start, = struct.unpack_from("<Q", elf, 32)
    size, count = struct.unpack_from("<HH", elf, 54)
    heads = [struct.unpack_from("<IIQQQQQQ", elf, start + i * size) for i in range(count)]
    return min((h[7] for h in heads if h[0] == 1), default=None)


def attribute(manifest, name):
    """Text of a manifest attribute (XmlAttribute of the bundle's protobuf: name, then value, each length-prefixed)."""
    m = re.search(b"\x12" + bytes([len(name)]) + name.encode() + b"\x1a(.)", manifest, re.S)
    return manifest[m.end():m.end() + m.group(1)[0]].decode("utf-8", "replace") if m else None


def readable_crashes(bundle):
    """(what would leave a crash of this version unreadable, commit, {library: build id})."""
    names, wrong, ids = set(bundle.namelist()), [], {}
    m = re.search(rb'revision:\s*"([0-9a-f]{40})"', bundle.read(VCS)) if VCS in names else None
    if not m:
        wrong.append("no commit in %s" % VCS)
    if META + "obfuscation/proguard.map" not in names:
        wrong.append("no R8 mapping")
    for n in sorted(names):
        if n.startswith("base/lib/") and n.endswith(OWN_LIBS):
            abi, lib = n.split("/")[2:]
            found = BUILD_ID.search(bundle.read(n))
            ids["%s/%s" % (abi, lib)] = found and found.group(1).hex()
            symbols = "%sdebugsymbols/%s/%s.dbg" % (META, abi, lib)
            if symbols not in names:
                wrong.append("no C++ symbols with lines for %s/%s" % (abi, lib))
            elif not found or found.group(0) not in bundle.read(symbols):
                wrong.append("the C++ symbols of %s/%s are those of another build" % (abi, lib))
    return wrong, m and m.group(1).decode(), ids


def problems(bundle, production=False, previous=0, allowed=None, expected=None):
    """(what is wrong, what to write down) for an open bundle, signature aside."""
    wrong, names = [], bundle.namelist()
    manifest = bundle.read("base/manifest/AndroidManifest.xml")
    package, code = attribute(manifest, "package"), attribute(manifest, "versionCode")
    if package != PACKAGE:
        wrong.append("application ID %s, expected %s" % (package, PACKAGE))
    if attribute(manifest, "debuggable") == "true":
        wrong.append("debuggable build")
    wrong += ["declares " + f for f in FORBIDDEN if f.encode() in manifest]
    dex = b"".join(bundle.read(n) for n in names if n.endswith(".dex"))
    wrong += ["holds the debug code " + d.decode() for d in DEBUG_CODE if d in dex]
    if (TESTERS.encode() in manifest) == production:
        wrong.append("tester programme in a production bundle" if production else "no tester programme: build GooglePlaytest")
    if not (code or "").isdigit() or int(code) <= previous:
        wrong.append("versionCode %s does not exceed %d" % (code, previous))
    libs = [n for n in names if n.startswith("base/lib/") and n.endswith(".so")]
    for n in libs:
        a = alignment(bundle.read(n))
        if a is not None and a < PAGE:
            wrong.append("%s aligned on %d bytes" % (n, a))
    if not any("/arm64-v8a/liborganicmaps.so" in n for n in libs):
        wrong.append("no arm64 engine")
    wrong += release_content.problems(bundle, allowed)
    unreadable, commit, build_ids = readable_crashes(bundle)
    wrong += unreadable
    if commit and expected and commit != expected:
        wrong.append("built from %s, expected %s" % (commit, expected))
    return wrong, {"version_code": int(code) if (code or "").isdigit() else None, "version_name": attribute(manifest, "versionName"),
                   "abis": sorted({n.split("/")[2] for n in libs}),
                   "commit": commit, "build_ids": build_ids}


def signer(path):
    """SHA-256 of the signing certificate, or None."""
    out = subprocess.run(["keytool", "-printcert", "-jarfile", str(path)], capture_output=True, text=True, env={**os.environ, "LC_ALL": "C"}).stdout
    m = re.search(r"SHA256:\s*([0-9A-F:]{95})", out)
    return m and m.group(1).replace(":", "").lower()


def verifies(path):
    """The signature is valid and covers every file: keytool above only reads the certificate."""
    r = subprocess.run(["jarsigner", "-J-Duser.language=en", "-verify", str(path)], capture_output=True, text=True)
    return r.returncode == 0 and "jar verified" in r.stdout and "unsigned entries" not in r.stdout


def signature_problems(path, key, expected):
    """[key]: the certificate found, [expected]: the upload key's, both as hex SHA-256."""
    if not key:
        return ["not signed: upload key missing (Signer-Google-Play.ps1)"]
    wrong = [] if verifies(path) else ["the signature does not verify, or leaves files out"]
    if key.startswith(PUBLIC_KEY):
        wrong.append("signed with the public debug key")
    elif not expected:
        wrong.append("nothing to compare the certificate %s with: --certificate, or play_upload_certificate in RELEASES.json" % key)
    elif key != expected:
        wrong.append("signed with %s, expected the upload key %s" % (key, expected))
    return wrong


def unserved(bundle, server):
    """The maps of the bundled list that [server] does not give to a phone without any login: the app only knows this list."""
    listed = json.loads(bundle.read("base/assets/countries.json"))
    maps, groups = [], [listed]
    while groups:
        for n in groups.pop().get("g", []):
            (groups if "g" in n else maps).append(n)

    def problem(n):
        url = "%s/maps/%s/%s.mwm" % (server.rstrip("/"), listed["v"], urllib.parse.quote(n["id"]))
        try:
            with urllib.request.urlopen(urllib.request.Request(url, method="HEAD"), timeout=30) as r:
                size = r.headers["Content-Length"]
            return None if size == str(n["s"]) else "%s: %s bytes served, %d listed" % (url, size, n["s"])
        except OSError as e:  # HTTPError is one
            return "%s: %s" % (url, e)

    with ThreadPoolExecutor(6) as pool:
        wrong = [w for w in pool.map(problem, maps) if w]
    if not maps:
        return ["the bundled list names no map"]
    return ["%d of %d maps not served, first %s" % (len(wrong), len(maps), wrong[0])] if wrong else []


def sha256(text):
    """A certificate fingerprint as the Console or keytool writes it, to hex."""
    value = re.sub(r"[\s:]", "", text or "").lower()
    if value and not re.fullmatch("[0-9a-f]{64}", value):
        raise argparse.ArgumentTypeError("not a SHA-256 fingerprint: " + text)
    return value or None


def last_sent(ledger):
    """The highest number that must not come back: sent to Play, or handed over for it and withdrawn."""
    return max((a["version_code"] for a in ledger["apks"] if a["line"].startswith("play")), default=0)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("bundle", type=Path)
    p.add_argument("--production", action="store_true", help="a googleRelease bundle")
    p.add_argument("--previous", type=int, help="highest versionCode of the Console; the one of RELEASES.json (line play-internal) applies anyway")
    p.add_argument("--commit", help="full SHA the bundle must come from (default: HEAD of this checkout)")
    p.add_argument("--certificate", type=sha256, help="SHA-256 of the upload certificate (default: RELEASES.json)")
    p.add_argument("--report", type=Path, help="writes the result there")
    p.add_argument("--unsigned", action="store_true", help="only a build check, not a bundle to upload")
    p.add_argument("--served", metavar="URL", help="map server of the build: every map of the bundled list must be served there")
    a = p.parse_args()
    ledger = json.loads(LEDGER.read_text(encoding="utf-8"))
    commit = a.commit or subprocess.run(["git", "-C", str(LEDGER.parent), "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout
    with zipfile.ZipFile(a.bundle) as z:
        wrong, facts = problems(z, a.production, max(last_sent(ledger), a.previous or 0), expected=commit.strip().lower())
        if a.served:
            wrong += unserved(z, a.served)
    key = signer(a.bundle)
    if key or not a.unsigned:
        wrong += signature_problems(a.bundle, key, a.certificate or sha256(ledger.get("play_upload_certificate")))
    facts.update(size=a.bundle.stat().st_size, sha256=hashlib.sha256(a.bundle.read_bytes()).hexdigest(), upload_certificate=key)
    if a.report:
        a.report.write_text(json.dumps({**facts, "file": a.bundle.name, "refused": wrong}, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(facts, indent=2, ensure_ascii=False))
    for w in wrong:
        print("REFUSED: " + w, file=sys.stderr)
    if wrong:
        sys.exit(1)
    print("OK" + (", build check only: Play would refuse an unsigned bundle" if not key else ": ready for the Play Console"))


if __name__ == "__main__":
    main()
