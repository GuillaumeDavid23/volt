#!/usr/bin/env python3
"""Draws a fresh access corpus from Places packs, away from every earlier corpus.

  sample_corpus.py --packs DIR --seed 20261222 --exclude c1.tsv c2.tsv --out corpus.tsv

Quotas per category (car destinations with a customer access) are fixed here so that
successive corpora are comparable. Places within 300 m of a site of an earlier corpus
are skipped, and so are places already listed there."""

import argparse
import collections
import csv
import glob
import math
import random
import sqlite3

QUOTAS = {"food.supermarket": 8, "food.hypermarket": 4, "food.fast_food": 8, "mobility.fuel": 8,
          "mobility.ev_charging": 6, "shop.diy": 4, "shop.garden": 2, "shop.furniture": 2, "shop.sports": 2,
          "food.restaurant": 6}
EXCLUDE_M = 300.0


def dist_m(a, b):
    dy = (a[0] - b[0]) * 111320.0
    dx = (a[1] - b[1]) * 111320.0 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", required=True, help="directory with places-FR-xx.sqlite (core layer)")
    ap.add_argument("--seed", type=int, required=True)
    ap.add_argument("--exclude", nargs="*", default=[], help="earlier corpora (TSV with id, lat, lon)")
    ap.add_argument("--out", required=True)
    ap.add_argument("--balance_depts", action="store_true",
                    help="split each category quota evenly between the departments of the packs")
    a = ap.parse_args()
    old = []
    for p in a.exclude:
        for r in csv.DictReader(open(p), delimiter="\t"):
            old.append((r["id"], float(r["lat"]), float(r["lon"])))
    old_ids = {o[0] for o in old}
    rows = []
    for pack in sorted(glob.glob(f"{a.packs}/places-FR-*.sqlite")):
        if "places-osm" in pack:
            continue
        db = sqlite3.connect(pack)
        rows += db.execute("SELECT sid, name, cat, city, lat, lon FROM place WHERE cat IN (%s) ORDER BY sid"
                           % ",".join("?" * len(QUOTAS)), list(QUOTAS)).fetchall()
    rng = random.Random(a.seed)
    rng.shuffle(rows)
    taken, picked = {c: 0 for c in QUOTAS}, []
    depts = sorted({r[0].split(":")[1] for r in rows})
    by_dept = collections.Counter()
    for sid, name, cat, city, lat, lon in rows:
        if taken[cat] >= QUOTAS[cat] or sid in old_ids:
            continue
        dept = sid.split(":")[1]
        if a.balance_depts and by_dept[(cat, dept)] >= -(-QUOTAS[cat] // len(depts)):
            continue
        if any(dist_m((lat, lon), (o[1], o[2])) < EXCLUDE_M for o in old + picked):
            continue
        picked.append((sid, lat, lon, name, cat, city))
        taken[cat] += 1
        by_dept[(cat, dept)] += 1
    with open(a.out, "w") as f:
        f.write("id\tgroup\tname\tcategory\tdept\tcity\tlat\tlon\n")
        for sid, lat, lon, name, cat, city in picked:
            dept = sid.split(":")[1].split("-")[1]
            f.write(f"{sid}\tseed{a.seed}-{cat.split('.')[1]}\t{name}\t{cat}\t{dept}\t{city}\t{lat}\t{lon}\n")
    print(len(picked), "places", taken)


if __name__ == "__main__":
    main()
