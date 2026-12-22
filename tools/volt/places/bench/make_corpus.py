#!/usr/bin/env python3
"""Builds the VoltNav Places benchmark corpus from OpenStreetMap (independent of the packs' own sources).

Usage: make_corpus.py OSM_PKL COMMUNE_NAMES.parquet OUT.tsv [SEED]
Columns = tools/volt/search_bench/scenarios.tsv (id kind query user_lat user_lon expected_name expected_lat
expected_lon radius_m note) + expected_cat, so the same file runs in the native Organic Maps bench.
A hit = a result within radius_m of the expected position (any name for kind 'categorie': right category).
OSM is the reference here, not ground truth: a mismatch can be an OSM error; hand-checked cases are in
corpus_manual.tsv. The packs' core file never contains OSM data, so the 'core only' score is a real cross-source
measure; with the places-osm layer loaded, OSM-only hits are expected and reported separately.
"""
import pickle
import random
import sys

import duckdb

sys.path.insert(0, __file__.rsplit("/", 2)[0])
from voltplaces.taxonomy import brands  # noqa: E402
from voltplaces.text import fold  # noqa: E402
from voltplaces.match import dist_m  # noqa: E402

TOWNS = ["Saint-Riquier", "Hesdin", "Abbeville", "Amiens", "Doullens", "Auxi-le-Château", "Berck", "Arras",
         "Le Touquet-Paris-Plage", "Montreuil-sur-Mer", "Crécy-en-Ponthieu", "Fort-Mahon-Plage", "Saint-Pol-sur-Ternoise",
         "Rue", "Frévent", "Albert", "Péronne", "Boulogne-sur-Mer", "Étaples", "Fruges"]
CATS = [("boulangerie", "food.bakery"), ("pharmacie", "services.pharmacy"), ("restaurant", "food.restaurant"),
        ("supermarché", "food.supermarket"), ("station essence", "mobility.fuel"), ("garage", "mobility.car_repair"),
        ("hotel", "lodging.hotel"), ("borne de recharge", "mobility.ev_charging"), ("banque", "services.bank"),
        ("coiffeur", "services.hairdresser"), ("fast food", "food.fast_food"), ("tabac", "shop.tobacco")]
INDEP_CATS = {"food.restaurant", "food.fast_food", "food.bakery", "food.cafe", "food.bar", "shop.other",
              "shop.clothes", "services.hairdresser", "shop.florist", "food.butcher", "lodging.hotel",
              "mobility.car_repair", "services.pharmacy", "shop.books", "food.specialty", "shop.optician"}


def typo(s, rnd):
    w = s.split()
    long = [i for i, x in enumerate(w) if len(x) >= 6 and x.isalpha()]
    if not long:
        return None
    i = rnd.choice(long)
    x = w[i]
    k = rnd.randrange(1, len(x) - 2)
    op = rnd.choice(["swap", "drop", "double"])
    if op == "swap":
        x = x[:k] + x[k + 1] + x[k] + x[k + 2:]
    elif op == "drop":
        x = x[:k] + x[k + 1:]
    else:
        x = x[:k] + x[k] + x[k:]
    w[i] = x
    return " ".join(w)


def main():
    pkl, communes, out = sys.argv[1:4]
    rnd = random.Random(int(sys.argv[4]) if len(sys.argv) > 4 else 2026)
    osm = pickle.load(open(pkl, "rb"))["pois"]
    con = duckdb.connect()
    towns = {}
    for name in TOWNS:
        r = con.execute(f"SELECT lat, lon FROM '{communes}' WHERE nom = ? ORDER BY kind LIMIT 1", [name]).fetchone()
        if r:
            towns[name] = r
    rows, n = [], 0

    def add(kind, q, ulat, ulon, ename, elat, elon, radius, note, ecat="-"):
        nonlocal n
        n += 1
        rows.append([f"P{n:03d}", kind, q, f"{ulat:.5f}", f"{ulon:.5f}", ename, f"{elat:.6f}", f"{elon:.6f}",
                     str(radius), note, ecat])

    named = [p for p in osm if p["tags"].get("name")]
    for town, (tl, tn) in towns.items():
        near = [p for p in named if dist_m(tl, tn, p["lat"], p["lon"]) < 3500]
        short = town.split("-")[0] if town not in ("Le Touquet-Paris-Plage",) else "Le Touquet"
        # chain stores: "<brand> <town>" and a nickname/misspelling
        seen = set()
        for p in sorted(near, key=lambda p: p["src_id"]):
            b = p.get("brand")
            if not b or b in seen or len(seen) >= 4:
                continue
            seen.add(b)
            bd = brands()[b]
            add("enseigne", f"{bd.display} {short}", tl + 0.05, tn + 0.05, fold(bd.display).split()[0], p["lat"],
                p["lon"], 300, f"{p['src_id']} {p['cat']}", p["cat"])
            if bd.aliases:
                al = rnd.choice(bd.aliases)
                add("surnom", f"{al} {fold(short)}", tl + 0.05, tn + 0.05, "-", p["lat"], p["lon"], 300,
                    f"{p['src_id']} alias", p["cat"])
        # independent places (no brand), with the user in town
        indep = [p for p in near if not p.get("brand") and p["cat"] in INDEP_CATS and len(p["tags"]["name"]) >= 5]
        rnd.shuffle(indep)
        for p in indep[:5]:
            nm = p["tags"]["name"]
            add("independant", nm if rnd.random() < 0.5 else fold(nm), tl, tn, max(fold(nm).split(), key=len), p["lat"],
                p["lon"], 150, f"{p['src_id']} {p['cat']}", p["cat"])
            t = typo(fold(nm), rnd)
            if t and rnd.random() < 0.6:
                add("faute", t, tl, tn, "-", p["lat"], p["lon"], 150, f"{p['src_id']} typo of {fold(nm)}", p["cat"])
        # categories, user 10 km away, town named
        for word, cat in rnd.sample(CATS, 3):
            have = [p for p in osm if p["cat"] == cat and dist_m(tl, tn, p["lat"], p["lon"]) < 3000]
            if have:
                add("categorie", f"{word} {short}", tl + 0.08, tn, "-", tl, tn, 3500, f"{len(have)} in OSM", cat)
    with open(out, "w") as f:
        f.write("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote"
                "\texpected_cat\n# Generated by make_corpus.py from OpenStreetMap (ODbL) as reference positions.\n")
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(len(rows), "scenarios")


if __name__ == "__main__":
    main()
