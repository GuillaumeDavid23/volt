#!/usr/bin/env python3
"""Flags a route that is calculated but bad: a trip the bench found, yet longer or much slower than the references.

  quality_check.py <bench.jsonl> [references.tsv]

bench.jsonl is the output of volt_routing_bench (fast profile, tolls allowed and avoided). references.tsv holds, for
each scenario id, the distance and duration of external engines (OSRM, Valhalla) between the same two town points,
measured once and kept in the repository: the check itself never calls a service. Alerts, exit code 1:

- toll-detour: the router's first route has tolls that save less than 5 min or 5 % of the toll-free time (the engine's
  ChoiceParams rule, TollChoice.kt in the app) and is longer than the toll-free one. The app shows the toll-free route
  first in that case; the alert says the router still ranks it first (Amiens -> Arras: 102 km by A29 + A1 for 3 min).
- longer: the first route is more than 25 % longer than the shortest reference.
- duration: its duration is out of [0.70, 1.30] times the mean duration of the references.
"""
import json
import sys
from collections import defaultdict

MIN_TOLL_GAIN_S, MIN_TOLL_GAIN_RATIO = 5 * 60, 0.05
MAX_DISTANCE_RATIO = 1.25
DURATION_RATIOS = (0.70, 1.30)


def references(path):
    refs = defaultdict(list)
    for line in open(path, encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        sid, source, km, minutes = line.rstrip("\n").split("\t")[:4]
        refs[sid].append((source, float(km), float(minutes)))
    return refs


def first(result):
    routes = (result or {}).get("routes") or []
    return routes[0] if result and result.get("code") in ("NoError", "HasWarnings") and routes else None


def check(line, refs):
    alerts = []
    sid = line["id"]
    best, free = first(line.get("tolls_allowed")), first(line.get("tolls_avoided"))
    if best is None:
        return sid, None, alerts
    if free is not None and best["toll_m"] > 200 and free["toll_m"] <= 200:
        gain = free["eta_s"] - best["eta_s"]
        if (gain < MIN_TOLL_GAIN_S or gain < MIN_TOLL_GAIN_RATIO * free["eta_s"]) and best["distance_m"] > free["distance_m"]:
            alerts.append("toll-detour: %.0f km with tolls for %.0f s saved, %.0f km without"
                          % (best["distance_m"] / 1000, gain, free["distance_m"] / 1000))
    shown = best
    if refs.get(sid):
        km, minutes = shown["distance_m"] / 1000, shown["eta_s"] / 60
        shortest = min(r[1] for r in refs[sid])
        mean = sum(r[2] for r in refs[sid]) / len(refs[sid])
        if km > MAX_DISTANCE_RATIO * shortest:
            alerts.append("longer: %.0f km, shortest reference %.0f km" % (km, shortest))
        if not DURATION_RATIOS[0] * mean <= minutes <= DURATION_RATIOS[1] * mean:
            alerts.append("duration: %.0f min, references %.0f min on average" % (minutes, mean))
    return sid, shown, alerts


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    refs = references(sys.argv[2]) if len(sys.argv) > 2 else {}
    failed = 0
    for raw in open(sys.argv[1], encoding="utf-8"):
        sid, shown, alerts = check(json.loads(raw), refs)
        if shown is None:
            print("%-28s not found" % sid)
            continue
        ref = " ".join("%s %.0f km %.0f min" % r for r in refs.get(sid, []))
        print("%-28s %6.1f km %4.0f min | %s" % (sid, shown["distance_m"] / 1000, shown["eta_s"] / 60, ref or "-"))
        for a in alerts:
            print("    ALERT " + a)
        failed += bool(alerts)
    print("%d scenario(s) with an alert" % failed)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
