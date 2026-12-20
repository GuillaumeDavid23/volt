#!/usr/bin/env python3
"""DEVELOPMENT corpus for VoltNav Places: the one to look at, debug and tune on. Distinct from the frozen holdout
(bench/holdout_80_62.tsv): other seed, and no place that the holdout expects (same OSM position) is reused.

Usage: make_dev_corpus.py OSM_PKL COMMUNES.parquet HOLDOUT.tsv OUT.tsv [SEED]

Two families, tagged gen=0 / gen=1 in the note column (run_bench.py --by gen):
  nominatif (gen=0): nom, nom_faute, enseigne (as in the holdout)
  generique (gen=1): categorie  = everyday word + town (any place of that kind within nearest + 1 km)
                     autour     = everyday word alone, user somewhere in the commune (nearest + 500 m)
The generic words cover what drivers ask for without a name: parking, rest area, toilets, park, picnic area,
playground, public services, charging point, fuel. Expected answers come from OSM (ODbL), as in the holdout.
"""
import math
import pickle
import random
import sys
from collections import defaultdict

import duckdb

sys.path.insert(0, __file__.rsplit("/", 1)[0])
sys.path.insert(0, __file__.rsplit("/", 2)[0])
from make_holdout import group_of, tag_of, typo, zone_of  # noqa: E402
from voltplaces.match import dist_m  # noqa: E402

GENERIC_WORDS = [
    ("parking", "amenity", "parking"), ("se garer", "amenity", "parking"), ("aire de repos", "highway", "rest_area"),
    ("toilettes", "amenity", "toilets"), ("wc", "amenity", "toilets"), ("parc", "leisure", "park"),
    ("jardin public", "leisure", "park"), ("aire de jeux", "leisure", "playground"),
    ("pique-nique", "tourism", "picnic_site"), ("mairie", "amenity", "townhall"), ("poste", "amenity", "post_office"),
    ("gendarmerie", "amenity", "police"), ("bibliothèque", "amenity", "library"),
    ("borne de recharge", "amenity", "charging_station"), ("recharger ma voiture", "amenity", "charging_station"),
    ("station essence", "amenity", "fuel"), ("pharmacie", "amenity", "pharmacy"),
    ("supermarché", "shop", "supermarket"), ("restaurant", "amenity", "restaurant"),
    ("fast food", "amenity", "fast_food"), ("boulangerie", "shop", "bakery"), ("hôtel", "tourism", "hotel"),
]
GROUP_EXTRA = {"amenity=toilets": "services", "highway=rest_area": "mobility", "leisure=park": "leisure",
               "leisure=playground": "leisure", "tourism=picnic_site": "leisure", "amenity=police": "services",
               "amenity=library": "leisure", "amenity=parking": "mobility"}


def grp(tags):
    for k, v in tags.items():
        if f"{k}={v}" in GROUP_EXTRA:
            return GROUP_EXTRA[f"{k}={v}"]
    return group_of(tags)


