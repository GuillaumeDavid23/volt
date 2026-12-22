"""Independent national check of fuel station brands (FUEL_DATA.md §3.6, protocol set before measuring).

    python3 bench/fuel_brands_eval.py PRICES.tsv.gz OSM_BRANDS.tsv.gz obs_overture.parquet [--seed=20261222]

Reference: AllThePlaces stations of Overture (brands' own locators). The neighbour rule is rebuilt from Overture
without AllThePlaces. Prints aggregates only.
"""

from __future__ import annotations

import argparse
import gzip
import math
import os
import random
import sys

import duckdb

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "fuel"))
import brand_names  # noqa: E402
import brands as nb  # noqa: E402

TARGET = {"HIGH": 0.97, "MEDIUM": 0.90, "LOW": 0.70}
RANK = {"HIGH": 3, "MEDIUM": 2, "LOW": 1}
EXCLUDED_DEPS = {"80", "62"}


def _m(la1, lo1, la2, lo2):
    return math.hypot((lo2 - lo1) * math.cos(math.radians((la1 + la2) / 2)), la2 - la1) * 111_320


def wilson(k, n, z=1.96):
    if n == 0:
        return (0.0, 0.0)
    p = k / n
    d = 1 + z * z / n
    c = p + z * z / (2 * n)
    r = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return ((c - r) / d, (c + r) / d)


class Grid:
    def __init__(self, pts, cell=200):
        self.cell, self.g = cell, {}
        for p in pts:
            self.g.setdefault((int(p[1] * cell), int(p[2] * cell)), []).append(p)

    def near(self, lat, lon, m):
        out = []
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for p in self.g.get((int(lat * self.cell) + dy, int(lon * self.cell) + dx), []):
                    d = _m(lat, lon, p[1], p[2])
                    if d <= m:
                        out.append((d, p))
        return sorted(out, key=lambda x: x[0])


class NeighbourIndex(nb.Brands):
    """brands.Brands, fed from Overture rows instead of the brands pack."""

    def __init__(self, rows):
        self.grid = {}
        for b, la, lo in rows:
            if b in nb.OIL or b in nb.SUPERMARKETS:
                self.grid.setdefault((int(la * 100), int(lo * 100)), []).append((b, la, lo))


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("prices")
    ap.add_argument("osm_brands")
    ap.add_argument("overture")
    ap.add_argument("--seed", type=int, default=20261222)
    ap.add_argument("--n", type=int, default=400)
    ap.add_argument("--offset", type=int, default=0, help="first rank of the draw (400: the second sample)")
    a = ap.parse_args(argv)

    stations = []
    with gzip.open(a.prices, "rt", encoding="utf-8") as f:
        for ln in f:
            if not ln.startswith("#"):
                c = ln.rstrip("\n").split("\t")
                stations.append((c[0], float(c[1]), float(c[2]), int(c[3]), c[9]))
    osm = {}
    with gzip.open(a.osm_brands, "rt", encoding="utf-8") as f:
        for ln in f:
            if not ln.startswith("#"):
                c = ln.rstrip("\n").split("\t")
                osm[c[0]] = (c[2], c[3], c[4])  # group, conf, src

    con = duckdb.connect()
    con.execute("SET memory_limit='3GB'")
    ref_rows = con.execute(
        f"SELECT brand, lat, lon FROM '{a.overture}' WHERE cat = 'mobility.fuel' AND brand IS NOT NULL "
        "AND provider LIKE '%AllThePlaces%'").fetchall()
    nb_rows = con.execute(
        f"SELECT brand, lat, lon FROM '{a.overture}' WHERE brand IS NOT NULL "
        "AND provider NOT LIKE '%AllThePlaces%'").fetchall()
    ref = Grid([(brand_names.lookup(b)[1], la, lo) for b, la, lo in ref_rows if brand_names.lookup(b)])
    neighbours = NeighbourIndex(nb_rows)

    with_ref = []
    for sid, la, lo, pm, pc in stations:
        if pc[:2] in EXCLUDED_DEPS or pm > 100:
            continue
        groups = {p[0] for _, p in ref.near(la, lo, 100)}
        if len(groups) == 1:
            with_ref.append((sid, la, lo, pc, groups.pop()))
    random.Random(a.seed).shuffle(with_ref)
    sample = with_ref[a.offset: a.offset + a.n]

    def judge(pred):
        """pred: sid -> (group, conf). Returns {conf: [right, n]} and coverage."""
        out = {k: [0, 0] for k in RANK}
        for sid, la, lo, pc, g in sample:
            p = pred(sid, la, lo)
            if p:
                out[p[1]][1] += 1
                out[p[1]][0] += p[0] == g
        return out

    def osm_pred(sid, la, lo):
        x = osm.get(sid)
        return (x[0], x[1]) if x else None

    def nb_pred(sid, la, lo):
        x = neighbours.of(la, lo)
        return (brand_names.lookup(x[0])[1], x[1]) if x else None

    def combined(sid, la, lo):
        c = [x for x in (osm_pred(sid, la, lo), nb_pred(sid, la, lo)) if x]
        return max(c, key=lambda x: RANK[x[1]]) if c else None  # max keeps the first (OSM) on a tie

    def agreeing(sid, la, lo):
        """§3.6.2: HIGH only when the OSM brand tag and the neighbouring shops give the same group."""
        x = osm_pred(sid, la, lo)
        if not x or x[1] != "HIGH":
            return None
        n = nb_pred(sid, la, lo)
        return (x[0], "HIGH") if n and n[0] == x[0] else (x[0], "MEDIUM")

    print(f"reference stations: {len(with_ref)} (outside 80/62, positions to 100 m); sample {len(sample)}, "
          f"{len({s[3][:2] for s in sample})} departments, seed {a.seed}")
    print(f"ranks {a.offset + 1}-{a.offset + len(sample)}")
    for name, pred in (("osm", osm_pred), ("neighbours", nb_pred), ("combined", combined),
                       ("osm_tag_and_neighbours", agreeing)):
        res = judge(pred)
        given = sum(v[1] for v in res.values())
        print(f"{name}: brand given {given}/{len(sample)}")
        for conf in ("HIGH", "MEDIUM", "LOW"):
            k, n = res[conf]
            if n:
                lo_, hi_ = wilson(k, n)
                verdict = "meets" if k / n >= TARGET[conf] else "MISSES"
                print(f"  {conf:6} {k}/{n} = {100 * k / n:.1f} % (95 % CI {100 * lo_:.1f}-{100 * hi_:.1f}) "
                      f"target {100 * TARGET[conf]:.0f} % {verdict}")
    cover = {k: 0 for k in RANK}
    for sid, la, lo, pm, pc in stations:
        p = combined(sid, la, lo)
        if p:
            cover[p[1]] += 1
    print("all stations, combined: " + ", ".join(f"{k} {v}" for k, v in cover.items())
          + f", none {len(stations) - sum(cover.values())} of {len(stations)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
