#!/usr/bin/env python3
"""Final validation corpus of the unified search (Alpha 5), Somme and Pas-de-Calais.

Drawn once, with a fixed seed, from the Places packs (places-FR-80/62, built without OpenStreetMap) and never used
to tune anything: only its totals are read (volt_search_bench ... | tail -1). Places the dev corpus expects are left
out. The frozen holdout and indep corpora of the Places chantier are not opened.

Kinds, in the dev corpus format (# id kind query user_lat user_lon expected_name lat lon radius_m note cat):
  nom          the place's name, the user 2 to 12 km away;
  nom_commune  name + commune, the user 5 to 40 km away;
  nom_faute    the name with one typing error in a word of 5 letters or more, the user 2 to 12 km away;
  enseigne     brand + commune, every store of that name in the commune right (alt:);
  categorie    category + commune, any place of the category within 3 km of the commune's centre right;
  autour       the category alone, any place of the category within 3 km of the user right.

Usage: final_corpus.py --packs DIR --dev dev_80_62.tsv --out final_80_62.tsv [--seed 20261221]
"""

import argparse
import json
import math
import random
import sqlite3
import unicodedata
from pathlib import Path

KINDS = {"nom": 90, "nom_commune": 60, "nom_faute": 50, "enseigne": 60, "categorie": 60, "autour": 40}
ZONES = ("FR-80", "FR-62")


def fold(s: str) -> str:
    s = unicodedata.normalize("NFKD", s.lower())
    return "".join(c for c in s if not unicodedata.combining(c))


