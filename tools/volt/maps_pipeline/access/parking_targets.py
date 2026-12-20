#!/usr/bin/env python3
"""Customer-parking destinations for places whose arrival stays on the street.

  parking_targets.py --places places-ours.tsv --pins pins.tsv --context ctx.pkl --out targets.tsv
  parking_targets.py --all_places places.tsv --context ctx.pkl --out parking_gates.tsv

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


def parking_gate(chk, pin):
    """(parking, centroid xy, gate xy or None) for the customer parking nearest to the pin, or None."""
    P = xy(*pin)
    parks = chk.place(pin)["parkings"]
    if not parks:
        return None
    pk = min(parks, key=lambda p: chk.parking_dist(p, P))
    ring = pk["xy"] if pk["xy"][0] == pk["xy"][-1] else pk["xy"] + [pk["xy"][0]]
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
    return pk, centroid(ring), best[1] if best else None


def road_between(chk, a, b):
    """True when a car road (not touching a) crosses segment a-b."""
    for r in chk.roads.crossing(a, b):
        if r["tags"].get("highway") in WEAK_ROADS:
            continue
        if any(math.hypot(q[0] - a[0], q[1] - a[1]) < 3 for q in r["xy"]):
            continue
        return True
    return False


def all_places(a, chk):
    """Gate for every place with a customer parking, whatever its routed arrival."""
    n = 0
    with open(a.out, "w") as f:
        f.write("id\tlat\tlon\tgate_to_pin_m\troad_between\tpin_road_in_parking\tparking_osm_id\n")
        for r in csv.DictReader(open(a.all_places), delimiter="\t"):
            pin = (float(r["lat"]), float(r["lon"]))
            res = parking_gate(chk, pin)
            if not res or res[2] is None:
                continue
            pk, _, g = res
            P = xy(*pin)
            # Arrival proxy: the nearest car road to the pin; when it already runs in the parking,
            # the measured gain does not apply (routing to the pin reaches the parking).
            d, road, k = chk.roads.closest(P, 150, lambda x: x["tags"].get("highway") not in WEAK_ROADS)
            in_park = False
            if road:
                (x1, y1), (x2, y2) = road["xy"][k], road["xy"][k + 1]
                vx, vy = x2 - x1, y2 - y1
                L = vx * vx + vy * vy
                t = 0 if L == 0 else max(0.0, min(1.0, ((P[0] - x1) * vx + (P[1] - y1) * vy) / L))
                in_park = chk.parking_dist(pk, (x1 + t * vx, y1 + t * vy)) <= 15
            lat, lon = to_ll(g)
            f.write(f"{r['id']}\t{lat:.7f}\t{lon:.7f}\t{math.hypot(g[0] - P[0], g[1] - P[1]):.0f}\t"
                    f"{int(road_between(chk, g, P))}\t{int(in_park)}\tw{pk['id']}\n")
            n += 1
    print(n, "places with a parking gate")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--places", help="places-<label>.tsv of campaign2.py (measurement mode)")
    ap.add_argument("--pins")
    ap.add_argument("--all_places", help="TSV id, lat, lon: gate for every place (delivery mode)")
    ap.add_argument("--context", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    chk = Checker(pickle.load(open(a.context, "rb")))
    if a.all_places:
        return all_places(a, chk)
    pins = {r["id"]: r for r in csv.DictReader(open(a.pins), delimiter="\t")}
    n = gates = 0
    with open(a.out, "w") as f:
        f.write("id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\n")
        for r in csv.DictReader(open(a.places), delimiter="\t"):
            findings = r.get("findings") or ""
            if r["mode"] != "pin" or "parking_not_reached" not in findings:
                continue
            pin = (float(pins[r["id"]]["lat"]), float(pins[r["id"]]["lon"]))
            res = parking_gate(chk, pin)
            if not res:
                continue
            _, c, g = res
            dept = r["id"].split(":")[1].split("-")[1]
            f.write(f"{r['id']}\t{r['category']}\t{dept}\tparking_centre\t0\t1\t%.7f\t%.7f\n" % to_ll(c))
            n += 1
            if g:
                gates += 1
                f.write(f"{r['id']}\t{r['category']}\t{dept}\tparking_gate\t0\t1\t%.7f\t%.7f\n" % to_ll(g))
    print(n, "places with a parking target,", gates, "with a gate")


if __name__ == "__main__":
    main()