def main():
    pkl, communes, holdout, out = sys.argv[1:5]
    rnd = random.Random(int(sys.argv[5]) if len(sys.argv) > 5 else 777)
    held = set()
    for line in open(holdout, encoding="utf-8"):
        if line.startswith("#"):
            continue
        f = line.rstrip("\n").split("\t")
        held.add((round(float(f[6]), 5), round(float(f[7]), 5)))
    pois = [p for p in pickle.load(open(pkl, "rb"))["pois"]
            if (tag_of(p["tags"]) or "highway" in p["tags"]) and (round(p["lat"], 5), round(p["lon"], 5)) not in held]
    con = duckdb.connect()
    con.execute("INSTALL spatial; LOAD spatial")
    con.execute(f"CREATE TABLE c AS SELECT code_insee, nom, dep, population, ST_GeomFromWKB(wkb) g FROM '{communes}' "
                "WHERE dep IN ('80', '62')")
    con.execute("CREATE TABLE p (i INTEGER, lat DOUBLE, lon DOUBLE)")
    con.executemany("INSERT INTO p VALUES (?,?,?)", [(i, p["lat"], p["lon"]) for i, p in enumerate(pois)])
    where = {i: (code, nom, dep, pop) for i, code, nom, dep, pop in con.execute(
        "SELECT p.i, c.code_insee, c.nom, c.dep, c.population FROM p JOIN c ON ST_Contains(c.g, ST_Point(p.lon, p.lat))"
    ).fetchall()}
    town = {code: (nom, dep, pop or 0, lat, lon) for code, nom, dep, pop, lat, lon in con.execute(
        "SELECT code_insee, nom, dep, population, ST_Y(ST_PointOnSurface(g)), ST_X(ST_PointOnSurface(g)) FROM c").fetchall()}
    by_tag = defaultdict(list)
    for p in pois:
        for k, v in p["tags"].items():
            by_tag[(k, v)].append(p)
    rows = []

    def add(kind, q, ulat, ulon, p, radius, tags, ecat="-", alts=()):
        note = " ".join(f"{k}={v}" for k, v in tags.items())
        if alts:
            note += " alt:" + "|".join(f"{a['lat']:.6f},{a['lon']:.6f}" for a in alts)
        rows.append([f"D{len(rows) + 1:04d}", kind, q, f"{ulat:.5f}", f"{ulon:.5f}", p["tags"].get("name", "-"),
                     f"{p['lat']:.6f}", f"{p['lon']:.6f}", str(radius), note, ecat])

    strata = defaultdict(list)
    for i in where:
        code, nom, dep, pop = where[i]
        strata[(dep, zone_of(pop or 0))].append(i)
    for (dep, zone), idx in sorted(strata.items()):
        idx = sorted(idx)
        rnd.shuffle(idx)
        named = [i for i in idx if pois[i]["tags"].get("name") and not pois[i]["tags"].get("brand")]
        for kind, n in (("nom", 14), ("nom_faute", 14)):
            k = 0
            for i in named:
                if k >= n:
                    break
                p = pois[i]
                name = p["tags"]["name"]
                q = name if kind == "nom" else typo(name, rnd)
                if not q or len(name) < 4:
                    continue
                named.remove(i)
                d, a = rnd.uniform(1000, 5000), rnd.uniform(0, 6.283)
                add(kind, q, p["lat"] + d * math.cos(a) / 111000,
                    p["lon"] + d * math.sin(a) / (111000 * math.cos(math.radians(p["lat"]))), p, 250,
                    dict(dep=dep, zone=zone, grp=grp(p["tags"]), typo=int(kind == "nom_faute"), gen=0))
                k += 1
        k, seen = 0, set()
        for i in idx:
            p = pois[i]
            b = p["tags"].get("brand")
            code = where[i][0]
            if not b or (b, code) in seen or k >= 8:
                continue
            seen.add((b, code))
            same = [j for j in idx if where[j][0] == code and pois[j]["tags"].get("brand") == b and j != i]
            add("enseigne", f"{b} {where[i][1]}", town[code][3], town[code][4], p, 250,
                dict(dep=dep, zone=zone, grp=grp(p["tags"]), typo=0, gen=0), alts=[pois[j] for j in same])
            k += 1
        towns = sorted({where[i][0] for i in idx})
        rnd.shuffle(towns)
        for kind, n in (("categorie", 14), ("autour", 14)):
            k = 0
            for code in towns:
                if k >= n:
                    break
                word, key, val = GENERIC_WORDS[rnd.randrange(len(GENERIC_WORDS))]
                nom, _, _, clat, clon = town[code]
                if kind == "autour":  # somewhere in town, up to 800 m from its centre
                    d, a = rnd.uniform(0, 800), rnd.uniform(0, 6.283)
                    clat += d * math.cos(a) / 111000
                    clon += d * math.sin(a) / (111000 * math.cos(math.radians(clat)))
                cands = sorted(((dist_m(clat, clon, p["lat"], p["lon"]), p) for p in by_tag[(key, val)]),
                               key=lambda c: c[0])
                cands = [c for c in cands if c[0] < (15000 if kind == "categorie" else 5000)]
                if not cands:
                    continue
                p = cands[0][1]
                add(kind, word if kind == "autour" else f"{word} {nom}", clat, clon, p,
                    round(cands[0][0] + (1000 if kind == "categorie" else 500)),
                    dict(dep=dep, zone=zone, grp=grp(p["tags"]), typo=0, gen=1), ecat=f"osm:{key}={val}")
                k += 1
    body = "\n".join("\t".join(r) for r in rows) + "\n"
    head = ("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote\t"
            "expected_cat\n"
            f"# DÉVELOPPEMENT VoltNav Places, {len(rows)} recherches (make_dev_corpus.py, graine fixe) : corpus à\n"
            "# regarder et sur lequel régler. Aucun lieu attendu par le corpus gelé holdout_80_62.tsv n'y figure.\n")
    open(out, "w", encoding="utf-8").write(head + body)
    kinds = defaultdict(int)
    for r in rows:
        kinds[r[1]] += 1
    print(len(rows), dict(kinds))


if __name__ == "__main__":
    main()
