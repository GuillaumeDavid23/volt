#!/usr/bin/env python3
"""Permanent routing regression cases on real maps (VoltNav or Organic Maps).

Runs volt_routing_bench on routes.tsv at a fixed clock (conditional access, e.g. markets, depends on
the time), writes one GeoJSON per route and checks expected.json: route found, distance range, and no
reversal outside roundabouts (U-turn at the tip of a median, see the Abbeville case).

  check_regression.py --bench build/volt_routing_bench --data /maps/ --resources data/ [--out dir]
Exit code 1 if a case fails. Needs faketime.
"""
import argparse, json, os, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from route_quality import analyse  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", required=True)
    ap.add_argument("--data", required=True, help="writable dir with <version>/*.mwm")
    ap.add_argument("--resources", required=True)
    ap.add_argument("--clock", default="2026-12-18 22:00:00", help="faketime clock (a Friday night)")
    ap.add_argument("--out", default=None)
    args = ap.parse_args()
    out = args.out or tempfile.mkdtemp(prefix="volt_regression_")
    os.makedirs(out, exist_ok=True)
    expected = json.load(open(os.path.join(HERE, "expected.json")))
    cmd = ["faketime", args.clock, args.bench, f"--data_path={args.data}", f"--resources_path={args.resources}",
           "--launches=1", "--label=reg", f"--scenarios={os.path.join(HERE, 'routes.tsv')}", f"--geojson_dir={out}"]
    res = subprocess.run(cmd, capture_output=True, text=True, check=True)
    failures = 0
    for line in res.stdout.splitlines():
        r = json.loads(line)
        exp = expected.get(r["id"])
        if not exp:
            continue
        t = r["tolls_allowed"]
        problems = []
        if t["code"] != "NoError":
            problems.append(t["code"])
        else:
            km = t["routes"][0]["distance_m"] / 1000
            lo, hi = exp["dist_km"]
            if not lo <= km <= hi:
                problems.append(f"distance {km:.1f} km hors de [{lo}, {hi}]")
            q = analyse(os.path.join(out, f"reg_{r['id']}.geojson"))
            if exp.get("no_reversal") and q["reversals"]:
                problems.append(f"demi-tour hors giratoire en {q['reversals']}")
        status = "OK " if not problems else "ÉCHEC"
        failures += bool(problems)
        print(f"{status} {r['id']}: " + ("; ".join(problems) if problems else f"{km:.1f} km"))
    print(f"{failures} échec(s), tracés dans {out}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
