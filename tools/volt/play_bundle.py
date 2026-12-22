#!/usr/bin/env python3
"""Checks a VoltNav bundle (.aab) before it is uploaded by hand to Google Play (docs/volt/PLAY_INTERNAL_TEST_PREP.md).

  play_bundle.py <bundle.aab> [--production] [--previous N] [--unsigned]

Refuses: another application ID, a debuggable build, the private updater or a development screen, the tester programme
in a production bundle (or its absence in a test one), a 64-bit library not aligned on 16 KB, a versionCode that does
not exceed the last one sent to Play, a crash that Android vitals could not read (C++ symbols, R8 mapping, commit:
docs/volt/ANDROID_VITALS.md), no signature, or the public debug key; and, so that VoltNav depends on no file or
server of the Organic Maps team, any binary data file whose origin is not in play_bundle_assets.tsv and any address of
their servers in the code. Links to their site (attribution) are kept. Prints the figures to write down.
Nothing is sent anywhere. Python 3.9+; keytool (any JDK) reads the signature.
"""

import argparse
import fnmatch
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

PACKAGE = "fr.hexoria.volt"
# android/app/debug.keystore: a key everyone has, whose password is in the repository.
PUBLIC_KEY = "96d62881"
PAGE = 16 * 1024
FORBIDDEN = ("fr.hexoria.volt.app.update.", "fr.hexoria.volt.app.telemetry.", "REQUEST_INSTALL_PACKAGES", "omaps.app", "ge0.me")
# Map, terrain and settings servers of Organic Maps, not organicmaps.app itself (required attribution link).
SERVERS = re.compile(rb"(?:meta|cdn[\w-]*)\.(?:organicmaps|omaps)\.(?:app|com)")
ASSETS = "base/assets/"
BINARY = (".mwm", ".twm", ".bin", ".dat", ".pack", ".sqlite", ".db", ".spv", ".onnx", ".zip", ".gz", ".mwm.diff", ".ttf", ".otf")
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


def origins(text=None):
    """[(path pattern, sha256 or *)] of the binary data VoltNav may ship."""
    lines = (Path(__file__).with_name("play_bundle_assets.tsv").read_text(encoding="utf-8") if text is None else text).splitlines()
    return [tuple(line.split("\t")[:2]) for line in lines if line and not line.startswith("#")]


def dependencies(bundle, allowed):
    """Binary data of unknown origin, and servers of Organic Maps the code can call."""
    wrong = []
    for n in bundle.namelist():
        if n.startswith(ASSETS) and n.endswith(BINARY):
            sums = [s for pattern, s in allowed if fnmatch.fnmatchcase(n[len(ASSETS):], pattern)]
            if not sums:
                wrong.append("%s: origin and licence not in play_bundle_assets.tsv" % n)
            elif "*" not in sums and hashlib.sha256(bundle.read(n)).hexdigest() not in sums:
                wrong.append("%s: not the file recorded in play_bundle_assets.tsv" % n)
        elif n.endswith((".dex", "/liborganicmaps.so")):
            wrong += ["%s calls %s" % (n, h.decode()) for h in sorted(set(SERVERS.findall(bundle.read(n))))]
    return wrong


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


def problems(bundle, production=False, previous=0, allowed=None):
    """(what is wrong, what to write down) for an open bundle, signature aside."""
    wrong, names = [], bundle.namelist()
    manifest = bundle.read("base/manifest/AndroidManifest.xml")
    package, code = attribute(manifest, "package"), attribute(manifest, "versionCode")
    if package != PACKAGE:
        wrong.append("application ID %s, expected %s" % (package, PACKAGE))
    if attribute(manifest, "debuggable") == "true":
        wrong.append("debuggable build")
    wrong += ["declares " + f for f in FORBIDDEN if f.encode() in manifest]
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
    wrong += dependencies(bundle, origins() if allowed is None else allowed)
    unreadable, commit, build_ids = readable_crashes(bundle)
    wrong += unreadable
    return wrong, {"version_code": int(code) if (code or "").isdigit() else None, "version_name": attribute(manifest, "versionName"),
                   "abis": sorted({n.split("/")[2] for n in libs}),
                   "commit": commit, "build_ids": build_ids}


def signer(path):
    """SHA-256 of the signing certificate, or None."""
    out = subprocess.run(["keytool", "-printcert", "-jarfile", str(path)], capture_output=True, text=True, env={**os.environ, "LC_ALL": "C"}).stdout
    m = re.search(r"SHA256:\s*([0-9A-F:]{95})", out)
    return m and m.group(1).replace(":", "").lower()


def last_sent():
    apks = json.loads(LEDGER.read_text(encoding="utf-8"))["apks"]
    return max((a["version_code"] for a in apks if a["line"].startswith("play")), default=0)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("bundle", type=Path)
    p.add_argument("--production", action="store_true", help="a googleRelease bundle")
    p.add_argument("--previous", type=int, help="last versionCode sent to Play (default: RELEASES.json, line play-internal)")
    p.add_argument("--unsigned", action="store_true", help="only a build check, not a bundle to upload")
    a = p.parse_args()
    with zipfile.ZipFile(a.bundle) as z:
        wrong, facts = problems(z, a.production, last_sent() if a.previous is None else a.previous)
    key = signer(a.bundle)
    if not a.unsigned and not key:
        wrong.append("not signed: upload key missing (android/app/secure.properties)")
    if key and key.startswith(PUBLIC_KEY):
        wrong.append("signed with the public debug key")
    facts.update(size=a.bundle.stat().st_size, sha256=hashlib.sha256(a.bundle.read_bytes()).hexdigest(), upload_certificate=key)
    print(json.dumps(facts, indent=2, ensure_ascii=False))
    for w in wrong:
        print("REFUSED: " + w, file=sys.stderr)
    if wrong:
        sys.exit(1)
    print("OK" + (", build check only: Play would refuse an unsigned bundle" if not key else ": ready for the Play Console"))


if __name__ == "__main__":
    main()
