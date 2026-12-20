#!/usr/bin/env python3
"""Customer-parking destinations for places whose arrival stays on the street.

  parking_targets.py --places places-ours.tsv --pins pins.tsv --context ctx.pkl --out targets.tsv

For each place (pin mode) flagged parking_not_reached by campaign2.py, takes the
amenity=parking polygon (public or customers, within 60 m of the pin) nearest to
the pin and writes two --reach targets:
  parking_centre  centroid of the polygon;
  parking_gate    where a car road open to the public crosses the polygon outline,
                  nearest to the pin (absent when no road enters the parking in OSM).
Both rules are fixed before measuring; the hand-surveyed corpus is never used to
choose between them."""

import argparse
import csv
import math
import os
import pickle
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import FAST, WEAK_ROADS, Checker, cross, no_access, xy  # noqa: E402

KX = xy(0, 1)[0]


def to_ll(p):
    return p[1] / 111320.0, p[0] / KX


def centroid(ring):
    a = cx = cy = 0.0
    for k in range(len(ring) - 1):
        (x1, y1), (x2, y2) = ring[k], ring[k + 1]
        c = x1 * y2 - x2 * y1
        a += c
        cx += (x1 + x2) * c
        cy += (y1 + y2) * c
    if abs(a) < 1e-6:
        return sum(p[0] for p in ring) / len(ring), sum(p[1] for p in ring) / len(ring)
    return cx / (3 * a), cy / (3 * a)


def seg_intersection(p1, p2, q1, q2):
    d = (p2[0] - p1[0]) * (q2[1] - q1[1]) - (p2[1] - p1[1]) * (q2[0] - q1[0])
    if abs(d) < 1e-9:
        return None
    t = ((q1[0] - p1[0]) * (q2[1] - q1[1]) - (q1[1] - p1[1]) * (q2[0] - q1[0])) / d
    return p1[0] + t * (p2[0] - p1[0]), p1[1] + t * (p2[1] - p1[1])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--places", required=True)
    ap.add_argument("--pins", required=True)
    ap.add_argument("--context", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    pins = {r["id"]: r for r in csv.DictReader(open(a.pins), delimiter="\t")}
    chk = Checker(pickle.load(open(a.context, "rb")))
    n = gates = 0
    with open(a.out, "w") as f:
        f.write("id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\n")
        for r in csv.DictReader(open(a.places), delimiter="\t"):
            findings = r.get("findings") or ""
            if r["mode"] != "pin" or "parking_not_reached" not in findings:
                continue
            pin = (float(pins[r["id"]]["lat"]), float(pins[r["id"]]["lon"]))
            P = xy(*pin)
            parks = chk.place(pin)["parkings"]
            if not parks:
                continue
            pk = min(parks, key=lambda p: chk.parking_dist(p, P))
            ring = pk["xy"] if pk["xy"][0] == pk["xy"][-1] else pk["xy"] + [pk["xy"][0]]
            dept = r["id"].split(":")[1].split("-")[1]
            c = centroid(ring)
            f.write(f"{r['id']}\t{r['category']}\t{dept}\tparking_centre\t0\t1\t%.7f\t%.7f\n" % to_ll(c))
            n += 1
            best = None
            for k in range(len(ring) - 1):
                for road in chk.roads.crossing(ring[k], ring[k + 1]):
                    t = road["tags"]
                    if t.get("highway") in FAST or t.get("highway") in WEAK_ROADS or no_access(t):
                        continue
                    for i in range(len(road["xy"]) - 1):
                        if cross(ring[k], ring[k + 1], road["xy"][i], road["xy"][i + 1]):
                            g = seg_intersection(ring[k], ring[k + 1], road["xy"][i], road["xy"][i + 1])
                            if g:
                                d = math.hypot(g[0] - P[0], g[1] - P[1])
                                if best is None or d < best[0]:
                                    best = (d, g)
            if best:
                gates += 1
                f.write(f"{r['id']}\t{r['category']}\t{dept}\tparking_gate\t0\t1\t%.7f\t%.7f\n" % to_ll(best[1]))
    print(n, "places with a parking target,", gates, "with a gate")


if __name__ == "__main__":
    main()
