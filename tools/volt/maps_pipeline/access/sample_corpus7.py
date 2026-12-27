#!/usr/bin/env python3
"""Draws the access corpus 7 (400 sites, decision corpus of the destination study, DESTINATIONS_AUTO_ETUDE.md §11).

  sample_corpus7.py --packs DIR --confidence c.tsv ... --irve irve.csv --roads majroads.pbf --seed S \
      --depts 74,25,56,2B,18,52,93,40,31,04,49 --exclude c1.tsv ... c6.tsv --exclude_motorway corpus_motorway_v1.tsv \
      --out corpus7.tsv

Only the test departments are read. Any place within EXCLUDE_DEV_M (5 km) of a development site (corpora 1-6) is
excluded, as is any place within 300 m of an already drawn site. Complex strata are drawn first, in order, with at
most COMPLEX_CAP sites per department; then 200 control sites, an equal share per department, drawn at random among
all car destinations of the department (representative of the department's mix of categories and density classes).

Density class of a place (urban fabric around it), from the number of car destinations within 1 km in the same
packs: urbain >= 60, periurbain 10-59, rural < 10. Published per site, used to check the balance (not as quotas).

Complex strata (200):
  borne_privee 40       IRVE stations in a private parking open to the public (implantation_station)
  centre_commercial 35  shop.mall
  grande_surface 30     food.hypermarket, or shop.diy / shop.furniture of a brand
  aire_autoroute 30     mobility.fuel / mobility.rest_area within 150 m of a motorway, 2 km away from motorway corpus v1
  double_chaussee 30    car destination within 40 m of a one-way trunk, primary or secondary road
  station_urbaine 20    mobility.fuel of density class urbain, not near a motorway
  source_unique 15      car destination located by a single source (Overture BrightQuery or Sirene)"""

import argparse
import collections
import csv
import glob
import math
import os
import random
import sqlite3
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sample_corpus6 import CAR_CATS, MOTORWAY_AREA_M, MOTORWAY_M, TEMOIN, Roads, dist_m, norm  # noqa: E402

COMPLEX = [("borne_privee", 40), ("centre_commercial", 35), ("grande_surface", 30), ("aire_autoroute", 30),
           ("double_chaussee", 30), ("station_urbaine", 20), ("source_unique", 15)]
CONTROLS = 200
EXCLUDE_DEV_M = 5000.0
EXCLUDE_M = 300.0
DUAL_M = 40.0
COMPLEX_CAP = 30
DENSITY_R = 1000.0
URBAN, PERIURBAN = 60, 10
CELL = 0.01


