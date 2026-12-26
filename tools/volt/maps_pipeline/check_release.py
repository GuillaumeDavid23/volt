#!/usr/bin/env python3
"""Checks a map release as the app will see it: integrity, versions, compatibility, relief.

  check_release.py --release staging/261220 --base data/countries.json [--pubkey data.pub.pem] [--cdn]

For every region the release serves (a .mwm next to countries.json):
  - size "s" and truncated BLAKE3 "h" of countries.json match the file (what the app checks after download);
  - the sections the app needs are present and not empty, including altitudes (relief for the energy model)
    and cross_mwm (routes across region borders); the share of altitudes in the routing data is printed;
  - the mwm has its "version" section (format and data version the app reads).
For the regions it does not serve (fallback to the base version, 302 to the Organic Maps CDN):
  - "s" and "h" are those of the base countries.json, so the app checks the CDN file against its own hash;
  - with --cdn, the CDN answers 206 to a Range request with the expected total size.
With --previous, a section of a region that vanished or lost more than half its size since that release is refused
(how the radars lost in 261223 would have been caught); with --expect, extra sections become required.
Also: countries.json "v" equals the directory name, no file outside countries.json, and, with --pubkey,
the Ed25519 signature of manifest.json and the size + SHA-256 of every file it lists (vps/voltmaps_vps.py).

Exit 1 on any problem. Reads files only; nothing is changed.
"""

import argparse
import json
import os
import sys
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "vps"))

from catalog_countries import leaves, mwm_hash
from set_mwm_date import read_date, yymmdd
from voltmaps import REQUIRED_SECTIONS, mwm_sections, read_varuint

OM_CDN = "https://cdn.organicmaps.app/maps/"
# Leaves that are not regional maps: no routing sections to require.
WORLD = {"World", "WorldCoasts"}


EMPTY_SPEEDCAMS = 8
# Against the previous release, a section that loses more than half its size is a generator regression (radars
# dropped in 261223 went from 473 to 8 bytes) unless explained; tiny sections vary too much to compare.
SHRINK_LIMIT = 0.5
SHRINK_MIN_BYTES = 256


def region_hash(name):
    """CrossBorderGraphSerializer::Hash (RSHash over the name's chars, signed as in C++), 32 bits."""
    a, h = 63689, 0
    for byte in name.encode():
        h = (h * a + (byte - 256 if byte > 127 else byte)) & 0xFFFFFFFF
        a = (a * 378551) & 0xFFFFFFFF
    return h


def mwm_section(path, tag):
    """Payload of section |tag| of an mwm, None when absent."""
    with open(path, "rb") as f:
        data = f.read()
    b = data[int.from_bytes(data[:8], "little"):]
    count, i = read_varuint(b, 0)
    for _ in range(count):
        n, i = read_varuint(b, i)
        name = b[i:i + n].decode()
        i += n
        offset, i = read_varuint(b, i)
        size, i = read_varuint(b, i)
        if name == tag:
            return data[offset:offset + size]
    return None


def world_regions(path):
    """Name hashes of the regions World's roads lead to (routing_world: u32 version, regions, roads, then hashes)."""
    payload = mwm_section(path, "routing_world")
    if not payload or len(payload) < 12:
        return []
    count = int.from_bytes(payload[4:8], "little")
    return [int.from_bytes(payload[12 + 4 * k:16 + 4 * k], "little") for k in range(count)]


def cdn_size(version, name):
    url = f"{OM_CDN}{version}/{urllib.parse.quote(name)}.mwm"
    req = urllib.request.Request(url, headers={"Range": "bytes=0-0"})
    with urllib.request.urlopen(req, timeout=30) as r:
        if r.status != 206:
            return None
        return int(r.headers.get("Content-Range", "/0").rsplit("/", 1)[1])


