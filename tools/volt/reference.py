#!/usr/bin/env python3
"""The stable reference of a version: what it is made of, what proves it, and what is still missing.

  reference.py write VERSION [--commit SHA] [--evidence FOLDER]   docs/volt/releases/reference-VERSION.json
  reference.py check VERSION [--stable]      the commit still gives the same sources; --stable: no evidence is missing

What comes from the repository (versions of tools, libraries, engine sources, map list, data and server formats) is read
at the commit, never typed. What comes from tests and campaigns is taken from FOLDER, one JSON file per kind of evidence
(EVIDENCE below); its files are kept outside the repository and recorded here by their SHA-256. A version is called
stable only when `check --stable` passes. Procedure: docs/volt/METHODE.md.
"""

import argparse
import hashlib
import json
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs/volt/releases"
# What must exist before a version is called stable, and the file of the evidence folder that brings it.
EVIDENCE = {
    "apk": "delivered APK: file, sha256, version_code",
    "bundle": "Google Play bundle: file, sha256, version_code, no refusal of play_bundle.py",
    "tests": "test_report.py --json of every suite, none failed",
    "emulator": "trips on emulator: summary, timings",
    "screens": "reference captures of the critical screens: sha256 of each",
    "performance": "measures on the reference phone",
    "trips": "reference trips: name, distance, duration, checksum of the route",
    "energy": "reference energy results",
    "maps": "map version, places and address packs that this version was tried with",
    "servers": "versions in service: testers, telemetry, maps, site",
    "phone": "result of the grouped test on the phone",
    "car": "result of the grouped test in the car and Android Auto",
}
FORMATS = {
    "telemetry": ("tools/volt/telemetry/store.py", r"^SCHEMA_VERSION = (\d+)"),
    "telemetry in the app": ("android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TelemetryUploader.kt", r"SCHEMA = (\d+)"),
    "testers API": ("android/libs/ev/src/main/java/fr/hexoria/volt/ev/testers/TesterClient.kt", r'BASE = ".*/api/(v\d+)"'),
    "data packs": ("android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackManifest.kt", r"SCHEMA = (\d+)"),
    "updates": ("android/libs/ev/src/main/java/fr/hexoria/volt/ev/update/UpdateManifest.kt", r"SCHEMA = (\d+)"),
    "fuel prices": ("android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPrices.kt", r"SCHEMA = (\d+)"),
}
CAHIER = "docs/volt/CAHIER_DES_CHARGES_6.1.md"


def git(*args, text=True):
    return subprocess.run(["git", "-C", str(ROOT), *args], check=True, capture_output=True, text=text).stdout


def sources(commit):
    """Everything that the repository alone fixes at `commit`."""
    show = lambda path: git("show", "%s:%s" % (commit, path))
    properties = dict(re.findall(r"^prop(\w+)=(.+)$", show("android/gradle.properties"), re.M))
    toml = show("android/gradle/libs.versions.toml")
    formats = {}
    for name, (path, pattern) in FORMATS.items():
        found = re.search(pattern, show(path), re.M)
        if not found:
            raise SystemExit("%s: no version in %s, FORMATS is out of date" % (name, path))
        formats[name] = found.group(1)
    submodules = dict(reversed(m) for m in re.findall(r"^160000 commit (\w+)\t(.+)$", git("ls-tree", "-r", commit), re.M))
    states = Counter(re.findall(r"^  - .*?État : \*\*(.+?)\*\*", show(CAHIER), re.M))
    return {
        "commit": git("rev-parse", commit + "^{commit}").strip(),
        "tree": git("rev-parse", commit + "^{tree}").strip(),
        "sdk": properties,
        "gradle": re.search(r"gradle-([\d.]+)-", show("android/gradle/wrapper/gradle-wrapper.properties")).group(1),
        "libraries": dict(re.findall(r'^([\w-]+) = "([^"]+)"$', toml.split("[libraries]")[0], re.M)),
        "engine_sources": submodules,
        "maps_in_the_app": {p: json.loads(show(p + "/countries.json"))["v"] for p in ("data", "data/volt-france")},
        "formats": formats,
        "requests": dict(sorted(states.items())),
    }


def evidence(folder):
    found = {}
    for kind in EVIDENCE:
        f = folder / (kind + ".json") if folder else None
        if f and f.is_file():
            raw = f.read_bytes()
            found[kind] = {"sha256": hashlib.sha256(raw).hexdigest(), "content": json.loads(raw)}
    return found


def missing(reference):
    """Why this version cannot be called stable yet."""
    have = reference["evidence"]
    wrong = ["%s: missing (%s)" % (k, what) for k, what in EVIDENCE.items() if k not in have]
    commit = reference["sources"]["commit"]
    for kind, e in have.items():
        about = e["content"].get("commit") if isinstance(e["content"], dict) else None
        if about and not commit.startswith(about):
            wrong.append("%s: made on %s, not on this commit" % (kind, about[:8]))
    wrong += ["bundle refused: %s" % r for r in have.get("bundle", {}).get("content", {}).get("refused", [])]
    for suite, r in have.get("tests", {}).get("content", {}).items():
        if isinstance(r, dict) and r.get("failed"):
            wrong.append("tests: %d failed in %s" % (len(r["failed"]), suite))
    for kind in ("emulator", "phone", "car"):
        result = have.get(kind, {}).get("content", {}).get("result")
        if kind in have and result != "pass":
            wrong.append("%s: result is %s" % (kind, result))
    if not reference["limits"]:
        wrong.append("known limits: none written")
    return wrong


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("command", choices=["write", "check"])
    p.add_argument("version")
    p.add_argument("--commit", default="HEAD")
    p.add_argument("--evidence", type=Path)
    p.add_argument("--stable", action="store_true")
    a = p.parse_args()
    path = OUT / ("reference-%s.json" % a.version)
    if a.command == "write":
        old = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}
        reference = {"version": a.version, "sources": sources(a.commit), "evidence": evidence(a.evidence), "limits": old.get("limits", [])}
        path.write_text(json.dumps(reference, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print("Written: %s" % path.relative_to(ROOT))
    if not path.is_file():
        sys.exit("No reference of %s yet (write it at the freeze). It will need:\n%s"
                 % (a.version, "\n".join("- %s: %s" % e for e in EVIDENCE.items())))
    reference = json.loads(path.read_text(encoding="utf-8"))
    if reference["sources"] != sources(reference["sources"]["commit"]):
        sys.exit("The sources recorded are not those of the commit: write the reference again.")
    wrong = missing(reference)
    print("\n".join(["Not stable yet:"] + ["- " + w for w in wrong]) if wrong else "Every piece of evidence is there.")
    if wrong and a.stable:
        sys.exit(1)


if __name__ == "__main__":
    main()
