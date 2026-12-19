#!/usr/bin/env python3
"""Builds the private update manifests of VoltNav (docs/volt/UPDATES.md §4). Standard library only.

  update_manifest.py add <manifest.json> --channel alpha --apk VoltNav-….apk --version-name 4.5.2 --commit 36b94db2 \
      --notes notes.fr.json [--min-installed N] [--critical]
  update_manifest.py revoke <manifest.json> --version-code N --reason "…" [--replaced-by N]
  update_manifest.py promote <from.json> <to.json> --version-code N

Every change raises `sequence` and moves `expires_at` 30 days ahead; the file is then signed on Guillaume's PC only
(tools/volt/sign_manifest.sh, key M1). The APK file name on the server is VoltNav-<versionCode>-<commit>-arm64.apk and
the APK itself is never rebuilt between channels: a promotion copies its entry.
"""

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import sys

BASE_URL = "https://volt.hexoria.fr/updates/v1"
APP_ID = "fr.hexoria.volt.debug"
CHANNELS = ("alpha", "beta", "stable")
VALIDITY_DAYS = 30
HERE = os.path.dirname(os.path.abspath(__file__))
K1_FILE = os.path.join(HERE, "..", "..", "android", "app", "update-keys", "k1.sha256")


def now() -> dt.datetime:
    return dt.datetime.now(dt.timezone.utc).replace(microsecond=0)


def iso(t: dt.datetime) -> str:
    return t.strftime("%Y-%m-%dT%H:%M:%SZ")


def k1() -> str:
    value = os.environ.get("VOLT_K1_SHA256")  # tests with throwaway keys only
    if not value:
        with open(K1_FILE) as f:
            value = f.read().strip()
    if not re.fullmatch(r"[0-9a-f]{64}", value):
        raise SystemExit(f"bad K1 fingerprint in {K1_FILE}")
    return value


def load(path: str, channel: str | None) -> dict:
    if os.path.exists(path):
        with open(path) as f:
            m = json.load(f)
        if channel and m["channel"] != channel:
            raise SystemExit(f"{path} is the {m['channel']} manifest, not {channel}")
        return m
    if channel not in CHANNELS:
        raise SystemExit(f"new manifest needs --channel among {CHANNELS}")
    return {"schema": 1, "channel": channel, "sequence": 0, "issued_at": "", "expires_at": "", "key_id": "M1",
            "app_id": APP_ID, "signing_cert_sha256": [k1()], "releases": [], "revoked": []}


def save(path: str, m: dict) -> None:
    t = now()
    m["sequence"] = int(m["sequence"]) + 1
    m["issued_at"] = iso(t)
    m["expires_at"] = iso(t + dt.timedelta(days=VALIDITY_DAYS))
    m["releases"].sort(key=lambda r: r["version_code"], reverse=True)
    tmp = path + ".tmp"
    with open(tmp, "w") as f:
        json.dump(m, f, ensure_ascii=False, indent=1)
        f.write("\n")
    os.replace(tmp, path)
    print(f"{path}: {m['channel']} sequence {m['sequence']}, {len(m['releases'])} release(s), expires {m['expires_at']}")


def badging(apk: str) -> tuple[str, int, str, int]:
    out = subprocess.run(["aapt2", "dump", "badging", apk], capture_output=True, text=True, check=True).stdout
    pkg = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", out)
    sdk = re.search(r"minSdkVersion:'(\d+)'", out) or re.search(r"sdkVersion:'(\d+)'", out)
    if not pkg:
        raise SystemExit(f"cannot read {apk}")
    return pkg.group(1), int(pkg.group(2)), pkg.group(3), int(sdk.group(1)) if sdk else 0


def signer_sha256(apk: str) -> list[str]:
    out = subprocess.run(["apksigner", "verify", "--print-certs", apk], capture_output=True, text=True, check=True).stdout
    return re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", out)


def sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def cmd_add(a) -> int:
    m = load(a.manifest, a.channel)
    pkg, code, _, min_sdk = badging(a.apk)
    if pkg != APP_ID:
        raise SystemExit(f"{a.apk} is {pkg}, not {APP_ID}")
    if k1() not in signer_sha256(a.apk):
        raise SystemExit(f"{a.apk} is not signed with K1: sign it with tools/volt/sign_private.sh first")
    if any(r["version_code"] == code for r in m["releases"]):
        raise SystemExit(f"{code} is already in {a.manifest}")
    with open(a.notes) as f:
        notes = json.load(f)
    commit = a.commit[:8]
    m["releases"].append({
        "version_code": code, "version_name": a.version_name, "commit": commit,
        "size": os.path.getsize(a.apk), "sha256": sha256(a.apk),
        "url": f"{BASE_URL}/apk/VoltNav-{code}-{commit}-arm64.apk",
        "min_sdk": min_sdk, "abis": ["arm64-v8a"], "min_installed_version_code": a.min_installed,
        "published_at": iso(now()), "notes": notes, "critical": a.critical,
    })
    m["releases"] = m["releases"][: a.keep]
    save(a.manifest, m)
    print(f"upload the APK as apk/VoltNav-{code}-{commit}-arm64.apk")
    return 0


def cmd_revoke(a) -> int:
    m = load(a.manifest, None)
    m["releases"] = [r for r in m["releases"] if r["version_code"] != a.version_code]
    m["revoked"] = [r for r in m["revoked"] if r["version_code"] != a.version_code]
    entry = {"version_code": a.version_code, "reason": a.reason}
    if a.replaced_by:
        entry["replaced_by"] = a.replaced_by
    m["revoked"].append(entry)
    save(a.manifest, m)
    return 0


def cmd_promote(a) -> int:
    src = load(a.source, None)
    dst = load(a.target, a.channel)
    release = next((r for r in src["releases"] if r["version_code"] == a.version_code), None)
    if release is None:
        raise SystemExit(f"{a.version_code} is not in {a.source}")
    if CHANNELS.index(dst["channel"]) <= CHANNELS.index(src["channel"]):
        raise SystemExit("a promotion goes from alpha to beta to stable only")
    dst["releases"] = [r for r in dst["releases"] if r["version_code"] != a.version_code] + [release]
    save(a.target, dst)
    return 0


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("add")
    c.add_argument("manifest")
    c.add_argument("--channel", choices=CHANNELS)
    c.add_argument("--apk", required=True)
    c.add_argument("--version-name", required=True)
    c.add_argument("--commit", required=True)
    c.add_argument("--notes", required=True, help='JSON: {"fr": {"title": "…", "highlights": ["…"]}, "en": {…}}')
    c.add_argument("--min-installed", type=int, default=0, help="bridge rule: devices below it get the bridge first")
    c.add_argument("--critical", action="store_true")
    c.add_argument("--keep", type=int, default=3, help="releases kept in the manifest")
    c.set_defaults(fn=cmd_add)
    c = sub.add_parser("revoke")
    c.add_argument("manifest")
    c.add_argument("--version-code", type=int, required=True)
    c.add_argument("--reason", required=True)
    c.add_argument("--replaced-by", type=int)
    c.set_defaults(fn=cmd_revoke)
    c = sub.add_parser("promote")
    c.add_argument("source")
    c.add_argument("target")
    c.add_argument("--channel", choices=CHANNELS)
    c.add_argument("--version-code", type=int, required=True)
    c.set_defaults(fn=cmd_promote)
    a = p.parse_args(argv)
    return a.fn(a)


if __name__ == "__main__":
    sys.exit(main())
