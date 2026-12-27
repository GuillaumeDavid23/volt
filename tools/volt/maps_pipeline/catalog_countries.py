#!/usr/bin/env python3
"""countries.json of a VoltNav map release that the app can use for the whole world.

The app's map storage reads ONE countries.json with ONE version "v": every region of the tree is
downloaded from maps/<v>/<Region>.mwm and checked against its size "s" and truncated BLAKE3 "h"
(libs/storage, libs/coding/blake3.cpp). The generator only writes the regions it built (France), so a
release made of it alone would remove every other country, World and WorldCoasts from the app.

This tool keeps the tree of the app's countries.json (--base, the data/countries.json the APK is built
with) and replaces "s" and "h" of every region whose .mwm is in --stage, computed from the files
themselves. The other regions keep the base values: the server must answer for them with the base
version's files (fallback.json lists them; see vps/voltnav-data.Caddyfile and pc/serve_maps.py, which send
them to the Organic Maps CDN of that version, so that the app still checks their hash).

  catalog_countries.py --base data/countries.json --stage staging/261220 --version 261220 \
      --out staging/261220/countries.json --fallback staging/261220/fallback.json

With a --stage without .mwm, every region comes from the base version: the same version gives a mirror of
the base (start of a test), a newer one a rollback to the base files (e.g. 261223 after 261220).

--only_served (VoltNav independent of Organic Maps, Alpha 6) keeps only the regions of --stage: the other
leaves and the groups left empty are removed, so the app neither shows nor downloads a region we do not
host, and fallback.json lists no file. World and WorldCoasts must then be in --stage, and
packed_polygons.bin must hold the borders of the same regions (build_world_fr.sh).

Needs the blake3 module (present in the voltmaps image). Exit 1 on any inconsistency.
"""

import argparse
import base64
import json
import os
import sys

HASH_NUM_BYTES = 9  # coding::Blake3::kMwmHashSizeInBytes
OM_CDN = "https://cdn.organicmaps.app/maps/"


def mwm_hash(path):
    from blake3 import blake3  # noqa: PLC0415 (only needed when hashing)

    h = blake3()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return base64.b64encode(h.digest(HASH_NUM_BYTES)).decode()


def leaves(node):
    if "g" in node:
        for child in node["g"]:
            yield from leaves(child)
    else:
        yield node


def prune(node, keep):
    """Removes the leaves not in keep, and the groups that end up empty. Returns None if nothing is left."""
    if "g" not in node:
        return node if node["id"] in keep else None
    children = [c for c in (prune(child, keep) for child in node["g"]) if c is not None]
    if not children:
        return None
    return dict(node, g=children)


def build(base, stage_dir, version, hasher=mwm_hash, only_served=False):
    """Returns (countries, fallback, problems)."""
    problems = []
    base_version = int(base["v"])
    staged = sorted(f[:-4] for f in os.listdir(stage_dir) if f.endswith(".mwm"))
    # Same version as the base: only as a pure mirror (no region of ours), e.g. the starting point of a test.
    if version < base_version or (version == base_version and staged):
        problems.append(f"version {version} is not newer than the base {base_version}")
    by_id = {leaf["id"]: leaf for leaf in leaves(base)}
    generated = {}
    # The generator's own list (kept as countries.generated.json once this tool has replaced it).
    gen_path = os.path.join(stage_dir, "countries.generated.json")
    if not os.path.exists(gen_path):
        gen_path = os.path.join(stage_dir, "countries.json")
    if os.path.exists(gen_path):
        try:
            generated = {leaf["id"]: leaf for leaf in leaves(json.load(open(gen_path)))}
        except (ValueError, KeyError):
            generated = {}
    replaced = []
    for rid in staged:
        leaf = by_id.get(rid)
        if leaf is None:
            problems.append(f"{rid}.mwm: no such region in the base countries.json")
            continue
        path = os.path.join(stage_dir, rid + ".mwm")
        size, digest = os.path.getsize(path), hasher(path)
        gen = generated.get(rid)
        if gen and (gen.get("s") != size or gen.get("h") != digest):
            problems.append(f"{rid}.mwm: differs from the generator's countries.json (file changed after generation?)")
        leaf["s"], leaf["h"] = size, digest
        leaf.pop("sha1_base64", None)
        replaced.append(rid)
    out = dict(base)
    out["v"] = version
    kept = sorted(set(by_id) - set(replaced))
    fallback = {"version": version, "fallback_version": base_version, "fallback_url": f"{OM_CDN}{base_version}/",
                "served": len(replaced), "files": [rid + ".mwm" for rid in kept]}
    if only_served:
        problems += [f"{w}.mwm: required with --only_served" for w in ("World", "WorldCoasts") if w not in replaced]
        out = prune(out, set(replaced)) or {"id": base.get("id", "Countries"), "g": []}
        out["v"] = version
        fallback = {"version": version, "fallback_version": None, "fallback_url": None,
                    "served": len(replaced), "files": [], "removed": len(kept)}
    return out, fallback, problems


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--base", required=True, help="countries.json the APK is built with (data/countries.json)")
    ap.add_argument("--stage", required=True, help="directory with the release's .mwm files")
    ap.add_argument("--version", type=int, required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--fallback", required=True, help="fallback.json: regions served from the base version")
    ap.add_argument("--only_served", action="store_true",
                    help="keep only the regions of --stage (no fallback to the base version's server)")
    ap.add_argument("--expect_prefix", default="France_",
                    help="report base regions with this prefix that the release does not contain")
    args = ap.parse_args(argv)
    base = json.load(open(args.base))
    countries, fallback, problems = build(base, args.stage, args.version, only_served=args.only_served)
    staged = {leaf["id"] for leaf in leaves(countries)}
    missing = [leaf["id"] + ".mwm" for leaf in leaves(base)
               if leaf["id"].startswith(args.expect_prefix) and leaf["id"] not in staged]
    for p in problems:
        print("ERROR", p, file=sys.stderr)
    if problems:
        return 1
    gen_path = os.path.join(args.stage, "countries.json")
    keep = os.path.join(args.stage, "countries.generated.json")
    if os.path.abspath(args.out) == os.path.abspath(gen_path) and os.path.exists(gen_path) and not os.path.exists(keep):
        os.replace(gen_path, keep)  # the generator's own list stays next to it, for the record
    with open(args.out, "w") as f:
        json.dump(countries, f, ensure_ascii=False, separators=(",", ":"))
    with open(args.fallback, "w") as f:
        json.dump(fallback, f, ensure_ascii=False, indent=1)
    source = (f"{fallback['removed']} removed" if args.only_served
              else f"{len(fallback['files'])} from v{fallback['fallback_version']}")
    print(f"v{args.version}: {fallback['served']} regions from the release, {source}; "
          f"{len(missing)} {args.expect_prefix}* regions not in the release"
          + (f": {', '.join(missing)}" if len(missing) <= 10 else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
