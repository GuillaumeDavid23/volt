#!/usr/bin/env python3
"""Consistency checks of demo.json against the engine inputs; prints a summary, exits 1 on a failed check.

Usage: python3 -I check.py <demo.json> <irve_stations.pack>
"""
import gzip
import json
import sys
from collections import Counter


def main():
    demo = json.load(open(sys.argv[1]))
    stations = {}
    with gzip.open(sys.argv[2], "rt", encoding="utf-8") as f:
        for line in f:
            if line.startswith("#"):
                continue
            c = line.rstrip("\n").split("\t")
            stations[c[0]] = (float(c[1]), float(c[2]), float(c[3]))
    errors = []
    status = Counter()
    for r in demo["results"]:
        key = (r["scenario"], r["route"], r["vehicle"], r["soc"], r["season"])
        status[(r["scenario"], r["route"], r["status"])] += 1
        if r["status"] != "ok":
            continue
        cost = r["costEur"]
        if cost["total"] is not None and (cost["tolls"] is None or abs(cost["total"] - cost["energyUsed"] - cost["tolls"]) > 0.02):
            errors.append((key, "total != energyUsed + tolls"))
        if not 0 <= r["arrivalPct"] <= 100 or r["driveS"] <= 0 or r["energyKwh"] <= 0:
            errors.append((key, "implausible arrival, drive time or energy"))
        if r["totalS"] != r["driveS"] + r["chargeS"] and abs(r["totalS"] - r["driveS"] - r["chargeS"]) > 1:
            errors.append((key, "total != drive + charge"))
        if abs(sum(s["chargeS"] for s in r["stops"]) - r["chargeS"]) > len(r["stops"]) + 1:
            errors.append((key, "charge time != sum of stops"))
        last = 0
        for s in r["stops"]:
            st = stations.get(s["irveId"])
            if st is None:
                errors.append((key, "station not in pack", s["irveId"]))
            elif abs(st[0] - s["lat"]) > 1e-4 or abs(st[1] - s["lon"]) > 1e-4:
                errors.append((key, "station moved", s["irveId"]))
            if not s["departPct"] > s["arrivePct"]:
                errors.append((key, "no charge at", s["name"]))
            if not last <= s["routeKm"] <= r["distanceKm"]:
                errors.append((key, "stop order/position", s["name"]))
            last = s["routeKm"]
    if "origin" in demo and any(s["from"] != demo["origin"] for s in demo["scenarios"]):
        errors.append(("scenarios", "a trip does not start from the public origin"))
    for k, v in sorted(status.items()):
        print(k, v)
    ok = [r for r in demo["results"] if r["status"] == "ok"]
    for sc in [s["id"] for s in demo["scenarios"]]:
        for route in ("motorway", "noMotorway", "noToll"):
            rs = [r for r in ok if r["scenario"] == sc and r["route"] == route]
            if not rs:
                continue
            km = [r["distanceKm"] for r in rs]
            stops = Counter(len(r["stops"]) for r in rs)
            print(f"{sc} {route}: {len(rs)} ok, distance {min(km)}-{max(km)} km, stops {dict(sorted(stops.items()))}")
    print("errors:", len(errors))
    for e in errors[:20]:
        print(" ", e)
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
