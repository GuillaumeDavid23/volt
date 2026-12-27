#!/usr/bin/env python3
"""Builds regions.json (map regions for the search index) from packed_polygons.bin.

  volt_routing_bench --resources_path=<data> --dump_regions=regions_raw.tsv
  make_regions.py --raw regions_raw.tsv --zones zones.json --polygons <data>/packed_polygons.bin \
                  --out regions.json [--prefix France_] [--tolerance_m 100]

Per .mwm region: rectangle, outlines simplified (Douglas-Peucker, --tolerance_m) and
the ISO 3166-2 zones of zones.json that use it. The simplified outlines are for
choosing candidate regions only: an exact point → region answer comes from
storage::CountryInfoGetter::GetRegionCountryId on the same packed_polygons.bin."""

import argparse
import datetime
import hashlib
import json
import math


def simplify(pts, tol):
    """Douglas-Peucker on (lat, lon) with a tolerance in metres (iterative)."""
    if len(pts) < 4:
        return pts
    k = math.cos(math.radians(sum(p[0] for p in pts) / len(pts)))
    xy = [(p[1] * 111320 * k, p[0] * 111320) for p in pts]
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (x1, y1), (x2, y2) = xy[a], xy[b]
        L = math.hypot(x2 - x1, y2 - y1)
        best, idx = -1.0, -1
        for i in range(a + 1, b):
            x, y = xy[i]
            d = abs((x2 - x1) * (y1 - y) - (x1 - x) * (y2 - y1)) / L if L else math.hypot(x - x1, y - y1)
            if d > best:
                best, idx = d, i
        if best > tol:
            keep[idx] = True
            stack += [(a, idx), (idx, b)]
    return [p for p, kp in zip(pts, keep) if kp]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", required=True)
    ap.add_argument("--zones", required=True)
    ap.add_argument("--polygons", required=True, help="packed_polygons.bin the raw dump was made from")
    ap.add_argument("--out", required=True)
    ap.add_argument("--prefix", default="")
    ap.add_argument("--tolerance_m", type=float, default=100)
    a = ap.parse_args()
    zones = json.load(open(a.zones))["zones"]
    by_mwm = {}
    for code, z in zones.items():
        for m in z["mwm"]:
            by_mwm.setdefault(m, []).append({"zone": code, "share": z["share"].get(m)})
    regions = {}
    for line in open(a.raw, encoding="utf-8"):
        rid, s, w, n, e, outl = line.rstrip("\n").split("\t")
        if not rid.startswith(a.prefix):
            continue
        polys = []
        for ring in filter(None, outl.split("|")):
            pts = [tuple(float(v) for v in p.split(",")) for p in ring.split(" ")]
            sp = simplify(pts, a.tolerance_m)
            if len(sp) >= 3:
                polys.append([[round(p[0], 5), round(p[1], 5)] for p in sp])
        regions[rid] = {"rect": [round(float(s), 5), round(float(w), 5), round(float(n), 5), round(float(e), 5)],
                        "zones": by_mwm.get(rid, []), "polygons": polys}
    out = {"schema": 1, "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"file": "packed_polygons.bin",
                      "sha256": hashlib.sha256(open(a.polygons, "rb").read()).hexdigest()},
           "polygon_tolerance_m": a.tolerance_m,
           "note": "rect = [min_lat, min_lon, max_lat, max_lon]; polygons = outer outlines [lat, lon], simplified, "
                   "for candidate selection only; exact test: CountryInfoGetter::GetRegionCountryId",
           "regions": regions}
    json.dump(out, open(a.out, "w"), ensure_ascii=False, separators=(",", ":"))
    print(len(regions), "regions")


if __name__ == "__main__":
    main()
