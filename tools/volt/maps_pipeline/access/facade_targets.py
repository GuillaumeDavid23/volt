#!/usr/bin/env python3
"""Customer-façade destinations (study rule, not applied by default).

  facade_targets.py --in in_pin.tsv --context ctx.pkl --osm hdf.osm.pbf --out_dir facade/

When the pin is not within 15 m of a public street (service roads do not count: a shop
fronting a street already arrives there) and lies in (or within 10 m of) a building of at least 300 m² that has an
amenity=parking polygon open to the public within 25 m, the façade facing the largest of
those parkings is taken as the customer side. The destination becomes the nearest public
service road (parking aisle included, drive-through excluded) to the middle of that façade,
within 60 m, if it is not the road the pin already snaps to (15 m). Other places keep the pin.

Report ACCES_DESTINATIONS_CAMPAGNE2.md §13: on corpora 1-4 (all already used, so
development data, and the street-front exclusion was added after seeing three losses there)
it gives 5 gains and 0 losses (C2-C4 random: 108 -> 112 of 130). On the pre-registered corpus 5
it gave 0 gain and 1 loss (§13): not retained, kept as a study tool only.

Writes <out_dir>/in_facade.tsv and pins_facade.tsv (only the places where the rule fires,
--reach and campaign2.py --pins formats) and facade.log."""

import argparse
import collections
import csv
import math
import os
import pickle
import sys

import osmium

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import Checker, inside, no_access, seg_point_dist, xy  # noqa: E402
from parking_targets import centroid, nearest_on, public_car_road, to_ll  # noqa: E402

MIN_BUILDING_M2 = 300
PARKING_GAP_M = 25
ROAD_RADIUS_M = 60
SAME_ROAD_M = 15
STREET_FRONT_M = 15
GRID = 50.0


def area(ring):
    return abs(sum(ring[k][0] * ring[k + 1][1] - ring[k + 1][0] * ring[k][1] for k in range(len(ring) - 1))) / 2


def ring_dist(ring, p):
    return min(seg_point_dist(p, ring[k], ring[k + 1])[0] for k in range(len(ring) - 1))


def ring_gap(a, b):
    return min(min(ring_dist(a, p) for p in b), min(ring_dist(b, p) for p in a))


class Buildings(osmium.SimpleHandler):
    def __init__(self, points):
        super().__init__()
        self.cells = {(math.floor(p[0] / 0.002), math.floor(p[1] / 0.003)) for p in points}
        self.grid = collections.defaultdict(list)

    def near(self, p):
        a, b = math.floor(p[0] / 0.002), math.floor(p[1] / 0.003)
        return any((a + x, b + y) in self.cells for x in (-1, 0, 1) for y in (-1, 0, 1))

    def area(self, a):
        if not a.tags.get("building"):
            return
        for ring in a.outer_rings():
            try:
                pts = [(n.lat, n.lon) for n in ring]
            except osmium.InvalidLocationError:
                continue
            if len(pts) < 4 or not self.near(pts[0]):
                continue
            b = {"id": a.orig_id(), "xy": [xy(*p) for p in pts]}
            xs, ys = [p[0] for p in b["xy"]], [p[1] for p in b["xy"]]
            for cx in range(int(min(xs) // GRID), int(max(xs) // GRID) + 1):
                for cy in range(int(min(ys) // GRID), int(max(ys) // GRID) + 1):
                    self.grid[(cx, cy)].append(b)

    def of(self, P):
        best = (None, 1e18)
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for b in self.grid.get((int(P[0] // GRID) + dx, int(P[1] // GRID) + dy), ()):
                    if inside(b["xy"], P):
                        return b
                    d = ring_dist(b["xy"], P)
                    if d <= 10 and d < best[1]:
                        best = (b, d)
        return best[0]


def facade_service_road(road):
    t = road["tags"]
    return public_car_road(road) and t.get("highway") == "service" and t.get("service") != "drive-through"


def target(chk, blds, pin):
    P = xy(*pin)
    d, road, _ = chk.roads.closest(P, STREET_FRONT_M, public_car_road)
    if road is not None and road["tags"].get("highway") != "service":
        return None, f"street_front {d:.0f} m"  # shop front on a street: the pin already arrives there
    b = blds.of(P)
    if b is None or area(b["xy"]) < MIN_BUILDING_M2:
        return None, "no_building"
    parks = {}
    for i, _ in chk.parkings.around(P, 300):
        pk = chk.parkings.items[i]
        if i not in parks and len(pk["xy"]) > 3 and not no_access(pk["tags"]) and \
                ring_gap(b["xy"], pk["xy"]) <= PARKING_GAP_M:
            parks[i] = pk
    if not parks:
        return None, "no_parking"
    pk = max(parks.values(), key=lambda p: area(p["xy"]))
    C = centroid(pk["xy"])
    best = (1e18, None)
    for k in range(len(b["xy"]) - 1):
        d, t = seg_point_dist(C, b["xy"][k], b["xy"][k + 1])
        if d < best[0]:
            (x1, y1), (x2, y2) = b["xy"][k], b["xy"][k + 1]
            best = (d, (x1 + t * (x2 - x1), y1 + t * (y2 - y1)))
    F = best[1]
    _, road, k = chk.roads.closest(F, ROAD_RADIUS_M, facade_service_road)
    if road is None:
        return None, "no_service_road"
    T = nearest_on(road, k, F)
    _, proad, pk_ = chk.roads.closest(P, ROAD_RADIUS_M, public_car_road)
    if proad is not None and math.dist(nearest_on(proad, pk_, P), T) < SAME_ROAD_M:
        return None, "same_road"
    return to_ll(T), f"{road['tags'].get('highway')}-{road['tags'].get('service', '')} shift {math.dist(T, P):.0f} m"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="inp", required=True, help="--reach input with the pins (start columns kept)")
    ap.add_argument("--context", required=True)
    ap.add_argument("--osm", required=True, help="OSM extract for the buildings")
    ap.add_argument("--out_dir", required=True)
    a = ap.parse_args()
    os.makedirs(a.out_dir, exist_ok=True)
    rows = list(csv.DictReader(open(a.inp), delimiter="\t"))
    blds = Buildings([(float(r["lat"]), float(r["lon"])) for r in rows])
    blds.apply_file(a.osm, locations=True, idx="flex_mem")
    chk = Checker(pickle.load(open(a.context, "rb")))
    with open(os.path.join(a.out_dir, "in_facade.tsv"), "w") as fi, \
            open(os.path.join(a.out_dir, "pins_facade.tsv"), "w") as fp, \
            open(os.path.join(a.out_dir, "facade.log"), "w") as log:
        fi.write("\t".join(rows[0].keys()) + "\n")
        fp.write("id\told_ids\tname\tlat\tlon\n")
        for r in rows:
            t, why = target(chk, blds, (float(r["lat"]), float(r["lon"])))
            log.write(f"{r['id']}\t{'fires' if t else 'keeps pin'}\t{why}\n")
            if t:
                r = dict(r, lat=f"{t[0]:.7f}", lon=f"{t[1]:.7f}")
                fi.write("\t".join(r.values()) + "\n")
                fp.write(f"{r['id']}\t{r['id']}\tfacade\t{r['lat']}\t{r['lon']}\n")


if __name__ == "__main__":
    main()
