#!/usr/bin/env python3
"""Bench of address queries typed the way drivers type them, drawn from BAN files (seed fixed):
abbreviated street types, one typo, number after the street, postcode instead of the commune, no accents or hyphens,
lower case, and the commune left out (driver 2 km away). Same columns as tools/volt/maps_pipeline bench files.

  make_variants.py <n> <seed> adresses-80.csv.gz adresses-62.csv.gz > variants.tsv
"""
import csv
import gzip
import random
import sys
import unicodedata

SHORT = {"Rue": "r", "Avenue": "av", "Boulevard": "bd", "Place": "pl", "Chemin": "ch", "Impasse": "imp", "Route": "rte",
         "Allée": "all", "Faubourg": "fg"}


def plain(s):
    s = unicodedata.normalize("NFKD", s)
    return "".join(c for c in s if not unicodedata.combining(c)).replace("-", " ").replace("'", " ").lower()


def typo(rng, s):
    words = s.split()
    long_words = [i for i, w in enumerate(words) if len(w) >= 6 and w.isalpha()]
    if not long_words:
        return None
    i = rng.choice(long_words)
    w = words[i]
    k = rng.randrange(1, len(w) - 1)
    words[i] = w[:k] + w[k + 1:] if rng.random() < 0.5 else w[:k] + w[k + 1] + w[k] + w[k + 2:]
    return " ".join(words)


def main():
    n, seed = int(sys.argv[1]), int(sys.argv[2])
    rng = random.Random(seed)
    rows = []
    for p in sys.argv[3:]:
        with gzip.open(p, "rt", encoding="utf-8") as f:
            rows += [r for r in csv.DictReader(f, delimiter=";") if r["nom_voie"] and not r["nom_ld"]]
    picks = rng.sample(rows, n)
    print("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote")
    kinds = ["abbrev", "typo", "after", "postcode", "plain", "nocity"]
    for i, r in enumerate(picks):
        kind = kinds[i % len(kinds)]
        num = r["numero"] + (r["rep"] if r["rep"] in ("bis", "ter") else "")
        voie, city = r["nom_voie"], r["nom_commune"]
        if kind == "abbrev":
            first = voie.split()[0]
            q = f"{num} {SHORT.get(first, first.lower())} {' '.join(voie.split()[1:])} {city}"
        elif kind == "typo":
            t = typo(rng, voie)
            q = f"{num} {t or voie}, {city}"
            kind = kind if t else "typo-none"
        elif kind == "after":
            q = f"{voie} {num} {city}"
        elif kind == "postcode":
            q = f"{num} {voie} {r['code_postal']}"
        elif kind == "plain":
            q = plain(f"{num} {voie} {city}")
        else:
            q = f"{num} {voie}"
        lat, lon = float(r["lat"]), float(r["lon"])
        # The driver is 2 km north of the address.
        print(f"V{i:03d}\tadresse\t{q}\t{lat + 0.018:.5f}\t{lon:.5f}\t-\t{lat:.6f}\t{lon:.6f}\t100\t{kind}")


if __name__ == "__main__":
    main()
