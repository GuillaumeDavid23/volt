#!/usr/bin/env python3
"""Draws the stratified access corpus 6 (study of car destination quality, DESTINATIONS_AUTO_ETUDE.md §6).

  sample_corpus6.py --packs DIR --confidence a.tsv b.tsv --irve irve.csv --roads majroads.pbf \
      --seed 20261225 --exclude c1.tsv ... --exclude_motorway corpus_motorway_v1.tsv --out corpus6.tsv

Strata are drawn in the order below; a site taken by one stratum is not drawn again. Places within 300 m of an
earlier corpus site or of an already drawn site are skipped, and no department gets more than DEPT_CAP sites.
- grande_surface   15: food.hypermarket, or shop.diy / shop.furniture of a brand (big-box stores)
- centre_commercial 15: shop.mall
- aire_autoroute   10: mobility.fuel or mobility.rest_area within 150 m of a motorway, 2 km away from the
                       motorway corpus v1 areas
- borne_privee     15: IRVE stations in a private parking (implantation_station), position of the station
- double_chaussee  15: car destination whose pin lies within 40 m of a one-way trunk, primary or secondary road
- source_unique    15: car destination located by a single source, Overture (BrightQuery) or Sirene alone
- temoin           50: same category quotas as corpora 2-5, any department
Roads come from OSM (highway=motorway|trunk|primary|secondary ways, with node locations)."""

import argparse
import collections
import csv
import glob
import math
import random
import sqlite3

import osmium

TEMOIN = {"food.supermarket": 8, "food.hypermarket": 4, "food.fast_food": 8, "mobility.fuel": 8,
          "mobility.ev_charging": 6, "shop.diy": 4, "shop.garden": 2, "shop.furniture": 2, "shop.sports": 2,
          "food.restaurant": 6}
CAR_CATS = set(TEMOIN) | {"shop.mall", "mobility.rest_area"}
STRATA = [("grande_surface", 15), ("centre_commercial", 15), ("aire_autoroute", 10), ("borne_privee", 15),
          ("double_chaussee", 15), ("source_unique", 15), ("temoin", 50)]
EXCLUDE_M = 300.0
MOTORWAY_M = 150.0
MOTORWAY_AREA_M = 2000.0
DUAL_M = 40.0
CELL = 0.01


def dist_m(a, b):
    dy = (a[0] - b[0]) * 111320.0
    dx = (a[1] - b[1]) * 111320.0 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def seg_dist_m(p, a, b):
    k = math.cos(math.radians(p[0]))
    px, py = p[1] * k * 111320.0, p[0] * 111320.0
    ax, ay, bx, by = a[1] * k * 111320.0, a[0] * 111320.0, b[1] * k * 111320.0, b[0] * 111320.0
    dx, dy = bx - ax, by - ay
    t = 0.0 if dx == dy == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)))
    return math.hypot(px - ax - t * dx, py - ay - t * dy)


class Roads(osmium.SimpleHandler):
    """Segments of motorways and of one-way major roads, in a grid of CELL degrees."""

    def __init__(self, bbox):
        super().__init__()
        self.bbox = bbox
        self.grid = {"motorway": collections.defaultdict(list), "dual": collections.defaultdict(list)}

    def way(self, w):
        hw = w.tags.get("highway")
        if hw == "motorway":
            kind = "motorway"
        elif hw in ("trunk", "primary", "secondary") and w.tags.get("oneway") in ("yes", "-1"):
            kind = "dual"
        else:
            return
        try:
            pts = [(n.location.lat, n.location.lon) for n in w.nodes]
        except osmium.InvalidLocationError:
            return
        s, wst, n, e = self.bbox
        for a, b in zip(pts, pts[1:]):
            if not (s <= a[0] <= n and wst <= a[1] <= e):
                continue
            self.grid[kind][(math.floor(a[0] / CELL), math.floor(a[1] / CELL))].append((a, b))

    def near(self, kind, p, r):
        g = self.grid[kind]
        cy, cx = math.floor(p[0] / CELL), math.floor(p[1] / CELL)
        return min((seg_dist_m(p, a, b) for dy in (-1, 0, 1) for dx in (-1, 0, 1)
                    for a, b in g.get((cy + dy, cx + dx), ())), default=1e9) <= r