def compare_sections(rid, sec, old, allow_shrink=()):
    """Sections of the previous release that disappeared or shrank by more than SHRINK_LIMIT.

    allow_shrink names sections a known generator change makes smaller (cross_mwm after the leaps of tertiary or
    better roads only, 75-81 % smaller): they may shrink, never vanish."""
    problems = []
    for tag, size in sorted(old.items()):
        if size < SHRINK_MIN_BYTES:
            continue
        now = sec.get(tag, 0)
        if now == 0:
            problems.append(f"{rid}: section {tag} gone (was {size} bytes in the previous release)")
        elif now < size * SHRINK_LIMIT and tag not in allow_shrink:
            problems.append(f"{rid}: section {tag} {now} bytes, {size} in the previous release")
    return problems


def check(release, base_path, pubkey=None, cdn=False, log=print, only_served=False, previous=None, expect=(), allow_shrink=()):
    problems = []
    with open(os.path.join(release, "countries.json")) as f:
        countries = json.load(f)
    with open(base_path) as f:
        base = json.load(f)
    version = int(countries["v"])
    if str(version) != os.path.basename(os.path.normpath(release)):
        problems.append(
            f"countries.json v {version} != directory {os.path.basename(os.path.normpath(release))}"
        )
    by_id = {leaf["id"]: leaf for leaf in leaves(countries)}
    base_by_id = {leaf["id"]: leaf for leaf in leaves(base)}
    served = sorted(f[:-4] for f in os.listdir(release) if f.endswith(".mwm"))
    if only_served:
        # No fallback: every leaf is one of our files, a region of the base tree, and World is ours.
        problems += [f"{rid}: in countries.json but not served" for rid in sorted(set(by_id) - set(served))]
        problems += [f"{rid}: not a region of the base" for rid in sorted(set(by_id) - set(base_by_id))]
        problems += [f"{w}.mwm: not served" for w in sorted(WORLD) if w not in served]
    elif set(by_id) != set(base_by_id):
        problems.append(
            f"tree differs from the base: {len(set(by_id) ^ set(base_by_id))} leaves"
        )
    alt_shares = []
    regions = with_cameras = compared = 0
    for rid in served:
        leaf = by_id.get(rid)
        path = os.path.join(release, rid + ".mwm")
        if leaf is None:
            problems.append(f"{rid}.mwm: not in countries.json")
            continue
        if os.path.getsize(path) != leaf.get("s"):
            problems.append(f"{rid}: size {os.path.getsize(path)} != s {leaf.get('s')}")
        elif mwm_hash(path) != leaf.get("h"):
            problems.append(f"{rid}: BLAKE3 != h")
        try:
            sec = mwm_sections(path)
        except Exception as e:  # noqa: BLE001 — any parse error is a broken file
            problems.append(f"{rid}: unreadable ({e})")
            continue
        required = (
            ["header", "features", "version"]
            if rid in WORLD
            else REQUIRED_SECTIONS + ["version"]
        )
        if rid not in WORLD:
            required = required + list(expect)
        problems += [
            f"{rid}: section {t} missing or empty" for t in required if not sec.get(t)
        ]
        old_path = os.path.join(previous, rid + ".mwm") if previous else None
        if old_path and os.path.exists(old_path):
            compared += 1
            problems += compare_sections(rid, sec, mwm_sections(old_path), allow_shrink)
        if rid in WORLD and sec.get("version"):
            # The app reads the version of the World it ships inside the file: another day than "v" shows it
            # out of date at first start (set_mwm_date.py moves it).
            with open(path, "rb") as f:
                try:
                    day = yymmdd(read_date(f.read())[0])
                except (ValueError, IndexError) as e:
                    day = f"unreadable ({e})"
            if day != int(countries["v"]):
                problems.append(f"{rid}: version section {day} != v {countries['v']}")
        if rid == "World" and sec.get("routing_world"):
            # Roads to a region the list does not offer are skipped by the app (with a warning since 6.1, an abort
            # in debug before): World was built for another list.
            listed = {region_hash(r) for r in by_id if r not in WORLD}
            names = {region_hash(r): r for r in base_by_id}
            outside = sorted(names.get(h, str(h)) for h in set(world_regions(path)) - listed)
            if outside:
                problems.append(
                    f"World: roads to {len(outside)} regions outside countries.json: {', '.join(outside[:5])}"
                    + (", ..." if len(outside) > 5 else "")
                )
        if rid not in WORLD:
            regions += 1
            # An empty speedcams section is 8 bytes; a small region may truly have no camera, a whole release cannot.
            if sec.get("speedcams", 0) > EMPTY_SPEEDCAMS:
                with_cameras += 1
        if rid not in WORLD and sec.get("routing"):
            alt_shares.append((sec.get("altitudes", 0) / sec["routing"], rid))
    if regions and not with_cameras:
        problems.append(f"speedcams: empty in all {regions} regions (camera nodes dropped by the generator)")
    for rid, leaf in by_id.items():
        if rid in served:
            continue
        b = base_by_id.get(rid, {})
        if (leaf.get("s"), leaf.get("h")) != (b.get("s"), b.get("h")):
            problems.append(f"{rid}: not served here but s/h differ from the base")
    if cdn:
        fallback = [rid for rid in by_id if rid not in served]
        bad = 0
        for rid in fallback:
            try:
                size = cdn_size(int(base["v"]), rid)
            except OSError as e:
                size = f"error {e}"
            if size != by_id[rid].get("s"):
                bad += 1
                problems.append(
                    f"{rid}: CDN {base['v']} gives {size}, countries.json s {by_id[rid].get('s')}"
                )
        log(
            f"CDN {base['v']}: {len(fallback) - bad}/{len(fallback)} fallback files with the expected size"
        )
    extra = {
        f
        for f in os.listdir(release)
        if not f.startswith(".") and not f.endswith(".mwm")
    }
    extra -= {
        "countries.json",
        "countries.generated.json",
        "fallback.json",
        "zones.json",
        "manifest.json",
        "manifest.json.sig",
    }
    problems += [f"{f}: unexpected file" for f in sorted(extra)]
    if pubkey:
        from voltmaps_vps import verify_release

        problems += [f"manifest: {p}" for p in verify_release(release, pubkey)]
    alt_shares.sort()
    log(
        f"v{version}: {len(served)} regions served, {len(by_id) - len(served)} from v{base['v']}"
    )
    log(f"speed cameras in {with_cameras}/{regions} served regions")
    if previous:
        log(f"sections compared with {previous} for {compared} regions")
    if alt_shares:
        lo, hi = alt_shares[0], alt_shares[-1]
        log(
            f"altitudes / routing section size: min {lo[0]:.1%} ({lo[1]}), max {hi[0]:.1%} ({hi[1]})"
        )
    return problems


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument(
        "--release",
        required=True,
        help="directory <version> with countries.json and the .mwm",
    )
    ap.add_argument(
        "--base",
        required=True,
        help="countries.json the APK is built with (data/countries.json)",
    )
    ap.add_argument(
        "--pubkey", help="public data key: also check manifest.json and its signature"
    )
    ap.add_argument(
        "--only_served",
        action="store_true",
        help="release without fallback (catalog_countries.py --only_served)",
    )
    ap.add_argument(
        "--cdn",
        action="store_true",
        help="also check every fallback file on the Organic Maps CDN",
    )
    ap.add_argument(
        "--previous",
        help="previous release directory: refuse a region whose section vanished or lost more than half its size",
    )
    ap.add_argument(
        "--allow_shrink",
        default="",
        help="comma-separated sections allowed to shrink (never to vanish) after a documented generator change",
    )
    ap.add_argument(
        "--expect",
        default="",
        help="comma-separated extra sections every region must have (volt_tags,feature_to_osm)",
    )
    args = ap.parse_args(argv)
    expect = [t for t in args.expect.split(",") if t]
    problems = check(
        args.release, args.base, args.pubkey, args.cdn, only_served=args.only_served, previous=args.previous, expect=expect,
        allow_shrink=[t for t in args.allow_shrink.split(",") if t],
    )
    for p in problems:
        print("ERROR", p)
    print("OK" if not problems else f"{len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
