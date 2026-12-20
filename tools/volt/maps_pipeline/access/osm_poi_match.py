#!/usr/bin/env python3
"""Finds the OpenStreetMap object Organic Maps itself would route to for each place.

  osm_poi_match.py --osm hdf.osm.pbf --places corpus.tsv --out osm_targets.tsv [--radius 400]

Organic Maps routes to the point of the OSM feature (node, or the centre of the
building/area). For each place (id, name, category, lat, lon) we keep the nearest
OSM object within --radius whose name or brand shares a significant word with the
place name; for charging and fuel without a name match, the nearest
amenity=charging_station / amenity=fuel within 150 m. Output is a --reach input
(kind=om_poi) plus the matched OSM id and name."""

import argparse
import csv
import math
import re
import unicodedata

import osmium

STOP = {"de", "du", "la", "le", "les", "des", "et", "sa", "sas", "sarl", "france", "station", "centre", "d", "l",
        "a", "au", "aux", "en", "sur", "super", "market", "express", "city", "contact", "relais", "restaurant"}
POI_KEYS = ("shop", "amenity", "tourism", "leisure", "office", "craft", "healthcare")


def words(s):
    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode().lower()
    return {w for w in re.split(r"[^a-z0-9]+", s) if len(w) > 2 and w not in STOP}


def dist(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * k)


class H(osmium.SimpleHandler):
    def __init__(self, places, radius):
        super().__init__()
        self.places = places
        self.radius = radius
        self.cells = {}
        for p in places:
            for i in (-1, 0, 1):
                for j in (-1, 0, 1):
                    self.cells.setdefault((math.floor(p["lat"] / 0.01) + i, math.floor(p["lon"] / 0.01) + j), []).append(p)
        self.found = {}

    def consider(self, osm_id, tags, lat, lon):
        if not any(k in tags for k in POI_KEYS):
            return
        cand = self.cells.get((math.floor(lat / 0.01), math.floor(lon / 0.01)))
        if not cand:
            return
        name = " ".join(filter(None, (tags.get("name"), tags.get("brand"), tags.get("operator"))))
        w = words(name)
        for p in cand:
            d = dist((p["lat"], p["lon"]), (lat, lon))
            if d > self.radius:
                continue
            amen = tags.get("amenity")
            score = None
            if w & p["words"]:
                score = d
            elif p["category"] == "mobility.ev_charging" and amen == "charging_station" and d <= 150:
                score = d + 1000
            elif p["category"] == "mobility.fuel" and amen == "fuel" and d <= 150:
                score = d + 1000
            if score is not None and (p["id"] not in self.found or score < self.found[p["id"]][0]):
                self.found[p["id"]] = (score, osm_id, tags.get("name") or tags.get("brand") or "", lat, lon, d)

    def node(self, n):
        if n.tags and n.location.valid():
            self.consider(f"n{n.id}", {t.k: t.v for t in n.tags}, n.location.lat, n.location.lon)

    def way(self, w):
        tags = {t.k: t.v for t in w.tags}
        if not any(k in tags for k in POI_KEYS) or not w.is_closed():
            return
        try:
            pts = [(n.location.lat, n.location.lon) for n in w.nodes][:-1]
        except osmium.InvalidLocationError:
            return
        if pts:
            self.consider(f"w{w.id}", tags, sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--osm", required=True)
    ap.add_argument("--places", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--radius", type=float, default=400)
    a = ap.parse_args()
    places = []
    for r in csv.DictReader(open(a.places), delimiter="\t"):
        places.append({"id": r["id"], "name": r["name"], "category": r["category"], "dept": r.get("dept", ""),
                       "lat": float(r["lat"]), "lon": float(r["lon"]), "words": words(r["name"])})
    h = H(places, a.radius)
    h.apply_file(a.osm, locations=True, idx="flex_mem")
    with open(a.out, "w") as f:
        f.write("id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\tosm_id\tosm_name\tpin_to_osm_m\n")
        for p in places:
            if p["id"] in h.found:
                _, oid, name, lat, lon, d = h.found[p["id"]]
                f.write(f"{p['id']}\t{p['category']}\t{p['dept']}\tom_poi\t0\t1\t{lat:.7f}\t{lon:.7f}\t{oid}\t{name}\t{d:.0f}\n")
    print(len(h.found), "of", len(places), "places matched to an OSM object")


if __name__ == "__main__":
    main()
