#!/usr/bin/env python3
"""Routes that cross every border between two regions, for volt_routing_bench.

For each pair of neighbouring regions (data/borders/*.poly), up to N points of their shared border
are taken; from each, one end is placed a few km inside each region (towards its centre) and the
route between them must go through the cross-mwm transitions of both maps. A border whose routes
fail, or are much longer than the straight line, points at a broken connection between two maps,
in particular between two zones generated separately.

  border_routes.py --borders data/borders --prefix France_ --per-border 2 --offset-km 6 > routes.tsv

Standard library only. Output columns: id, category, vehicle, lat1, lon1, lat2, lon2, note.
"""

import argparse
import math
import os
import sys

EARTH_KM = 6371.0


def load_poly(path):
    rings, cur, hole = [], None, False
    with open(path) as f:
        next(f, None)  # name
        for line in f:
            s = line.strip()
            if not s:
                continue
            if s == "END":
                if cur is not None:
                    if not hole:
                        rings.append(cur)
                    cur = None
                continue
            parts = s.split()
            if cur is None:
                hole = s.startswith("!")
                cur = []
                continue
            cur.append((float(parts[0]), float(parts[1])))  # lon, lat
    return rings


def inside(lon, lat, ring):
    c, j = False, len(ring) - 1
    for i, (xi, yi) in enumerate(ring):
        xj, yj = ring[j]
        if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi) + xi:
            c = not c
        j = i
    return c


def km(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[1], a[0], b[1], b[0]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * EARTH_KM * math.asin(math.sqrt(h))


def centroid(rings):
    big = max(rings, key=len)
    return (sum(p[0] for p in big) / len(big), sum(p[1] for p in big) / len(big))


def towards(p, target, dist_km):
    d = km(p, target)
    if d < 1e-6:
        return p
    t = min(1.0, dist_km / d)
    return (p[0] + (target[0] - p[0]) * t, p[1] + (target[1] - p[1]) * t)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--borders", required=True)
    ap.add_argument("--prefix", default="France_")
    ap.add_argument("--regions", help="file with one region per line (default: all with the prefix)")
    ap.add_argument("--per-border", type=int, default=2)
    ap.add_argument("--offset-km", type=float, default=6.0)
    ap.add_argument("--touch-m", type=float, default=200.0, help="vertices this close are a shared border")
    ap.add_argument(
        "--skip",
        default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "border_routes_skip.txt"),
        help="pairs of regions whose polygons touch only at sea (no road can cross), one 'A|B' per line",
    )
    args = ap.parse_args()

    if args.regions:
        names = [line.strip() for line in open(args.regions) if line.strip()]
    else:
        names = sorted(f[:-5] for f in os.listdir(args.borders) if f.startswith(args.prefix) and f.endswith(".poly"))
    polys = {n: load_poly(os.path.join(args.borders, n + ".poly")) for n in names}
    skip = set()
    if args.skip and os.path.exists(args.skip):
        for line in open(args.skip):
            line = line.split("#")[0].strip()
            if "|" in line:
                a, b = (x.strip() for x in line.split("|"))
                skip.add((min(a, b), max(a, b)))
    cent = {n: centroid(r) for n, r in polys.items()}

    cell = 0.01  # ≈ 1 km grid of vertices
    grid = {}
    for n, rings in polys.items():
        for ring in rings:
            for p in ring[::2]:
                grid.setdefault((int(p[0] / cell), int(p[1] / cell)), []).append((n, p))

    shared = {}
    for (gx, gy), pts in grid.items():
        near = list(pts)
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                if dx or dy:
                    near += grid.get((gx + dx, gy + dy), [])
        for n, p in pts:
            for m, q in near:
                if m > n and km(p, q) * 1000 <= args.touch_m:
                    shared.setdefault((n, m), []).append(p)

    def region_of(pt, candidates):
        for n in candidates:
            if any(inside(pt[0], pt[1], r) for r in polys[n]):
                return n
        return None

    out = sys.stdout
    out.write("#id\tcategory\tvehicle\tlat1\tlon1\tlat2\tlon2\tnote\n")
    missing = []
    for (a, b), pts in sorted(shared.items()):
        if (a, b) in skip:
            continue
        pts.sort()
        k = max(1, args.per_border)
        # Spread over the border first, then try the other shared points until k routes are placed.
        order = [(2 * i + 1) * len(pts) // (2 * k) for i in range(k)]
        order += [i for i in range(0, len(pts), max(1, len(pts) // 40)) if i not in order]
        written = 0
        short = lambda n: n[len(args.prefix):] if n.startswith(args.prefix) else n
        for idx in order:
            if written == k:
                break
            p = pts[idx]
            pa = towards(p, cent[a], args.offset_km)
            pb = towards(p, cent[b], args.offset_km)
            if region_of(pa, [a, b]) != a or region_of(pb, [a, b]) != b:
                continue
            rid = f"border-{short(a)}--{short(b)}-{written}".replace(" ", "_")
            out.write(f"{rid}\tborder\tcar\t{pa[1]:.5f}\t{pa[0]:.5f}\t{pb[1]:.5f}\t{pb[0]:.5f}\t{a} -> {b}\n")
            written += 1
        if not written:
            missing.append((a, b))
    print(f"{len(shared)} borders, {len(missing)} without a usable crossing point", file=sys.stderr)
    for a, b in missing:
        print("  no point:", a, "|", b, file=sys.stderr)


if __name__ == "__main__":
    main()
