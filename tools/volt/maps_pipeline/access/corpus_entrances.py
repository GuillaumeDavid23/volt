#!/usr/bin/env python3
"""Turns the manual survey (grid cells on the rendered orthophotos) into WGS84 entrances.

  corpus_entrances.py --corpus corpus.tsv --verified corpus_verified.tsv --out corpus_entrances.tsv

corpus_verified.tsv: id, entrances ("client:K16;client?:O18;livraison:F11", or a
status: pin_faux, non_identifie, pas_client), confidence, notes. Output: one line
per entrance (id, kind, cell, lat, lon, confidence) plus status-only lines."""

import argparse
import csv
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from render_site import grid_to_latlon  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", required=True)
    ap.add_argument("--verified", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--size", type=float, default=260)
    a = ap.parse_args()
    sites = {r["id"]: r for r in csv.DictReader(open(a.corpus), delimiter="\t")}
    with open(a.out, "w") as f:
        f.write("id\tkind\tcell\tlat\tlon\tconfidence\n")
        for r in csv.DictReader(open(a.verified), delimiter="\t"):
            s = sites[r["id"]]
            for item in r["entrances"].split(";"):
                if ":" not in item:
                    f.write(f"{r['id']}\t{item}\t\t\t\t{r['confidence']}\n")
                    continue
                kind, cell = item.split(":", 1)
                if not cell:
                    f.write(f"{r['id']}\t{kind}\t\t\t\t{r['confidence']}\n")
                    continue
                lat, lon = grid_to_latlon(float(s["lat"]), float(s["lon"]), a.size, cell)
                f.write(f"{r['id']}\t{kind}\t{cell}\t{lat:.7f}\t{lon:.7f}\t{r['confidence']}\n")


if __name__ == "__main__":
    main()
