#!/usr/bin/env python3
"""Permanent destination-access cases: the car must reach the surveyed customer entrance from 4 directions.

  check_reach.py --bench build/volt_routing_bench --data /maps/ --resources data/

Each case of reach_cases.tsv is routed by `volt_routing_bench --reach --reach_compass_m=2000` (starts 2 km
north, east, south and west). A direction passes when its arrival is within 30 m of the entrance or its last
300 m pass within 15 m of it, and never within 15 m of the avoid point (delivery yard) when one is given.
Entrances come from the orthophoto survey (validation/access_corpus); targets are fixed coordinates so the
test does not depend on a Places pack version. Exit code 1 if any direction of any case fails. Needs faketime.
"""
import argparse
import csv
import json
import math
import os
import subprocess
import sys
import tempfile


def clock_prefix(clock):
    """faketime prefix; an empty clock runs at the real time (conditional access may then differ)."""
    return ["faketime", clock] if clock else []


HERE = os.path.dirname(os.path.abspath(__file__))
ARRIVAL_M, TAIL_M = 30.0, 15.0


def dist_m(a, b):
    dy = (a[0] - b[0]) * 111320.0
    dx = (a[1] - b[1]) * 111320.0 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def near_polyline(pts, p, r):
    if not pts:
        return False
    if any(dist_m(q, p) <= r for q in pts):
        return True
    # Segment test in a local frame (points every few metres are not guaranteed).
    k = math.cos(math.radians(p[0]))
    for a, b in zip(pts, pts[1:]):
        ax, ay = (a[1] - p[1]) * 111320.0 * k, (a[0] - p[0]) * 111320.0
        bx, by = (b[1] - p[1]) * 111320.0 * k, (b[0] - p[0]) * 111320.0
        vx, vy = bx - ax, by - ay
        L = vx * vx + vy * vy
        t = 0 if L == 0 else max(0.0, min(1.0, -(ax * vx + ay * vy) / L))
        if math.hypot(ax + t * vx, ay + t * vy) <= r:
            return True
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--resources", required=True)
    ap.add_argument("--clock", default="2026-12-18 22:00:00")
    args = ap.parse_args()
    cases = [r for r in csv.reader(open(os.path.join(HERE, "reach_cases.tsv")), delimiter="\t")
             if r and not r[0].startswith("#")]
    tmp = tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False)
    tmp.write("id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\n")
    for c in cases:
        tmp.write(f"{c[0]}\tcase\t0\tpin\t0\t1\t{c[1]}\t{c[2]}\n")
    tmp.close()
    cmd = clock_prefix(args.clock) + [args.bench, f"--data_path={args.data}", f"--resources_path={args.resources}",
           f"--reach={tmp.name}", "--reach_compass_m=2000"]
    res = subprocess.run(cmd, capture_output=True, text=True)
    os.unlink(tmp.name)
    out = {}
    for line in res.stdout.splitlines():
        try:
            r = json.loads(line)
        except json.JSONDecodeError:
            continue
        out[r["id"]] = r
    failures = 0 if res.returncode == 0 else 1
    if res.returncode:
        print(f"ÉCHEC banc : code {res.returncode}\n{res.stderr[-2000:]}")
    for c in cases:
        cid, ent = c[0], (float(c[3]), float(c[4]))
        avoid = (float(c[5]), float(c[6])) if len(c) > 6 and c[5] else None
        r = out.get(cid)
        if not r or len(r.get("arrivals", [])) != 4:
            print(f"ÉCHEC {cid}: aucun résultat complet du banc")
            failures += 1
            continue
        bad = []
        for a, name in zip(r["arrivals"], ("nord", "est", "sud", "ouest")):
            if a.get("status") != "Ok" or not a.get("proj"):
                bad.append(f"{name}: {a.get('status')}")
                continue
            tail = [tuple(q) for q in a.get("tail", [])] + [tuple(a["proj"])]
            d = dist_m(tuple(a["proj"]), ent)
            if avoid and near_polyline(tail, avoid, TAIL_M):
                bad.append(f"{name}: passe par le point à éviter")
            elif d > ARRIVAL_M and not near_polyline(tail, ent, TAIL_M):
                bad.append(f"{name}: arrivée à {d:.0f} m de l'entrée")
        failures += bool(bad)
        print(("ÉCHEC " if bad else "OK ") + f"{cid}: " + ("; ".join(bad) if bad else "4 directions à l'entrée"))
    print(f"{failures} échec(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
