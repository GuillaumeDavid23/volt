#!/usr/bin/env python3
"""End-to-end search corpus (TESTERS_DATA.md §search speed): what the dev and holdout corpora do not cover.

    make_e2e_corpus.py NATIONAL_INDEX.sqlite PLACES_80.sqlite PLACES_62.sqlite HOLDOUT.tsv OUT_DIR

Families, volt_search_bench scenario format (11 columns), fixed seed:
  court      final queries of 2 or 3 characters that have one right answer (communes "Eu", "Pau", "Ay"...)
  latence    2-3 character prefixes with no single right answer: only the time to the first list is measured
             (expected name "-", radius 20 000 km: any result counts)
  national   communes outside the installed zones, searched from Abbeville (national index only)
  frontiere  a place of the other department's pack, searched from a town of the near side of the border
The holdout corpus is only read to leave out its targets (within 50 m); nothing of it is copied or reported.
"""

import math
import os
import random
import sqlite3
import sys
import unicodedata

SEED = 20261222
ABBEVILLE = (50.1055, 1.8335)
AMIENS = (49.8942, 2.2957)
HEADER = "# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote\texpected_cat\n"


def km(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 12742 * math.asin(math.sqrt(h))


def fold(s):
    s = unicodedata.normalize("NFD", s.lower())
    return "".join(ch for ch in s if unicodedata.category(ch) != "Mn")


def row(i, kind, query, user, name, target, radius, note):
    return (f"{i}\t{kind}\t{query}\t{user[0]:.5f}\t{user[1]:.5f}\t{name}\t{target[0]:.6f}\t{target[1]:.6f}\t"
            f"{radius}\t{note}\t-\n")


def holdout_targets(path):
    out = []
    for line in open(path, encoding="utf-8"):
        if line.startswith("#"):
            continue
        f = line.rstrip("\n").split("\t")
        if len(f) > 7:
            out.append((float(f[6]), float(f[7])))
    return out


def main(nat, p80, p62, holdout, out_dir):
    rnd = random.Random(SEED)
    n = sqlite3.connect(nat)
    communes = n.execute("SELECT code, name, dep, lat, lon, population FROM area WHERE level = 'commune' "
                         "AND population > 0").fetchall()
    # A name is only a right answer if no other commune of France shares it.
    names = {}
    for c in communes:
        names.setdefault(fold(c[1]), []).append(c)
    unique = [c for c in communes if len(names[fold(c[1])]) == 1]
    rows = []

    # court: every unique commune of 2-3 letters with at least 2 000 inhabitants, from Abbeville.
    short = sorted((c for c in unique if len(c[1]) <= 3 and c[5] >= 2000), key=lambda c: -c[5])
    for k, c in enumerate(short, 1):
        rows.append(row(f"E-C{k:03d}", "court", c[1], ABBEVILLE, c[1], (c[3], c[4]), 5000, f"dep={c[2]} pop={c[5]}"))

    # latence: the 2- and 3-letter prefixes that start the most inhabitants of the Somme and Pas-de-Calais.
    weight = {}
    for c in communes:
        if c[2] in ("80", "62"):
            f = fold(c[1])
            for L in (2, 3):
                if len(f) > L and f[:L].isalpha():
                    weight[f[:L]] = weight.get(f[:L], 0) + c[5]
    for k, pref in enumerate(sorted(weight, key=lambda p: -weight[p])[:40], 1):
        rows.append(row(f"E-L{k:03d}", "latence", pref, AMIENS if k % 2 else ABBEVILLE, "-", AMIENS, 20000000,
                        "latence seule"))

    # national: 40 unique communes of 5 000+ inhabitants outside 80 and 62, drawn by population.
    pool = [c for c in unique if c[2] not in ("80", "62") and c[5] >= 5000]
    picked = set()
    while len(picked) < 40:
        picked.add(rnd.choices(range(len(pool)), weights=[c[5] for c in pool])[0])
    for k, i in enumerate(sorted(picked), 1):
        c = pool[i]
        rows.append(row(f"E-N{k:03d}", "national", c[1], ABBEVILLE, c[1], (c[3], c[4]), 5000, f"dep={c[2]} pop={c[5]}"))

    # frontiere: places within 20 km of the other department, searched from a town of 2 000+ of that side.
    held = holdout_targets(holdout)
    towns = {d: [c for c in communes if c[2] == d and c[5] >= 2000] for d in ("80", "62")}
    for here, there, pack in (("80", "62", p62), ("62", "80", p80)):
        p = sqlite3.connect(pack)
        cands = p.execute("SELECT name, lat, lon, grp FROM place WHERE conf >= 0.8 AND length(name) >= 8 "
                          "AND grp IN ('food', 'shop', 'services', 'mobility', 'lodging', 'leisure')").fetchall()
        rnd.shuffle(cands)
        k = 0
        seen = set()
        for name, lat, lon, grp in cands:
            if fold(name) in seen or any(km((lat, lon), h) < 0.05 for h in held):
                continue
            town = min(towns[here], key=lambda c: km((c[3], c[4]), (lat, lon)))
            d = km((town[3], town[4]), (lat, lon))
            if not 5 <= d <= 20:
                continue
            seen.add(fold(name))
            k += 1
            rows.append(row(f"E-F{there}{k:02d}", "frontiere", name, (town[3], town[4]), name, (lat, lon), 250,
                            f"dep={there} depuis={town[1]} km={d:.0f} grp={grp}"))
            if k == 25:
                break

    os.makedirs(out_dir, exist_ok=True)
    path = os.path.join(out_dir, "e2e_search.tsv")
    with open(path, "w", encoding="utf-8") as f:
        f.write(HEADER)
        f.write(f"# Bout en bout VoltNav, make_e2e_corpus.py graine {SEED} : {len(rows)} recherches. Aucune cible "
                "du corpus gelé holdout_80_62.tsv.\n")
        f.writelines(rows)
    counts = {}
    for r in rows:
        counts[r.split("\t")[1]] = counts.get(r.split("\t")[1], 0) + 1
    print(path, counts)


if __name__ == "__main__":
    main(*sys.argv[1:6])
