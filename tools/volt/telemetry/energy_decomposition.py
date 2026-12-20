#!/usr/bin/env python3
"""Energy of one trip from test telemetry exports, measured on one interval (docs/volt/reviews/DECOMPOSITION_ENERGIE_20DEC.md).

Usage: energy_decomposition.py TRIP.json EVENTS.json [EVENTS.json ...] [--end-ms MS]

TRIP.json is GET /telemetrie/v1/trips/<id>; EVENTS.json are GET .../sessions/<sid>/events. Pack voltage and current are
paired within 1.5 s and integrated (trapezoids, gaps over 10 s skipped) exactly between the first and the last measured
OBD2 level of the trip; the level drop is read on those same two points. Prints the net energy, the kWh per 100 % from
the ratio and from the regression of the level on the cumulated energy (with the residuals), and the first prediction
of the trip, never one made while driving. --end-ms closes a trip left open (crash). Reads local files only.
"""
import bisect
import json
import statistics
import sys


def load(paths):
    events = []
    for p in paths:
        with open(p) as f:
            events += json.load(f)
    return events


def signal(events, name, t0, t1):
    return sorted(
        (e['t'], e['f']['value'])
        for e in events
        if e['type'] == 'obd_sample' and e['f'].get('signal') == name and t0 <= e['t'] <= t1
        and e['f'].get('origin', 'MEASURED') == 'MEASURED'
    )


def power(events, t0, t1):
    volts = signal(events, 'PACK_VOLTAGE', t0, t1)
    times = [t for t, _ in volts]
    out = []
    for t, amps in signal(events, 'PACK_CURRENT', t0, t1):
        k = bisect.bisect_left(times, t)
        j = min((j for j in (k - 1, k) if 0 <= j < len(volts)), key=lambda j: abs(times[j] - t))
        if abs(times[j] - t) < 1500:
            out.append((t, volts[j][1] * amps))
    return out


def energy_kwh(samples, a, b, max_gap_ms=10000):
    e = 0.0
    for (x1, p1), (x2, p2) in zip(samples, samples[1:]):
        lo, hi = max(x1, a), min(x2, b)
        if hi <= lo or x2 - x1 > max_gap_ms:
            continue
        at = lambda x: p1 + (p2 - p1) * (x - x1) / (x2 - x1)
        e += (at(lo) + at(hi)) / 2 * (hi - lo) / 1000 / 3.6e6
    return e


def analyse(trip, events, end_ms=None):
    tr = trip['trip']
    t0, t1 = tr['start_ms'], end_ms or tr['end_ms']
    samples = power(events, t0 - 5000, t1 + 5000)
    levels = signal(events, 'SOC_DISPLAY', t0, t1)
    ta, tb = levels[0][0], levels[-1][0]
    e = energy_kwh(samples, ta, tb)
    drop = levels[0][1] - levels[-1][1]
    xs = [energy_kwh(samples, ta, t) for t, _ in levels]
    ys = [s for _, s in levels]
    mx, my = statistics.fmean(xs), statistics.fmean(ys)
    slope = sum((x - mx) * (y - my) for x, y in zip(xs, ys)) / sum((x - mx) ** 2 for x in xs)
    residuals = statistics.pstdev([y - (my + slope * (x - mx)) for x, y in zip(xs, ys)])
    first = trip['predictions'][0] if trip.get('predictions') else {}
    return {
        'trip': tr['trip'][:8],
        'window_s': round((tb - ta) / 1000),
        'level_from': round(levels[0][1], 3),
        'level_to': round(levels[-1][1], 3),
        'drop_pts': round(drop, 3),
        'energy_kwh': round(e, 3),
        'kwh_per_100_ratio': round(e / drop * 100, 1) if drop > 0 else None,
        'kwh_per_100_slope': round(-100 / slope, 1) if slope < 0 else None,
        'residuals_pts': round(residuals, 3),
        'first_prediction': {k: first.get(k) for k in ('soc_pct', 'soc_arrival_pct', 'remaining_m')},
        'pred_wh': tr.get('pred_wh'),
    }


def main(argv):
    end_ms = None
    if '--end-ms' in argv:
        i = argv.index('--end-ms')
        end_ms = int(argv[i + 1])
        argv = argv[:i] + argv[i + 2:]
    if len(argv) < 2:
        sys.exit(__doc__)
    with open(argv[0]) as f:
        trip = json.load(f)
    print(json.dumps(analyse(trip, load(argv[1:]), end_ms), indent=1))


if __name__ == '__main__':
    main(sys.argv[1:])
