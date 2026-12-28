#!/usr/bin/env python3
"""Build Volt's list of places to eat next to the fast chargers, for « manger pendant la recharge ».

Sources: the VoltNav Places packs of each département (Overture + SIRENE, see docs/volt/places) and their OpenStreetMap
layer, only used for opening hours. The result is published under ODbL 1.0 because of those hours.

Usage: python3 -I tools/volt/charger_food.py irve_stations.pack PLACES_DIR OSM_DIR DATE \\
         android/app/src/main/assets/volt/charger_food.tsv.gz
PLACES_DIR and OSM_DIR hold one unpacked SQLite file per département with the same name in both (« 33.db »); a
missing OSM file only leaves the hours unknown. DATE is that of the packs.

One row per station of at least MIN_KW with a place within MAX_M in a straight line:
  station_id  place  place ...      place = kind|north|east|name|hours
kind = F fast food, R restaurant, B bakery, G grocery; north and east = metres from the station; hours = OSM
opening_hours, empty when unknown. The PER_KIND nearest places of each kind and the nearest one of each of BRANDS; one
with known hours goes before another up to HOURS_WORTH_M closer. A place of BRANDS bears its name exactly as written
there, which is how the app finds it (MealBrands.kt holds the same names).
Left out: NOT_A_MEAL, places that are closed, uncertain, only known from a register, or whose position is only
an address.
"""

import collections
import gzip
import math
import os
import sqlite3
import sys

KINDS = {"food.fast_food": "F", "food.restaurant": "R", "food.bakery": "B", "food.supermarket": "G",
         "food.hypermarket": "G", "food.convenience": "G"}
# Brand of the Places packs: kind and name shown. The kind is the brand's: sources mix up restaurants and fast food.
BRANDS = {
    "mcdonald s": ("F", "McDonald's"), "burger king": ("F", "Burger King"), "kfc": ("F", "KFC"),
    "quick": ("F", "Quick"),
    "subway": ("F", "Subway"), "o tacos": ("F", "O'Tacos"),
    "columbus cafe": ("F", "Columbus Café"), "buffalo grill": ("R", "Buffalo Grill"),
    "courtepaille": ("R", "Courtepaille"), "flunch": ("R", "Flunch"), "pizza hut": ("R", "Pizza Hut"),
    "domino s": ("R", "Domino's Pizza"), "marie blachere": ("B", "Marie Blachère"), "ange": ("B", "Ange"),
    "paul": ("B", "Paul"), "lidl": ("G", "Lidl"), "aldi": ("G", "Aldi"), "intermarche": ("G", "Intermarché"),
    "e leclerc": ("G", "E.Leclerc"), "grand frais": ("G", "Grand Frais"), "biocoop": ("G", "Biocoop"),
    **dict.fromkeys(("carrefour", "carrefour market", "carrefour city", "carrefour express", "carrefour contact"),
                    ("G", "Carrefour")),
    **dict.fromkeys(("super u", "hyper u", "u express"), ("G", "Magasins U")),
    **dict.fromkeys(("auchan", "auchan supermarche"), ("G", "Auchan")),
}
# Filed as groceries by a source, and nothing there makes a meal.
NOT_A_MEAL = {"picard", "action", "bricomarche", "stokomani", "noz", "la halle"}
MIN_KW = 40
MAX_M = 350
PER_KIND = 3
HOURS_WORTH_M = 60
MIN_CONFIDENCE = 0.6
NAME_MAX = 40
HOURS_MAX = 120
# Contradictory sources, closed for now, gone from the last sources, no real name (docs of the Places packs).
DOUBTFUL = 16 | 32 | 64 | 128
SURE_PINS = {"lieu", "releve_ortho"}
M_PER_DEGREE = 111195


def stations(pack):
    grid = collections.defaultdict(list)
    with gzip.open(pack, "rt", encoding="utf-8") as f:
        for line in f:
            c = line.split("\t")
            if not line.startswith("#") and float(c[3]) >= MIN_KW:
                lat, lon = float(c[1]), float(c[2])
                grid[int(lat * 100), int(lon * 100)].append((c[0], lat, lon))
    return grid


def around(grid, lat, lon):
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            for sid, slat, slon in grid.get((int(lat * 100) + dy, int(lon * 100) + dx), ()):
                north = (lat - slat) * M_PER_DEGREE
                east = (lon - slon) * math.cos(math.radians(lat)) * M_PER_DEGREE
                if math.hypot(north, east) <= MAX_M:
                    yield sid, round(north), round(east)


def text(value, limit):
    value = " ".join((value or "").replace("|", " ").split())
    return value if len(value) <= limit else ""


def places(path, osm_path):
    db = sqlite3.connect(path)
    pins = dict(db.execute("SELECT sid, value FROM attr WHERE key = 'pin'"))
    hours = {}
    if os.path.exists(osm_path):
        hours = dict(sqlite3.connect(osm_path).execute(
            "SELECT sid, value FROM attr WHERE key = 'opening_hours' AND src = 'osm'"))
    marks = ",".join("?" * len(KINDS))
    for sid, name, cat, brand, lat, lon, conf, flags, status, own in db.execute(
            f"SELECT sid, name, cat, brand, lat, lon, conf, flags, status, hours FROM place "
            f"WHERE cat IN ({marks})", list(KINDS)):
        opening = text(own or hours.get(sid), HOURS_MAX)
        # An address alone may be a head office; one that OpenStreetMap knows the hours of is a real shop.
        placed = pins.get(sid) in SURE_PINS or (pins.get(sid) == "adresse" and opening)
        sure = status == "open" and not flags & DOUBTFUL and (conf or 0) >= MIN_CONFIDENCE
        if sure and placed and opening != "closed":
            if brand in BRANDS:
                yield *BRANDS[brand], opening, lat, lon
            elif brand not in NOT_A_MEAL:
                yield KINDS[cat], text(name[:NAME_MAX], NAME_MAX), opening, lat, lon


def main(pack, places_dir, osm_dir, date, out):
    grid = stations(pack)
    names = {name for _, name in BRANDS.values()}
    found = collections.defaultdict(set)
    for file in sorted(os.listdir(places_dir)):
        for kind, name, opening, lat, lon in places(os.path.join(places_dir, file), os.path.join(osm_dir, file)):
            for sid, north, east in around(grid, lat, lon):
                if name:
                    found[sid].add((kind, north, east, name, opening))
    with gzip.open(out, "wt", encoding="utf-8", newline="\n", compresslevel=9) as o:
        o.write("# De quoi manger à moins de 350 m des bornes rapides, à vol d'oiseau. ODbL 1.0\n")
        o.write("# © Overture Maps Foundation, INSEE (base Sirene), contributeurs OpenStreetMap (horaires)\n")
        o.write(f"# Généré le {date}\n")
        for sid in sorted(found):
            row = []
            for kind in "FRBG":
                near = sorted((p for p in found[sid] if p[0] == kind),
                              key=lambda p: (math.hypot(p[1], p[2]) - (HOURS_WORTH_M if p[4] else 0), p[3]))
                seen = set()
                for i, place in enumerate(near):
                    if i < PER_KIND or (place[3] in names and place[3] not in seen):
                        row.append("|".join(map(str, place)))
                    seen.add(place[3])
            o.write("\t".join([sid, *row]) + "\n")
    total = sum(len(v) for v in grid.values())
    print(f"{len(found)} stations of {total} with a place to eat")


if __name__ == "__main__":
    main(*sys.argv[1:6])
