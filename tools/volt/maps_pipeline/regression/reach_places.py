#!/usr/bin/env python3
"""Measures how often Places access candidates are reachable by car on our maps.

  reach_places.py --bench build/volt_routing_bench --data /maps/ --resources data/ \
      --candidates sample.tsv --out reach.tsv

Input TSV: id, category, dept, kind, rank, confidence, lat, lon (header optional).
A candidate is reachable when a car route from the department's reference point
ends on a road at most --snap-m from it; a track, path or private service road
counts as "weak" (shown separately). Prints rates per kind and per category."""

import argparse
import collections
import json
import subprocess
import sys

WEAK = {"track", "path", "footway", "cycleway", "bridleway", "steps", "pedestrian", "service-driveway"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--resources", required=True)
    ap.add_argument("--candidates", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--snap-m", type=float, default=150.0)
    ap.add_argument("--clock", default="2026-12-18 22:00:00")
    a = ap.parse_args()

    run = subprocess.run(["faketime", a.clock, a.bench, f"--data_path={a.data}", f"--resources_path={a.resources}",
                          f"--reach={a.candidates}", f"--reach_snap_m={a.snap_m}"],
                         capture_output=True, text=True)
    if run.returncode:
        sys.stderr.write(run.stderr[-3000:])
        return 1
    rows = [json.loads(l) for l in run.stdout.splitlines() if l.startswith("{")]
    cols = ["id", "category", "dept", "kind", "rank", "confidence", "lat", "lon", "status", "snap_m", "road",
            "length_m", "time_s", "build_s"]
    with open(a.out, "w") as f:
        f.write("\t".join(cols) + "\n")
        for r in rows:
            f.write("\t".join(str(r[c]) for c in cols) + "\n")

    def verdict(r):
        if r["status"] != "Ok":
            return r["status"]
        return "weak" if r["road"] in WEAK else "ok"

    for key in ("kind", "category"):
        groups = collections.defaultdict(collections.Counter)
        for r in rows:
            groups[r[key]][verdict(r)] += 1
        print(f"\nper {key}: n, ok %, weak %, TooFar %, Unreachable %")
        for g, c in sorted(groups.items()):
            n = sum(c.values())
            print(f"{g}\t{n}\t" + "\t".join(f"{100 * c[v] / n:.1f}" for v in ("ok", "weak", "TooFar", "Unreachable")))
    print(f"\n{len(rows)} candidates, {sum(r['build_s'] for r in rows):.1f} s of routing")
    return 0


if __name__ == "__main__":
    sys.exit(main())
