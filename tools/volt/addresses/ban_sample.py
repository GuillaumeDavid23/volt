#!/usr/bin/env python3
"""Draws a search bench sample of BAN addresses (docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md).

Usage: ban_sample.py SEED PER_FILE adresses-80.csv.gz [adresses-62.csv.gz ...] > sample.tsv

PER_FILE addresses per BAN department file, drawn with SEED; the query is « numéro [rep] voie, commune » and the user
stands 5.5 km away in a random direction. The note column keeps « numéro|voie|code postal|commune » for strict_score.py.
Use a seed never used before for an independent sample (used: 2026 BAN 200, 2027 variants, 20261220 independent 300).
"""
import csv
import gzip
import math
import random
import sys


def main(argv):
    seed, per_file, files = int(argv[0]), int(argv[1]), argv[2:]
    rng = random.Random(seed)
    print('# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote')
    drawn = []
    for path in files:
        with gzip.open(path, 'rt', encoding='utf-8') as f:
            rows = [x for x in csv.DictReader(f, delimiter=';') if x['numero'] and x['numero'] != '99999']
        drawn.append(rng.sample(rows, per_file))
    k = 0
    for part in drawn:
        for x in part:
            lat, lon = float(x['lat']), float(x['lon'])
            angle = rng.random() * 2 * math.pi
            user_lat = lat + 5.5 * math.cos(angle) / 110.54
            user_lon = lon + 5.5 * math.sin(angle) / (111.32 * math.cos(math.radians(lat)))
            num = x['numero'] + (' ' + x['rep'] if x['rep'] else '')
            query = f"{num} {x['nom_voie']}, {x['nom_commune']}"
            note = f"{num}|{x['nom_voie']}|{x['code_postal']}|{x['nom_commune']}"
            print(f'I{k:03d}\tadresse\t{query}\t{user_lat:.5f}\t{user_lon:.5f}\t-\t{lat:.6f}\t{lon:.6f}\t100\t{note}')
            k += 1

if __name__ == '__main__':
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main(sys.argv[1:])
