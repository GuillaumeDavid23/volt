#!/usr/bin/env python3
"""Extracts the OSM context needed by the destination checks around a set of points.

  osm_context.py --osm hdf.osm.pbf --points pins.tsv --out context.pkl [--radius 600]

Keeps, within --radius of a point: car roads (with highway, oneway, access,
motor_vehicle, service, name, ref), barrier nodes, linear barriers (fence, wall,
hedge, guard rail, jersey barrier, retaining wall), railways, rivers and
canals, and amenity=parking areas (closed ways and multipolygon relations). Coordinates are WGS84 (lat, lon)."""

import argparse
import csv
import math
import pickle

import osmium

CAR_ROADS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
             "living_street", "service", "motorway_link", "trunk_link", "primary_link", "secondary_link",
             "tertiary_link", "road", "track", "pedestrian"}
LINEAR = {"fence", "wall", "hedge", "guard_rail", "jersey_barrier", "retaining_wall", "city_wall", "kerb"}
ROAD_TAGS = ("highway", "oneway", "access", "motor_vehicle", "motorcar", "vehicle", "service", "name", "ref",
             "junction", "barrier")
CELL = 0.01


def cells_around(lat, lon, radius_m):
    dlat = radius_m / 111320.0
    dlon = dlat / math.cos(math.radians(lat))
    out = set()
    for i in range(math.floor((lat - dlat) / CELL), math.floor((lat + dlat) / CELL) + 1):
        for j in range(math.floor((lon - dlon) / CELL), math.floor((lon + dlon) / CELL) + 1):
            out.add((i, j))
    return out


class Handler(osmium.SimpleHandler):
    def __init__(self, cells):
        super().__init__()
        self.cells = cells
        self.roads, self.linear, self.parkings, self.barriers = [], [], [], []

    def near(self, lat, lon):
        return (math.floor(lat / CELL), math.floor(lon / CELL)) in self.cells

    def node(self, n):
        b = n.tags.get("barrier")
        if b and n.location.valid() and self.near(n.location.lat, n.location.lon):
            self.barriers.append({"id": n.id, "lat": n.location.lat, "lon": n.location.lon,
                                  "tags": {k: v for k, v in n.tags}})

    def way(self, w):
        t = w.tags
        hw, bar, rw, ww = t.get("highway"), t.get("barrier"), t.get("railway"), t.get("waterway")
        park = t.get("amenity") == "parking" or t.get("parking") is not None and t.get("amenity") == "parking"
        if not (hw in CAR_ROADS or bar in LINEAR or rw in ("rail", "light_rail", "tram") or
                ww in ("river", "canal", "stream") or park):
            return
        try:
            pts = [(n.location.lat, n.location.lon) for n in w.nodes]
        except osmium.InvalidLocationError:
            return
        if not pts or not any(self.near(*p) for p in pts):
            return
        if hw in CAR_ROADS:
            self.roads.append({"id": w.id, "pts": pts, "tags": {k: t.get(k) for k in ROAD_TAGS if t.get(k)},
                               "nodes": [n.ref for n in w.nodes]})
        elif park:
            self.parkings.append({"id": w.id, "pts": pts, "tags": {k: v for k, v in t}})
        else:
            kind = bar or ("railway" if rw else "waterway")
            self.linear.append({"id": w.id, "pts": pts, "kind": kind, "tags": {k: v for k, v in t}})

    def area(self, a):
        # Car parks mapped as multipolygon relations (closed ways are already taken by way()).
        if a.from_way() or a.tags.get("amenity") != "parking":
            return
        for ring in a.outer_rings():
            try:
                pts = [(n.lat, n.lon) for n in ring]
            except osmium.InvalidLocationError:
                continue
            if pts and any(self.near(*p) for p in pts):
                self.parkings.append({"id": a.orig_id(), "pts": pts, "tags": {k: v for k, v in a.tags},
                                      "relation": True})


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--osm", required=True)
    ap.add_argument("--points", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--radius", type=float, default=600)
    a = ap.parse_args()
    cells = set()
    for r in csv.DictReader(open(a.points), delimiter="\t"):
        cells |= cells_around(float(r["lat"]), float(r["lon"]), a.radius)
    h = Handler(cells)
    h.apply_file(a.osm, locations=True, idx="flex_mem")
    with open(a.out, "wb") as f:
        pickle.dump({"roads": h.roads, "linear": h.linear, "parkings": h.parkings, "barriers": h.barriers}, f)
    print(len(h.roads), "roads", len(h.linear), "linear", len(h.parkings), "parkings", len(h.barriers), "barriers")


if __name__ == "__main__":
    main()
