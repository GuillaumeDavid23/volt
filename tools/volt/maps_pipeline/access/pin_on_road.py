#!/usr/bin/env python3
"""Flags place coordinates that sit on a roadway, inside a roundabout or on a central median.

  pin_on_road.py --places places.tsv --context ctx.pkl --out flags.tsv

A shop, restaurant or charger is never on the carriageway itself. Flags (generic,
no per-place exception):
  roundabout   inside a ring of junction=roundabout ways (central island included);
  carriageway  closer to the centreline of a road open to cars than half its width
               (motorway/trunk/primary/secondary 5 m, tertiary/unclassified/residential 3 m;
               service roads and tracks are ignored: car parks and yards are legitimate);
  median       between two one-way carriageways of the same road, both within 25 m, on
               opposite sides and in opposite directions.
Output: id, flag(s), distance to the nearest road (m), its highway type and name."""

import argparse
import collections
import csv
import math
import os
import pickle
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import Checker, inside, seg_point_dist, xy  # noqa: E402

HALF_WIDTH = {"motorway": 5, "trunk": 5, "primary": 5, "secondary": 5, "motorway_link": 3, "trunk_link": 3,
              "primary_link": 3, "secondary_link": 3, "tertiary": 3, "tertiary_link": 3, "unclassified": 3,
              "residential": 3, "living_street": 3, "road": 3}


def roundabout_rings(roads):
    """Closed rings (xy) built by chaining junction=roundabout ways end to end."""
    ways = [r for r in roads if r["tags"].get("junction") in ("roundabout", "circular") and len(r["nodes"]) > 1]
    by_start = collections.defaultdict(list)
    for w in ways:
        by_start[w["nodes"][0]].append(w)
    rings, used = [], set()
    for w in ways:
        if w["id"] in used:
            continue
        chain, pts, cur = [w], list(w["xy"]), w
        used.add(w["id"])
        while cur["nodes"][-1] != w["nodes"][0]:
            nxt = next((x for x in by_start.get(cur["nodes"][-1], ()) if x["id"] not in used), None)
            if not nxt:
                break
            used.add(nxt["id"])
            chain.append(nxt)
            pts += nxt["xy"][1:]
            cur = nxt
        if cur["nodes"][-1] == w["nodes"][0] and len(pts) > 3:
            xs, ys = [p[0] for p in pts], [p[1] for p in pts]
            rings.append({"xy": pts, "bbox": (min(xs), min(ys), max(xs), max(ys)),
                          "name": w["tags"].get("name") or w["tags"].get("ref") or ""})
    return rings


def side(a, b, p):
    return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--places", required=True)
    ap.add_argument("--context", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    ctx = pickle.load(open(a.context, "rb"))
    chk = Checker(ctx)
    rings = roundabout_rings(chk.roads.items)
    grid = collections.defaultdict(list)
    for r in rings:
        x0, y0, x1, y1 = r["bbox"]
        for cx in range(math.floor(x0 / 100), math.floor(x1 / 100) + 1):
            for cy in range(math.floor(y0 / 100), math.floor(y1 / 100) + 1):
                grid[(cx, cy)].append(r)
    stats = collections.Counter()
    with open(a.out, "w") as f:
        f.write("id\tflags\troad_m\thighway\troad_name\n")
        for row in csv.DictReader(open(a.places), delimiter="\t"):
            P = xy(float(row["lat"]), float(row["lon"]))
            flags = []
            for r in grid.get((math.floor(P[0] / 100), math.floor(P[1] / 100)), ()):
                x0, y0, x1, y1 = r["bbox"]
                if x0 <= P[0] <= x1 and y0 <= P[1] <= y1 and inside(r["xy"], P):
                    flags.append("roundabout")
                    break
            d, road, k = chk.roads.closest(P, 30, lambda x: x["tags"].get("highway") in HALF_WIDTH)
            hw = road["tags"].get("highway") if road else ""
            if road and d <= HALF_WIDTH[hw]:
                flags.append("carriageway")
            # Median: nearest one-way carriageways on both sides, opposite directions, same name/ref.
            ow = [(i, kk) for i, kk in chk.roads.around(P, 25)
                  if chk.roads.items[i]["tags"].get("oneway") == "yes"
                  and chk.roads.items[i]["tags"].get("highway") in HALF_WIDTH
                  and chk.roads.items[i]["tags"].get("junction") not in ("roundabout", "circular")]
            near = collections.defaultdict(list)
            for i, kk in ow:
                it = chk.roads.items[i]
                a_, b_ = it["xy"][kk], it["xy"][kk + 1]
                dd, t = seg_point_dist(P, a_, b_)
                name = it["tags"].get("ref") or it["tags"].get("name") or ""
                if dd <= 25 and name:
                    q = (a_[0] + t * (b_[0] - a_[0]) - P[0], a_[1] + t * (b_[1] - a_[1]) - P[1])
                    near[name].append((q, (b_[0] - a_[0], b_[1] - a_[1])))
            between = any(q1[0] * q2[0] + q1[1] * q2[1] < 0 and v1[0] * v2[0] + v1[1] * v2[1] < 0
                          for lst in near.values() for q1, v1 in lst for q2, v2 in lst)
            if between:
                flags.append("median")
            for fl in flags:
                stats[fl] += 1
            stats["places"] += 1
            if flags:
                f.write(f"{row['id']}\t{','.join(flags)}\t{d:.1f}\t{hw}\t"
                        f"{(road['tags'].get('name') or road['tags'].get('ref') or '') if road else ''}\n")
    print(dict(stats), len(rings), "roundabouts")


if __name__ == "__main__":
    main()
