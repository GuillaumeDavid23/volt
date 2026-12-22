#!/usr/bin/env python3
"""Turns one telemetry trip into a file for the energy replay (android/libs/ev/src/test/resources/energy-replay).

usage: energy_corpus.py EVENTS.json TRIP_ID > trip-f.csv

EVENTS.json is an export of the session's events. Only durations, energies and levels are written: no place, no date,
no identifier. The result still belongs to the person who drove: a tester's trip is replayed privately, never committed
(the repository is public and their consent covers 30 days of analysis, not a publication). A trip with a hole is refused, since the corpus judges the model and not the recording.
"""
import json
import sys

MAX_GAP_S = 60
HEADER = "elapsed_s,remaining_kwh,level_pct,meter_kwh,new_route,shown_before_pct"


def seconds(event):
    t = event["t"]
    return t / 1000.0 if t > 1e11 else float(t)


def net_kwh(fields):
    if fields.get("kwh_used") is not None:
        return fields["kwh_used"] - (fields.get("kwh_regen") or 0.0)
    if fields.get("kwh_positive") is not None:
        # Sign not established: the battery gave more than it took back over a trip.
        return abs(fields["kwh_positive"] - (fields.get("kwh_negative") or 0.0))
    return None


def rows(events, trip):
    mine = sorted((e for e in events if e.get("trip") == trip or e["f"].get("trip") == trip), key=seconds)
    out, start, meter0, meter, new_route = [], None, None, None, False
    for e in mine:
        f = e["f"]
        if e["type"] == "energy_sample":
            value = net_kwh(f)
            meter = meter if value is None else value
        elif e["type"] == "route_recalc":
            new_route = bool(out)
        elif e["type"] == "energy_prediction":
            if f.get("soc_source") != "MEASURED" or f.get("remaining_kwh") is None or meter is None:
                continue
            if start is None:
                start, meter0 = seconds(e), meter
            at = seconds(e) - start
            if out and at - out[-1][0] > MAX_GAP_S:
                raise ValueError("hole of %d s after %d s: not a complete trip" % (at - out[-1][0], out[-1][0]))
            out.append((at, f["remaining_kwh"], f["soc_pct"], meter - meter0, int(new_route), f.get("soc_arrival_pct")))
            new_route = False
    if len(out) < 2:
        raise ValueError("no measured level with the model's energy for this trip")
    return out


def csv(table):
    lines = ["%d,%.3f,%.2f,%.3f,%d,%s" % (*r[:5], "" if r[5] is None else "%.2f" % r[5]) for r in table]
    return "\n".join([HEADER, *lines]) + "\n"


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    with open(sys.argv[1], encoding="utf-8") as f:
        data = json.load(f)
    try:
        sys.stdout.write(csv(rows(data["events"] if isinstance(data, dict) else data, sys.argv[2])))
    except ValueError as e:
        sys.exit(str(e))


if __name__ == "__main__":
    main()