def dist_m(la1, lo1, la2, lo2) -> float:
    r = 6371000.0
    p1, p2 = math.radians(la1), math.radians(la2)
    dp, dl = p2 - p1, math.radians(lo2 - lo1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def moved(rng, lat, lon, km_min, km_max):
    d = rng.uniform(km_min, km_max) * 1000
    b = rng.uniform(0, 2 * math.pi)
    return lat + d * math.cos(b) / 111320, lon + d * math.sin(b) / (111320 * math.cos(math.radians(lat)))


def typo(rng, name):
    words = name.split(" ")
    long_words = [i for i, w in enumerate(words) if len(w) >= 5 and w.isalpha()]
    if not long_words:
        return None
    i = rng.choice(long_words)
    w = words[i]
    k = rng.randrange(1, len(w) - 1)
    op = rng.choice(("swap", "drop", "double", "replace"))
    if op == "swap":
        w = w[:k] + w[k + 1] + w[k] + w[k + 2 :]
    elif op == "drop":
        w = w[:k] + w[k + 1 :]
    elif op == "double":
        w = w[:k] + w[k] + w[k:]
    else:
        w = w[:k] + rng.choice("aeiourstln") + w[k + 1 :]
    if fold(w) == fold(words[i]):
        return None
    words[i] = w
    return " ".join(words)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", required=True)
    ap.add_argument("--dev", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--seed", type=int, default=20261221)
    a = ap.parse_args()
    rng = random.Random(a.seed)

    dev = []
    for line in open(a.dev, encoding="utf-8"):
        f = line.rstrip("\n").split("\t")
        if len(f) >= 9 and not line.startswith("#") and f[0] != "id":
            dev.append((float(f[6]), float(f[7])))

    places, communes, labels = [], {}, {}
    for zone in ZONES:
        db = sqlite3.connect(Path(a.packs) / f"places-{zone}.sqlite")
        for cid, lab in db.execute("SELECT id, labels FROM category"):
            labels[cid] = json.loads(lab).get("fr", "")
        for row in db.execute(
            "SELECT name, cat, lat, lon, city, brand, conf, sources FROM place WHERE conf >= 0.6 AND lat IS NOT NULL"
        ):
            places.append(dict(zip(("name", "cat", "lat", "lon", "city", "brand", "conf", "sources"), row)))
        for name, lat, lon, pop in db.execute("SELECT name, lat, lon, population FROM commune WHERE kind='commune'"):
            communes[name] = (lat, lon, pop or 0)

    def usable(p):
        if not p["city"] or p["city"] not in communes or len(p["name"]) < 4:
            return False
        if p["sources"] == "Overture (Foursquare)":  # alone, often a stale duplicate (Places notes)
            return False
        if fold(p["name"]) == fold(labels.get(p["cat"], "")):
            return False
        return all(dist_m(p["lat"], p["lon"], la, lo) > 150 for la, lo in dev)

    pool = [p for p in places if usable(p)]
    rng.shuffle(pool)
    rows, used = [], set()

    def add(kind, query, ulat, ulon, ename, elat, elon, radius, note, cat="-"):
        rows.append(
            (f"F{len(rows) + 1:04d}", kind, query, f"{ulat:.5f}", f"{ulon:.5f}", ename, f"{elat:.6f}", f"{elon:.6f}",
             str(radius), note, cat)
        )

    def take(n, ok):
        out = []
        for p in pool:
            if len(out) == n:
                break
            key = (p["name"], round(p["lat"], 4))
            if key not in used and ok(p):
                used.add(key)
                out.append(p)
        return out

    for p in take(KINDS["nom"], lambda p: True):
        add("nom", p["name"], *moved(rng, p["lat"], p["lon"], 2, 12), p["name"], p["lat"], p["lon"], 250,
            f"src={p['sources'].replace(' ', '_')}")
    for p in take(KINDS["nom_commune"], lambda p: True):
        add("nom_commune", f"{p['name']} {p['city']}", *moved(rng, p["lat"], p["lon"], 5, 40), p["name"], p["lat"],
            p["lon"], 250, f"src={p['sources'].replace(' ', '_')}")
    n = 0
    for p in pool:
        if n == KINDS["nom_faute"]:
            break
        key = (p["name"], round(p["lat"], 4))
        q = typo(rng, p["name"]) if key not in used else None
        if q:
            used.add(key)
            n += 1
            add("nom_faute", q, *moved(rng, p["lat"], p["lon"], 2, 12), p["name"], p["lat"], p["lon"], 250, "typo=1")
    for p in take(KINDS["enseigne"], lambda p: bool(p["brand"])):
        alts = [
            q for q in places
            if q["name"] == p["name"] and q["city"] == p["city"] and dist_m(q["lat"], q["lon"], p["lat"], p["lon"]) > 1
        ]
        note = "alt:" + "|".join(f"{q['lat']:.6f},{q['lon']:.6f}" for q in alts[:8]) if alts else "alt:-"
        add("enseigne", f"{p['name']} {p['city']}", *moved(rng, p["lat"], p["lon"], 5, 40), p["name"], p["lat"],
            p["lon"], 250, note)
    cats = sorted({p["cat"] for p in pool if labels.get(p["cat"])})
    towns = sorted(c for c, v in communes.items() if v[2] >= 500)
    n = 0
    while n < KINDS["categorie"]:
        town = rng.choice(towns)
        lat, lon, _ = communes[town]
        cat = rng.choice(cats)
        if any(p["cat"] == cat and dist_m(p["lat"], p["lon"], lat, lon) <= 3000 for p in places):
            add("categorie", f"{labels[cat].lower()} {town}", *moved(rng, lat, lon, 5, 40), "-", lat, lon, 3000,
                "gen=1", cat)
            n += 1
    n = 0
    while n < KINDS["autour"]:
        town = rng.choice(towns)
        lat, lon = moved(rng, *communes[town][:2], 0, 1.5)
        cat = rng.choice(cats)
        if any(p["cat"] == cat and dist_m(p["lat"], p["lon"], lat, lon) <= 3000 for p in places):
            add("autour", labels[cat].lower(), lat, lon, "-", lat, lon, 3000, "gen=1", cat)
            n += 1

    with open(a.out, "w", encoding="utf-8") as out:
        out.write("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote"
                  "\texpected_cat\n")
        out.write(f"# VALIDATION FINALE Alpha 5, {len(rows)} recherches (final_corpus.py, graine {a.seed}), tirées des "
                  "packs Places q3f sans OSM.\n# Ne jamais régler dessus : lire seulement les totaux.\n")
        for r in rows:
            out.write("\t".join(r) + "\n")
    print(len(rows), "rows")


if __name__ == "__main__":
    main()
