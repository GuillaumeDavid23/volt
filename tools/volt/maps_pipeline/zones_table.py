#!/usr/bin/env python3
"""zones.json: ISO 3166-2 zones <-> Organic Maps map regions (docs/volt/DATA_CONTRACT.md §1).

Input: OSM administrative polygons of one country as GeoJSON sequence, e.g. for France
  osmium tags-filter france.o5m r/boundary=administrative -o adm.pbf
  osmium tags-filter adm.pbf r/admin_level=6 -o a6.pbf
  osmium export a6.pbf -f geojsonseq --geometry-types=polygon -o a6.geojsonseq
A zone lists every map region holding more than MIN_SHARE of its area (enclaves included), largest
first. Needs shapely. Same method for any European country: change --country, --ref-tag and the
regions file.
"""
import argparse
import datetime as dt
import json
import os

from shapely.geometry import Polygon, shape
from shapely.ops import unary_union
from shapely.validation import make_valid

MIN_SHARE = 0.005
# ISO 3166-2 has one code where OSM splits the area (Lyon metropolis and the rest of the Rhône).
MERGE = {"FR-69D": "FR-69", "FR-69M": "FR-69"}


def read_poly(path):
    lines = [l.strip() for l in open(path)][1:]
    rings, i = [], 0
    while i < len(lines):
        head = lines[i]
        i += 1
        if head == "END":
            continue
        pts = []
        while lines[i] != "END":
            x, y = map(float, lines[i].split()[:2])
            pts.append((x, y))
            i += 1
        i += 1
        rings.append((head.startswith("!"), pts))
    g = unary_union([make_valid(Polygon(p)) for hole, p in rings if not hole])
    for hole, p in rings:
        if hole:
            g = g.difference(make_valid(Polygon(p)))
    return g


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--admin", required=True, help="GeoJSON sequence of the zone polygons")
    ap.add_argument("--regions", required=True, help="regions file (one map region per line)")
    ap.add_argument("--borders", required=True, help="data/borders of the repository")
    ap.add_argument("--country", default="FR")
    ap.add_argument("--ref-tag", default="ref:INSEE")
    ap.add_argument("--admin-level", default="6")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    names = [l.strip() for l in open(a.regions) if l.strip() and not l.startswith("#")]
    regions = {n: read_poly(os.path.join(a.borders, n + ".poly")) for n in names}
    geoms, labels = {}, {}
    for line in open(a.admin):
        f = json.loads(line.lstrip("\x1e"))
        p = f["properties"]
        ref = p.get(a.ref_tag) or p.get("ref")
        if not ref or p.get("admin_level") != a.admin_level or p.get("boundary") != "administrative":
            continue
        code = f"{a.country}-{ref}"
        code = MERGE.get(code, code)
        g = make_valid(shape(f["geometry"]))
        geoms[code] = unary_union([geoms[code], g]) if code in geoms else g
        labels.setdefault(code, p.get("name"))
    if "FR-69" in labels:
        labels["FR-69"] = "Rhône"
    zones, covered = {}, set()
    for code in sorted(geoms):
        g = geoms[code]
        shares = sorted(((n, g.intersection(rg).area / g.area) for n, rg in regions.items()), key=lambda x: -x[1])
        shares = [(n, s) for n, s in shares if s > MIN_SHARE]
        zones[code] = {"name": labels[code], "country": a.country, "mwm": [n for n, _ in shares],
                       "share": {n: round(s, 3) for n, s in shares}}
        covered.update(zones[code]["mwm"])
    out = {"schema": 1, "generated": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "method": f"OSM admin polygons ∩ map region borders, share > {MIN_SHARE}", "zones": zones}
    with open(a.out, "w") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
        f.write("\n")
    for code, z in zones.items():
        if not z["mwm"] or len(z["mwm"]) > 1:
            print(code, z["name"], z["share"])
    print(len(zones), "zones; regions without a zone:", sorted(set(names) - covered))


if __name__ == "__main__":
    main()
