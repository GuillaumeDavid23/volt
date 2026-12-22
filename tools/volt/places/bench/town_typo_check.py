#!/usr/bin/env python3
"""Development check of one-typo town names ("leclerc abeville"): brand + town with one letter dropped, swapped
or replaced, for stores that exist in that town. Seeded; compares the engine with and without the typo fallback.

Usage: town_typo_check.py PACKS_DIR [N] [SEED]
"""
import glob
import os
import random
import sqlite3
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.search import Engine  # noqa: E402
from voltplaces.taxonomy import brands  # noqa: E402
from voltplaces.text import fold  # noqa: E402


def typo(w, rnd):
    i = rnd.randrange(1, len(w) - 1)
    k = rnd.choice("drs")
    if k == "d":
        return w[:i] + w[i + 1:]
    if k == "s":
        return w[:i] + w[i + 1] + w[i] + w[i + 2:] if w[i] != w[i + 1] else w[:i] + w[i + 1:]
    return w[:i] + rnd.choice("aeiourstn") + w[i + 1:]


def main():
    packs = sys.argv[1]
    n = int(sys.argv[2]) if len(sys.argv) > 2 else 200
    rnd = random.Random(int(sys.argv[3]) if len(sys.argv) > 3 else 4242)
    files = sorted(glob.glob(os.path.join(packs, "places-*.sqlite")))
    e = Engine(files)
    pairs = []
    for f in files:
        if "places-osm" in f:
            continue
        for brand, city, lat, lon in sqlite3.connect(f).execute(
                "SELECT brand, city, lat, lon FROM place WHERE brand IS NOT NULL AND city IS NOT NULL"):
            c = fold(city)
            if brand in brands() and c in e.communes and (e.communes[c][2] or 0) >= 2000 and " " not in c \
                    and len(c) >= 6:
                pairs.append((brands()[brand].display, city, c))
    pairs = sorted(set(pairs))
    rows = []
    for b, city, c in rnd.sample(pairs, min(n, len(pairs))):
        t = typo(c, rnd)
        if t != c and t not in e.communes:
            rows.append((f"{b} {t}", b, city))
    big = e._big_towns
    for label, towns in (("sans repli", {}), ("avec repli", big)):
        e._big_towns_cache = towns
        ok = sum(1 for q, b, city in rows
                 if any(r.city == city and fold(b) in fold(r.name + " " + (r.brand or "")) for r in
                        e.search(q, 49.894, 2.296, limit=1)))
        print(f"{label}: {ok}/{len(rows)} en tête ({100 * ok / len(rows):.1f} %)")


if __name__ == "__main__":
    main()
