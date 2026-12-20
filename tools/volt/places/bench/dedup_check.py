"""How many distinct places of a pack would a name + distance dedup collapse?
Pairs of places with the same folded name (or the same brand) closer than --radius metres, by category,
and groups of the pack that carry two different open SIRET (two registered establishments merged)."""
import argparse
import glob
import math
import os
import sqlite3
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from voltplaces.text import fold  # noqa: E402


def dist(a, b):
    dy = (a[0] - b[0]) * 111320
    dx = (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("--radius", type=float, default=250)
    ap.add_argument("--samples", type=int, default=15)
    a = ap.parse_args()
    for core in sorted(glob.glob(os.path.join(a.packs, "places-FR-*.sqlite"))):
        c = sqlite3.connect(core)
        rows = c.execute("select id, sid, name, cat, lat, lon, address, brand from place").fetchall()
        by = defaultdict(list)
        for r in rows:
            by[fold(r[2])].append(r)
        pairs, cats, samples = 0, Counter(), []
        for name, rs in by.items():
            if len(rs) < 2:
                continue
            for i in range(len(rs)):
                for j in range(i + 1, len(rs)):
                    d = dist(rs[i][4:6], rs[j][4:6])
                    if d <= a.radius:
                        pairs += 1
                        cats[rs[i][3]] += 1
                        if len(samples) < a.samples:
                            samples.append((round(d), rs[i][2], rs[i][6], rs[j][6]))
        siret = Counter()
        for (pid,) in c.execute("select place from ref where ns='siret'"):
            siret[pid] += 1
        multi = sum(1 for v in siret.values() if v > 1)
        print(f"== {os.path.basename(core)}: {len(rows)} lieux, {pairs} paires même nom < {a.radius:.0f} m, "
              f"{multi} lieux portant plusieurs SIRET")
        print("   catégories :", cats.most_common(8))
        for s in samples:
            print("  ", s)


if __name__ == "__main__":
    main()
