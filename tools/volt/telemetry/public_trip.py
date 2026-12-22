#!/usr/bin/env python3
"""Makes the public counterpart of private replay trips: what the model and the gauge did, on a road that does not exist.

usage: public_trip.py PRIVATE_DIR PUBLIC_DIR

The energy still expected every 15 s is the print of a road: whoever suspects one can check it. The public files
therefore follow one made-up road shared by all of them, and keep from the real trip only:
 - its size: duration to 5 min, energy to 0.5 kWh, a level at departure to 10 points;
 - at twenty moments, how far the car strayed from the model (0.05 kWh) and its gauge from the energy used (0.1 point);
 - whether the route changed, at a moment that is always the same.
Only for trips whose driver agreed to a publication; a tester's trip is never published in any form.
"""
import csv
import pathlib
import sys

HEADER = "elapsed_s,remaining_kwh,level_pct,meter_kwh,new_route,shown_before_pct"
STEP_S = 15
KNOTS = 20
REROUTE_AT = 0.2
# Share of the energy used at each tenth of the made-up road: a town, a road, an expressway, a town again.
ROAD = [0.0, 0.06, 0.15, 0.27, 0.40, 0.54, 0.68, 0.79, 0.88, 0.94, 1.0]


def to_step(value, step):
    return round(round(value / step) * step, 6)


def between(knots, share):
    last = len(knots) - 1
    at = min(max(share, 0.0), 1.0) * last
    i = min(int(at), last - 1)
    return knots[i] + (knots[i + 1] - knots[i]) * (at - i)


def public(rows, kwh_per_point):
    first, last = rows[0], rows[-1]
    span = last["elapsed_s"] - first["elapsed_s"]
    truth = last["level_pct"] - last["remaining_kwh"] / kwh_per_point
    used, jumps = [0.0], 0.0
    for before, row in zip(rows, rows[1:]):
        step = before["remaining_kwh"] - row["remaining_kwh"]
        if row["new_route"]:
            jumps -= step
            step = 0.0
        used.append(used[-1] + step)
    strayed, hidden, error = [], [], []
    for k in range(KNOTS + 1):
        at = first["elapsed_s"] + span * k / KNOTS
        i = min(range(len(rows)), key=lambda n: abs(rows[n]["elapsed_s"] - at))
        row = rows[i]
        meter = row["meter_kwh"] - first["meter_kwh"]
        strayed.append(to_step(meter - used[i], 0.05))
        hidden.append(to_step(meter / kwh_per_point - (first["level_pct"] - row["level_pct"]), 0.1))
        error.append(to_step(row["shown_before_pct"] - truth, 0.1))

    duration = max(to_step(span, 300), 300)
    total = max(to_step(used[-1] + last["remaining_kwh"], 0.5), 0.5)
    left = to_step(last["remaining_kwh"], 0.1)
    start = to_step(first["level_pct"], 10)
    extra = to_step(jumps, 0.1) if any(r["new_route"] for r in rows) else None
    arrival = start - (total - left + strayed[-1]) / kwh_per_point + hidden[-1] - left / kwh_per_point
    out, changed = [], extra is None
    for s in range(0, int(duration) + 1, STEP_S):
        share = s / duration
        predicted = (total - left) * between(ROAD, share)
        meter = predicted + between(strayed, share)
        level = start - meter / kwh_per_point + between(hidden, share)
        new_route = not changed and share >= REROUTE_AT
        changed = changed or new_route
        remaining = total - predicted - (0.0 if changed else extra)
        out.append((s, remaining, level, meter, int(new_route), arrival + between(error, share)))
    return out


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    private, target = map(pathlib.Path, sys.argv[1:])
    for trip in csv.DictReader((private / "index.csv").open()):
        name = "trip-%s.csv" % trip["trip"]
        rows = [{k: float(v) for k, v in row.items()} for row in csv.DictReader((private / name).open())]
        lines = ["%d,%.3f,%.2f,%.3f,%d,%.2f" % row for row in public(rows, float(trip["kwh_per_point"]))]
        (target / name).write_text("\n".join([HEADER, *lines]) + "\n")


if __name__ == "__main__":
    main()
