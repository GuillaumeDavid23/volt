#!/usr/bin/env python3
"""Permanent routing regression cases on real maps (VoltNav or Organic Maps).

Runs volt_routing_bench on routes.tsv at a fixed clock (conditional access, e.g. markets, depends on
the time), writes one GeoJSON per route and checks expected.json: route found, distance range, and no
reversal outside roundabouts (U-turn at the tip of a median, see the Abbeville case).

  check_regression.py --bench build/volt_routing_bench --data /maps/ --resources data/ [--out dir]
Exit code 1 if a case fails, has no result (empty or truncated bench output) or the bench fails. Needs faketime.
"""
import argparse, json, os, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from route_quality import analyse  # noqa: E402


def clock_prefix(clock):
    """faketime prefix; an empty clock runs at the real time (conditional access may then differ)."""
    return ["faketime", clock] if clock else []



def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", required=True)
    ap.add_argument("--data", required=True, help="writable dir with <version>/*.mwm")
    ap.add_argument("--resources", required=True)
    ap.add_argument("--clock", default="2026-12-18 22:00:00", help="faketime clock (a Friday night); empty = real clock (no faketime)")
    ap.add_argument("--out", default=None)
    args = ap.parse_args()
    out = args.out or tempfile.mkdtemp(prefix="volt_regression_")
    os.makedirs(out, exist_ok=True)
    expected = json.load(open(os.path.join(HERE, "expected.json")))
    maps = {f[:-4] for _, _, files in os.walk(args.data) for f in files if f.endswith(".mwm")}
    cmd = clock_prefix(args.clock) + [args.bench, f"--data_path={args.data}", f"--resources_path={args.resources}",
           "--launches=1", "--label=reg", f"--scenarios={os.path.join(HERE, 'routes.tsv')}", f"--geojson_dir={out}"]
    res = subprocess.run(cmd, capture_output=True, text=True)
    failures = 0
    if res.returncode != 0:
        print(f"ÉCHEC banc : code {res.returncode}\n{res.stderr[-2000:]}")
        failures += 1
    seen = set()
    for line in res.stdout.splitlines():
        if not line.strip():
            continue
        try:
            r = json.loads(line)
        except json.JSONDecodeError:
            print(f"ÉCHEC ligne illisible : {line[:200]}")
            failures += 1
            continue
        exp = expected.get(r.get("id"))
        if not exp:
            continue
        seen.add(r["id"])
        t = r["tolls_allowed"]
        problems = []
        km = 0.0
        if t["code"] != "NoError":
            problems.append(t["code"])
        elif not t.get("routes"):
            problems.append("aucun itinéraire")
        else:
            km = t["routes"][0]["distance_m"] / 1000
            # Some ranges depend on the map set (a missing region forces a detour).
            part = exp.get("partial")
            lo, hi = part["dist_km"] if part and part["missing_map"] not in maps else exp["dist_km"]
            if not lo <= km <= hi:
                problems.append(f"distance {km:.1f} km hors de [{lo}, {hi}]")
            geo = os.path.join(out, f"reg_{r['id']}.geojson")
            if not os.path.exists(geo):
                problems.append("tracé absent")
            else:
                q = analyse(geo)
                if exp.get("no_reversal") and q["reversals"]:
                    problems.append(f"demi-tour hors giratoire en {q['reversals']}")
        status = "OK " if not problems else "ÉCHEC"
        failures += bool(problems)
        print(f"{status} {r['id']}: " + ("; ".join(problems) if problems else f"{km:.1f} km"))
    # A case that produced no result is a failure: an empty or truncated run must never pass.
    for missing in sorted(k for k in expected if not k.startswith("_") and k not in seen):
        print(f"ÉCHEC {missing}: aucun résultat du banc")
        failures += 1
    print(f"{failures} échec(s), tracés dans {out}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