def norm(s):
    return s.replace("ŕ", "à").replace("ā", "à").replace("č", "è").replace("Ź", "è")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", required=True, help="directory with places-FR-xx.sqlite (core layer)")
    ap.add_argument("--confidence", nargs="+", required=True, help="Places confidence TSVs (sid, n_pos, sources)")
    ap.add_argument("--irve", required=True, help="IRVE consolidated static CSV (schema 2.3.1)")
    ap.add_argument("--roads", required=True, help="OSM extract of motorway/trunk/primary/secondary ways")
    ap.add_argument("--seed", type=int, required=True)
    ap.add_argument("--exclude", nargs="*", default=[], help="earlier corpora (TSV with id, lat, lon)")
    ap.add_argument("--exclude_motorway", help="motorway corpus v1 (area, lat, lon)")
    ap.add_argument("--dept_cap", type=int, default=12)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()

    old = []
    for p in a.exclude:
        for r in csv.DictReader((x for x in open(p) if not x.startswith("#")), delimiter="\t"):
            old.append((float(r["lat"]), float(r["lon"])))
    mw_areas = []
    if a.exclude_motorway:
        for r in csv.DictReader((x for x in open(a.exclude_motorway) if not x.startswith("#")), delimiter="\t"):
            mw_areas.append((float(r["lat"]), float(r["lon"])))

    conf = {}
    for p in a.confidence:
        for r in csv.DictReader((x for x in open(p) if not x.startswith("#")), delimiter="\t"):
            conf[r["sid"]] = r

    places, depts = [], set()
    for pack in sorted(glob.glob(f"{a.packs}/places-FR-*.sqlite")):
        if "places-osm" in pack:
            continue
        db = sqlite3.connect(pack)
        for sid, name, cat, city, lat, lon, brand in db.execute(
                "SELECT sid, name, cat, city, lat, lon, brand FROM place WHERE cat IN (%s) ORDER BY sid"
                % ",".join("?" * len(CAR_CATS)), sorted(CAR_CATS)):
            dept = sid.split(":")[1].split("-")[1]
            depts.add(dept)
            places.append({"id": sid, "name": name, "cat": cat, "city": city or "", "lat": lat, "lon": lon,
                           "dept": dept, "brand": brand or ""})
    stations = {}
    for r in csv.DictReader(open(a.irve, encoding="utf-8")):
        impl = norm(r["implantation_station"])
        if not impl.startswith("Parking privé"):
            continue
        insee = r["code_insee_commune"] or ""
        dept = insee[:2]
        if dept not in depts or r["consolidated_is_lon_lat_correct"].lower() not in ("true", "1"):
            continue
        sid = "irve:" + r["id_station_itinerance"]
        if sid in stations:
            continue
        stations[sid] = {"id": sid, "name": r["nom_station"], "cat": "irve:" + impl, "city": r["consolidated_commune"],
                         "lat": float(r["consolidated_latitude"]), "lon": float(r["consolidated_longitude"]),
                         "dept": dept, "access": norm(r["condition_acces"])}

    lats = [p["lat"] for p in places]
    lons = [p["lon"] for p in places]
    roads = Roads((min(lats) - 0.1, min(lons) - 0.1, max(lats) + 0.1, max(lons) + 0.1))
    roads.apply_file(a.roads, locations=True)

    def candidates(stratum):
        if stratum == "grande_surface":
            return [p for p in places if p["cat"] == "food.hypermarket"
                    or (p["cat"] in ("shop.diy", "shop.furniture") and p["brand"])]
        if stratum == "centre_commercial":
            return [p for p in places if p["cat"] == "shop.mall"]
        if stratum == "aire_autoroute":
            return [p for p in places if p["cat"] in ("mobility.fuel", "mobility.rest_area")
                    and roads.near("motorway", (p["lat"], p["lon"]), MOTORWAY_M)
                    and all(dist_m((p["lat"], p["lon"]), m) > MOTORWAY_AREA_M for m in mw_areas)]
        if stratum == "borne_privee":
            return sorted(stations.values(), key=lambda s: s["id"])
        if stratum == "double_chaussee":
            return [p for p in places if p["cat"] in TEMOIN and roads.near("dual", (p["lat"], p["lon"]), DUAL_M)]
        if stratum == "source_unique":
            out = []
            for p in places:
                c = conf.get(p["id"])
                if p["cat"] in TEMOIN and c and c["n_pos"] == "1" and c["sources"] in ("Overture (BrightQuery)",
                                                                                    "Sirene"):
                    out.append(p)
            return out
        return [p for p in places if p["cat"] in TEMOIN]

    rng = random.Random(a.seed)
    picked, by_dept = [], collections.Counter()
    for stratum, quota in STRATA:
        pool = candidates(stratum)
        rng.shuffle(pool)
        taken = collections.Counter()
        n = 0
        for p in pool:
            if n >= quota:
                break
            if by_dept[p["dept"]] >= a.dept_cap or any(q["id"] == p["id"] for q in picked):
                continue
            if stratum == "temoin" and taken[p["cat"]] >= TEMOIN[p["cat"]]:
                continue
            pt = (p["lat"], p["lon"])
            if any(dist_m(pt, o) < EXCLUDE_M for o in old) or any(
                    dist_m(pt, (q["lat"], q["lon"])) < EXCLUDE_M for q in picked):
                continue
            picked.append(dict(p, stratum=stratum))
            taken[p["cat"]] += 1
            by_dept[p["dept"]] += 1
            n += 1
        print(stratum, f"{n}/{quota}", "pool", len(pool))
    with open(a.out, "w") as f:
        f.write("id\tgroup\tstratum\tname\tcategory\tdept\tcity\tlat\tlon\n")
        for p in picked:
            f.write(f"{p['id']}\tseed{a.seed}\t{p['stratum']}\t{p['name']}\t{p['cat']}\t{p['dept']}\t{p['city']}\t"
                    f"{p['lat']}\t{p['lon']}\n")
    print(len(picked), "sites,", len(by_dept), "departments", dict(sorted(by_dept.items())))


if __name__ == "__main__":
    main()
