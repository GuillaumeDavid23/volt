#!/usr/bin/env python3
"""Charging-station access from the route (volt::ComputeAccess), on real motorway service areas.

  check_access.py --bench build/volt_routing_bench --data /maps/ --resources data/

near = same carriageway: detour < 300 s; far = other carriageway: detour > 600 s (next interchange and back).
Exit code 1 on any failure. Needs faketime (fixed clock, like check_regression.py)."""
import argparse
import json
import os
import subprocess
import sys
import tempfile


def clock_prefix(clock):
    """faketime prefix; an empty clock runs at the real time (conditional access may then differ)."""
    return ["faketime", clock] if clock else []


HERE = os.path.dirname(os.path.abspath(__file__))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--resources", required=True)
    ap.add_argument("--clock", default="2026-12-18 22:00:00")
    a = ap.parse_args()
    fails = 0
    for line in open(os.path.join(HERE, "access_cases.tsv")):
        if line.startswith("#") or not line.strip():
            continue
        cid, flat, flon, tlat, tlon, slat, slon, expect, note = line.rstrip("\n").split("\t")
        with tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False) as f:
            f.write(f"{cid}\taccess\tcar\t{flat}\t{flon}\t{tlat}\t{tlon}\t{note}\n")
        out = subprocess.run(clock_prefix(a.clock) + [a.bench, f"--data_path={a.data}", f"--resources_path={a.resources}",
                              f"--scenarios={f.name}", "--launches=1", f"--access={slat},{slon}"],
                             capture_output=True, text=True).stdout
        os.unlink(f.name)
        try:
            st = json.loads(out.strip().splitlines()[-1])["tolls_allowed"]["access"]["stations"][0]
        except (IndexError, KeyError, ValueError):
            print(f"FAIL {cid}: no result")
            fails += 1
            continue
        d = st["detour_s"]
        ok = st["status"] == "Ok" and ((expect == "near" and d < 300) or (expect == "far" and d > 600))
        fails += not ok
        print(f"{'OK  ' if ok else 'FAIL'} {cid}: {st['status']} detour {d:.0f} s ({expect})")
    print(f"{fails} échec(s)")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
