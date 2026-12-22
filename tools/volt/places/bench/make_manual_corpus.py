#!/usr/bin/env python3
"""Hand-written search scenarios for the 80/62 pilot, resolved against OpenStreetMap positions.

The queries, the user's town and the expected place are chosen by hand (SPECS below). Only the expected
position is read from OpenStreetMap (ODbL), which the core pack does not contain: the reference stays
independent of the data under test. A spec whose target is not in OSM is written as a comment and skipped.

Usage: make_manual_corpus.py OSM_PICKLE COMMUNE_NAMES.parquet OUT.tsv
"""
import os
import pickle
import re
import sys

import pyarrow.parquet as pq

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.match import dist_m  # noqa: E402

# kind, query, user town (dep), target name regex, target category prefix, target near town (dep), max km, note
SPECS = [
    ("enseigne", "lidl hesdin", "Saint-Riquier 80", r"^lidl", "food.supermarket", "Marconnelle 62", 3, "Lidl de Hesdin"),
    ("enseigne", "lidl", "Hesdin-la-Forêt 62", r"^lidl", "food.supermarket", "Marconnelle 62", 3, "plus proche"),
    ("enseigne", "quick abbeville", "Saint-Riquier 80", r"^quick", "food.fast_food", "Abbeville 80", 6, "franchise"),
    ("surnom", "mcdo abbeville", "Saint-Riquier 80", r"mc ?donald", "food.fast_food", "Abbeville 80", 6, "surnom"),
    ("surnom", "mcdo", "Hesdin-la-Forêt 62", r"mc ?donald", "food.fast_food", "Hesdin-la-Forêt 62", 6, ""),
    ("enseigne", "burger king amiens", "Amiens 80", r"burger king", "food.fast_food", "Amiens 80", 8, ""),
    ("surnom", "bk arras", "Arras 62", r"burger king", "food.fast_food", "Arras 62", 8, "abréviation"),
    ("enseigne", "intermarche hesdin", "Saint-Riquier 80", r"intermarch", "food.supermarket", "Marconnelle 62", 4,
     "magasin à Marconnelle"),
    ("enseigne", "leclerc abbeville", "Saint-Riquier 80", r"leclerc", "food", "Abbeville 80", 8, ""),
    ("surnom", "leclerc doullens", "Doullens 80", r"leclerc", "food", "Doullens 80", 5, ""),
    ("enseigne", "carrefour berck", "Berck 62", r"^carrefour", "food", "Berck 62", 4, ""),
    ("enseigne", "auchan arras", "Arras 62", r"^auchan", "food.supermarket", "Arras 62", 8, ""),
    ("enseigne", "decathlon amiens", "Amiens 80", r"decathlon", "shop", "Amiens 80", 10, ""),
    ("faute", "intermarcher auxi", "Auxi-le-Château 62", r"intermarch", "food", "Auxi-le-Château 62", 4, "faute"),
    ("faute", "mac donald arras", "Arras 62", r"mc ?donald", "food.fast_food", "Arras 62", 8, "faute"),
    ("faute", "carefour le touquet", "Le Touquet-Paris-Plage 62", r"carrefour", "food",
     "Le Touquet-Paris-Plage 62", 4, "faute"),
    ("faute", "lidel berck", "Berck 62", r"^lidl", "food.supermarket", "Berck 62", 4, "faute"),
    ("categorie", "boulangerie", "Hesdin-la-Forêt 62", r".", "food.bakery", "Hesdin-la-Forêt 62", 3, ""),
    ("categorie", "pharmacie", "Doullens 80", r".", "services.pharmacy", "Doullens 80", 3, ""),
    ("categorie", "station essence", "Auxi-le-Château 62", r".", "mobility.fuel", "Auxi-le-Château 62", 6, ""),
    ("categorie", "supermarche", "Saint-Riquier 80", r".", "food.supermarket", "Saint-Riquier 80", 15, "petite commune"),
    ("categorie", "hotel", "Le Touquet-Paris-Plage 62", r".", "lodging.hotel", "Le Touquet-Paris-Plage 62", 3, ""),
    ("categorie", "restaurant", "Berck 62", r".", "food.restaurant", "Berck 62", 3, ""),
    ("categorie", "toilettes", "Abbeville 80", r".", "services.toilets", "Abbeville 80", 4, ""),
    ("categorie", "gare", "Arras 62", r".", "mobility.train_station", "Arras 62", 3, ""),
    ("frontiere", "lidl auxi", "Doullens 80", r"^lidl", "food.supermarket", "Auxi-le-Château 62", 4,
     "magasin dans le 62, utilisateur dans le 80"),
    ("frontiere", "intermarche doullens", "Auxi-le-Château 62", r"intermarch", "food", "Doullens 80", 4,
     "magasin dans le 80, utilisateur dans le 62"),
]


def main():
    pois = pickle.load(open(sys.argv[1], "rb"))["pois"]
    towns = {}
    for c in pq.read_table(sys.argv[2], columns=["nom", "dep", "lat", "lon", "kind"]).to_pylist():
        towns.setdefault(f"{c['nom']} {c['dep']}", (c["lat"], c["lon"]))
    out = ["# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote\t"
           "expected_cat",
           "# Hand-written specs (make_manual_corpus.py); expected positions from OpenStreetMap (ODbL)."]
    n = 0
    for i, (kind, q, user, rx, cat, near, km, note) in enumerate(SPECS, start=1):
        ulat, ulon = towns[user]
        nlat, nlon = towns[near]
        cands = [(dist_m(nlat, nlon, p["lat"], p["lon"]), p) for p in pois
                 if p["cat"].startswith(cat) and re.search(rx, p["tags"].get("name", ""), re.I)]
        cands = sorted((c for c in cands if c[0] <= km * 1000), key=lambda c: c[0])
        if not cands:
            out.append(f"# M{i:03d} {kind} {q!r}: no OSM target near {near}")
            continue
        p = cands[0][1]
        # A category query is satisfied by any place of that category near the user: radius = distance of the
        # nearest OSM one + 1 km. A named query wants that very place (250 m).
        radius = 250 if kind != "categorie" else round(dist_m(ulat, ulon, p["lat"], p["lon"]) + 1000)
        # "carrefour berck": any Carrefour of Berck is a right answer. Without a town, only the nearest one.
        town_named = near.rsplit(" ", 1)[0].lower().split("-")[0] in q
        alts = [c[1] for c in cands[1:]] if kind != "categorie" and town_named else []
        if alts:
            note = (note + " " if note else "") + "alt:" + "|".join(f"{a['lat']:.6f},{a['lon']:.6f}" for a in alts)
        out.append("\t".join(str(x) for x in (
            f"M{i:03d}", kind, q, round(ulat, 5), round(ulon, 5), p["tags"].get("name", "-"), round(p["lat"], 6),
            round(p["lon"], 6), radius, note or "-", cat if kind == "categorie" else "-")))
        n += 1
    open(sys.argv[3], "w", encoding="utf-8").write("\n".join(out) + "\n")
    print(f"{n} scenarios, {len(SPECS) - n} skipped")


if __name__ == "__main__":
    main()
