#!/usr/bin/env python3
"""Compares two volt_routing_bench scenario runs (e.g. new France maps vs a reference).

  compare_bench.py new.jsonl [ref.jsonl] [--max_dist_change 0.10]

Prints one line per route (code, km, min, build time; deltas against the reference) and a summary:
routes found, failures, build time median and 90th percentile. Exit code 1 if a route found in the
reference fails now, or if the main route length changes by more than --max_dist_change (relative).
Only the tolls-allowed variant is compared (the no-toll variant is reported as found / failed)."""
import argparse
import json
import statistics
import sys


def load(path):
    out = {}
    for line in open(path):
        line = line.strip()
        if not line.startswith("{"):
            continue
        r = json.loads(line)
        if "id" in r and "tolls_allowed" in r:
            out[r["id"]] = r
    return out


def main_route(v):
    if v.get("code") != "NoError" or not v.get("routes"):
        return None
    return v["routes"][0]


def pct(values, q):
    values = sorted(values)
    return values[min(len(values) - 1, int(q * len(values)))] if values else float("nan")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("new")
    ap.add_argument("ref", nargs="?")
    ap.add_argument("--max_dist_change", type=float, default=0.10)
    a = ap.parse_args()
    new, ref = load(a.new), (load(a.ref) if a.ref else {})
    bad = 0
    builds, ref_builds = [], []
    print("id\tcode\tkm\tmin\tbuild_s\tnotoll\tref_km\td_km%\td_min%\tref_build_s")
    for rid, r in new.items():
        t = r["tolls_allowed"]
        m = main_route(t)
        nt = "ok" if main_route(r.get("tolls_avoided", {})) else r.get("tolls_avoided", {}).get("code", "-")
        builds.append(t.get("build_s", 0))
        line = [rid, t["code"], f"{m['distance_m'] / 1000:.1f}" if m else "-", f"{m['eta_s'] / 60:.0f}" if m else "-",
                f"{t.get('build_s', 0):.2f}", nt]
        if rid in ref:
            rt = ref[rid]["tolls_allowed"]
            rm = main_route(rt)
            ref_builds.append(rt.get("build_s", 0))
            if rm and not m:
                bad += 1
                line[1] += " (RÉGRESSION)"
            if rm and m:
                dk = m["distance_m"] / rm["distance_m"] - 1
                dt = m["eta_s"] / rm["eta_s"] - 1
                flag = " !" if abs(dk) > a.max_dist_change else ""
                bad += bool(flag)
                line += [f"{rm['distance_m'] / 1000:.1f}", f"{100 * dk:+.1f}{flag}", f"{100 * dt:+.1f}",
                         f"{rt.get('build_s', 0):.2f}"]
            else:
                line += ["-" if not rm else f"{rm['distance_m'] / 1000:.1f}", "", "", f"{rt.get('build_s', 0):.2f}"]
        print("\t".join(line))
    found = sum(1 for r in new.values() if main_route(r["tolls_allowed"]))
    print(f"\n{found}/{len(new)} itinéraires trouvés ; calcul médian {statistics.median(builds) if builds else 0:.2f} s, "
          f"90e centile {pct(builds, 0.9):.2f} s", end="")
    if ref_builds:
        print(f" (référence : médian {statistics.median(ref_builds):.2f} s, 90e centile {pct(ref_builds, 0.9):.2f} s)")
    else:
        print()
    print(f"{bad} problème(s)")
    return 1 if bad or found < len(new) else 0


if __name__ == "__main__":
    sys.exit(main())