class Grid:
    def __init__(self, pts, cell):
        self.cell = cell
        self.g = collections.defaultdict(list)
        for p in pts:
            self.g[(math.floor(p[0] / cell), math.floor(p[1] / cell))].append(p)

    def any_within(self, p, r):
        k = int(r / (self.cell * 60000)) + 1
        cy, cx = math.floor(p[0] / self.cell), math.floor(p[1] / self.cell)
        return any(dist_m(p, q) < r for dy in range(-k, k + 1) for dx in range(-k, k + 1)
                   for q in self.g.get((cy + dy, cx + dx), ()))

    def count_within(self, p, r):
        k = int(r / (self.cell * 60000)) + 1
        cy, cx = math.floor(p[0] / self.cell), math.floor(p[1] / self.cell)
        return sum(dist_m(p, q) < r for dy in range(-k, k + 1) for dx in range(-k, k + 1)
                   for q in self.g.get((cy + dy, cx + dx), ()))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", required=True, help="directory with places-FR-xx.sqlite (core layer)")
    ap.add_argument("--confidence", nargs="*", default=[], help="Places confidence TSVs (sid, n_pos, sources)")
    ap.add_argument("--irve", required=True)
    ap.add_argument("--roads", required=True)
    ap.add_argument("--seed", type=int, required=True)
    ap.add_argument("--depts", required=True)
    ap.add_argument("--exclude", nargs="*", default=[], help="development corpora (TSV with lat, lon)")
    ap.add_argument("--exclude_motorway")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    depts = a.depts.split(",")

    dev = []
    for p in a.exclude:
        for r in csv.DictReader((x for x in open(p) if not x.startswith("#")), delimiter="\t"):
            dev.append((float(r["lat"]), float(r["lon"])))
    dev_grid = Grid(dev, 0.05)
    mw_areas = []
    if a.exclude_motorway:
        for r in csv.DictReader((x for x in open(a.exclude_motorway) if not x.startswith("#")), delimiter="\t"):
            mw_areas.append((float(r["lat"]), float(r["lon"])))
    conf = {}
    for p in a.confidence:
        for r in csv.DictReader((x for x in open(p) if not x.startswith("#")), delimiter="\t"):
            conf[r["sid"]] = r

    places = []
    for d in depts:
        for pack in sorted(glob.glob(f"{a.packs}/places-FR-{d}.sqlite")):
            db = sqlite3.connect(pack)
            for sid, name, cat, city, lat, lon, brand in db.execute(
                    "SELECT sid, name, cat, city, lat, lon, brand FROM place WHERE cat IN (%s) ORDER BY sid"
                    % ",".join("?" * len(CAR_CATS)), sorted(CAR_CATS)):
                places.append({"id": sid, "name": name, "cat": cat, "city": city or "", "lat": lat, "lon": lon,
                               "dept": d, "brand": brand or ""})
    missing = [d for d in depts if not any(p["dept"] == d for p in places)]
    if missing:
        sys.exit(f"no packs for departments {missing}")
    dens_grid = Grid([(p["lat"], p["lon"]) for p in places], CELL)

    def density(pt):
        n = dens_grid.count_within(pt, DENSITY_R)
        return "urbain" if n >= URBAN else "periurbain" if n >= PERIURBAN else "rural"

    stations = {}
    for r in csv.DictReader(open(a.irve, encoding="utf-8")):
        impl = norm(r["implantation_station"])
        if not impl.startswith("Parking privé"):
            continue
        insee = (r["code_insee_commune"] or "").upper()
        dept = insee[:2]
        if dept not in depts or r["consolidated_is_lon_lat_correct"].lower() not in ("true", "1"):
            continue
        sid = "irve:" + r["id_station_itinerance"]
        if sid not in stations:
            stations[sid] = {"id": sid, "name": r["nom_station"], "cat": "irve:" + impl,
                             "city": r["consolidated_commune"], "lat": float(r["consolidated_latitude"]),
                             "lon": float(r["consolidated_longitude"]), "dept": dept}

    pts = [(p["lat"], p["lon"]) for p in places] + [(s["lat"], s["lon"]) for s in stations.values()]
    roads = Roads((min(q[0] for q in pts) - 0.1, min(q[1] for q in pts) - 0.1,
                   max(q[0] for q in pts) + 0.1, max(q[1] for q in pts) + 0.1))
    roads.apply_file(a.roads, locations=True)

    def near_motorway(p):
        return roads.near("motorway", (p["lat"], p["lon"]), MOTORWAY_M)

    def pool(stratum):
        if stratum == "borne_privee":
            return sorted(stations.values(), key=lambda s: s["id"])
        if stratum == "centre_commercial":
            return [p for p in places if p["cat"] == "shop.mall"]
        if stratum == "grande_surface":
            return [p for p in places if p["cat"] == "food.hypermarket"
                    or (p["cat"] in ("shop.diy", "shop.furniture") and p["brand"])]
        if stratum == "aire_autoroute":
            return [p for p in places if p["cat"] in ("mobility.fuel", "mobility.rest_area") and near_motorway(p)
                    and all(dist_m((p["lat"], p["lon"]), m) > MOTORWAY_AREA_M for m in mw_areas)]
        if stratum == "double_chaussee":
            return [p for p in places if p["cat"] in TEMOIN and roads.near("dual", (p["lat"], p["lon"]), DUAL_M)]
        if stratum == "station_urbaine":
            return [p for p in places if p["cat"] == "mobility.fuel" and not near_motorway(p)
                    and density((p["lat"], p["lon"])) == "urbain"]
        if stratum == "source_unique":
            return [p for p in places if p["cat"] in TEMOIN and conf.get(p["id"], {}).get("n_pos") == "1"
                    and conf[p["id"]].get("sources") in ("Overture (BrightQuery)", "Sirene")]
        raise ValueError(stratum)

    rng = random.Random(a.seed)
    picked, by_dept = [], collections.Counter()
    taken_ids = set()

    def free(p):
        pt = (p["lat"], p["lon"])
        return p["id"] not in taken_ids and not dev_grid.any_within(pt, EXCLUDE_DEV_M) and not any(
            dist_m(pt, (q["lat"], q["lon"])) < EXCLUDE_M for q in picked)

    def take(p, stratum):
        picked.append(dict(p, stratum=stratum, density=density((p["lat"], p["lon"]))))
        taken_ids.add(p["id"])
        by_dept[p["dept"]] += 1

    for stratum, quota in COMPLEX:
        P = pool(stratum)
        rng.shuffle(P)
        n = 0
        for p in P:
            if n >= quota:
                break
            if by_dept[p["dept"]] >= COMPLEX_CAP or not free(p):
                continue
            take(p, stratum)
            n += 1
        print(stratum, f"{n}/{quota}", "pool", len(P))
    share = {d: CONTROLS // len(depts) + (i < CONTROLS % len(depts)) for i, d in enumerate(depts)}
    for d in depts:
        P = [p for p in places if p["dept"] == d]
        rng.shuffle(P)
        n = 0
        for p in P:
            if n >= share[d]:
                break
            if not free(p):
                continue
            take(p, "temoin")
            n += 1
        print("temoin", d, f"{n}/{share[d]}", "pool", len(P))
    with open(a.out, "w") as f:
        f.write("id\tgroup\tstratum\tdensity\tname\tcategory\tdept\tcity\tlat\tlon\n")
        for p in picked:
            f.write(f"{p['id']}\tseed{a.seed}\t{p['stratum']}\t{p['density']}\t{p['name']}\t{p['cat']}\t{p['dept']}\t"
                    f"{p['city']}\t{p['lat']}\t{p['lon']}\n")
    print(len(picked), "sites", dict(sorted(by_dept.items())), dict(collections.Counter(p["density"] for p in picked)))


if __name__ == "__main__":
    main()
