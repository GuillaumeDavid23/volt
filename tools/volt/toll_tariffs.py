#!/usr/bin/env python3
"""Builds android/app/src/main/assets/volt/toll_tariffs.json from the APRR and AREA tariff files.

Source: « Tarifs autoroutes APRR » on data.gouv.fr (Licence Ouverte 2.0), CSV files extracted from the official
APRR / AREA PDF tariff grids by a private person. The extraction is checked, not trusted:

- APRR files split multi-word entry stations ("ST" + "AMAND-MONTROND ALLAINES"). Station names are learnt from
  clean rows, and a broken row is repaired only when exactly one split gives two known stations; otherwise the build
  fails.
- When every closed-system pair has its reverse at the same prices, the table is marked symmetric and the app may
  look a price up in both directions; otherwise pairs are kept exactly as listed. Class prices must be ordered (5 <= 1 <= 2 <= 3 <= 4), and distances positive.
- "Système Ouvert" rows are open barriers (or the way out to the open system): priced by the entry alone.

Usage: toll_tariffs.py OUT.json NETWORK:VALID_FROM:FILE.csv [...]
Example: toll_tariffs.py toll_tariffs.json APRR:2026-02-01:aprr-2026-02.csv AREA:2026-02-01:area-2026-02.csv
"""

import csv
import json
import sys
from datetime import date

OPEN = "Système Ouvert"
SOURCE = "Tarifs autoroutes APRR / AREA, data.gouv.fr, extraction des grilles officielles (Licence Ouverte 2.0)"
CLASSES = [f"tarif_classe_{i}" for i in range(1, 6)]


def read_rows(path):
    with open(path, encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    out = []
    for r in rows:
        entry = (r.get("libelle_gare_entree") or r["gare_entree"]).strip()
        exit_ = (r.get("libelle_gare_sortie") or r["gare_sortie"]).strip()
        prices = [float(r[c]) for c in CLASSES]
        out.append((entry, exit_, float(r["distance_tarifaire_km"]), prices))
    return out


def repair(rows, clean):
    """Splits back the station names the PDF extraction glued to the next column ([clean]: files with station ids)."""
    first = rows[0][0]
    known = {e for e, _, _, _ in rows} | {x for _, x, _, _ in rows} if clean else {first}
    for _ in range(4):
        for entry, exit_, _, _ in rows:
            if entry in known and not exit_.endswith(OPEN):
                known.add(exit_)
    fixed, opened = [], []
    for entry, exit_, km, prices in rows:
        if exit_ == OPEN or exit_.endswith(" " + OPEN):
            name = (entry + " " + exit_[: -len(OPEN)]).strip() if exit_ != OPEN else entry
            opened.append((name, km, prices))
            continue
        if entry in known and exit_ in known:
            fixed.append((entry, exit_, km, prices))
            continue
        whole = entry + " " + exit_
        splits = [
            (whole[:i], whole[i + 1:])
            for i, c in enumerate(whole)
            if c == " " and whole[:i] in known and whole[i + 1:] in known
        ]
        if len(splits) != 1:
            sys.exit(f"cannot repair row {entry!r},{exit_!r}: {len(splits)} candidate splits")
        fixed.append((splits[0][0], splits[0][1], km, prices))
    return fixed, opened


def check(network, closed, opened):
    pairs = {}
    for a, b, km, prices in closed:
        if (a, b) in pairs and pairs[(a, b)] != (km, prices):
            sys.exit(f"{network}: {a} -> {b} listed twice with different values")
        pairs[(a, b)] = (km, prices)
    for (a, b), (km, prices) in pairs.items():
        if km <= 0:
            sys.exit(f"{network}: {a} -> {b} distance {km}")
        if not prices[4] <= prices[0] <= prices[1] <= prices[2] <= prices[3]:
            sys.exit(f"{network}: {a} -> {b} class prices out of order {prices}")
    one_way = [k for k in pairs if (k[1], k[0]) not in pairs]
    # Distances may differ a little by direction (ramps); prices must not, or the table is kept one-way.
    differ = [k for k in pairs if (k[1], k[0]) in pairs and pairs[(k[1], k[0])][1] != pairs[k][1]]
    one_way += differ
    return pairs, one_way, {name: prices for name, _, prices in opened}


def build(network, valid_from, path):
    rows = read_rows(path)
    with open(path, encoding="utf-8") as f:
        clean = "id_gare_entree" in f.readline()
    closed, opened = repair(rows, clean)
    pairs, one_way, barriers = check(network, closed, opened)
    stations = sorted({a for a, _ in pairs} | {b for _, b in pairs} | set(barriers))
    index = {s: i for i, s in enumerate(stations)}
    # Every pair has the same reverse (checked): each pair once, the app looks both directions up. Otherwise every
    # pair is kept as listed and the app never reverses one.
    symmetric = not one_way
    kept = sorted(
        (index[a], index[b], km, prices)
        for (a, b), (km, prices) in pairs.items()
        if not symmetric or index[a] < index[b]
    )
    print(
        f"{network} {valid_from}: {len(rows)} rows, {len(stations)} stations, {len(pairs)} pairs "
        f"({len(one_way)} without reverse), {len(barriers)} open barriers",
        file=sys.stderr,
    )
    return {
        "network": network,
        "validFrom": valid_from,
        "file": path.rsplit("/", 1)[-1],
        "symmetric": symmetric,
        "stations": stations,
        "closed": [[a, b, km, *p] for a, b, km, p in kept],
        "open": [[index[name], *p] for name, p in sorted(barriers.items())],
    }


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    tables = []
    for spec in sys.argv[2:]:
        network, valid_from, path = spec.split(":", 2)
        tables.append(build(network, valid_from, path))
    out = {
        "version": 1,
        "generated": date.today().isoformat(),
        "source": SOURCE,
        "licence": "Licence Ouverte 2.0",
        "tables": tables,
    }
    with open(sys.argv[1], "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main()
