#!/usr/bin/env python3
"""Energy of one trip from test telemetry exports, measured on one interval (docs/volt/reviews/DECOMPOSITION_ENERGIE_20DEC.md).

Usage: energy_decomposition.py TRIP.json EVENTS.json [EVENTS.json ...] [--end-ms MS]

TRIP.json is GET /telemetrie/v1/trips/<id>; EVENTS.json are GET .../sessions/<sid>/events. Pack voltage and current are
paired within 1.5 s and integrated (trapezoids, gaps over 10 s skipped) exactly between the first and the last measured
OBD2 level of the trip; the level drop is read on those same two points. Prints the net energy, the kWh per 100 % from
the ratio and from the regression of the level on the cumulated energy (with the residuals), and the first prediction
of the trip, never one made while driving. --end-ms closes a trip left open (crash). Reads local files only.

Then splits the departure error (predicted minus measured drop, in points, negative = more used than predicted) into
the same causes as DECOMPOSITION_ENERGIE_20DEC.md §3: the path actually driven (app forecast for the driven portion
versus the departure forecast), the model energy (measured U x I versus that forecast) and the conversion of energy
into points (measured kWh per point versus the capacity the model used), with the battery and outside temperatures
and the predicted auxiliaries beside it. Nothing is corrected: these are the inputs for the conversion learning that
waits for the cold/warm protocol.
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


def _last(events, etype, trip_id=None):
    found = [e for e in events if e['type'] == etype and (trip_id is None or e.get('trip') in (trip_id, None))]
    return found[-1]['f'] if found else {}


def _first_initial_contrib(events, trip_id):
    for e in events:
        if e['type'] == 'energy_contrib' and e.get('trip') in (trip_id, None) and e['f'].get('reason') in ('initial', None):
            return e['f']
    return {}


def _stats(values):
    if not values:
        return None
    return {'min': round(min(values), 1), 'mean': round(statistics.fmean(values), 1), 'max': round(max(values), 1),
            'n': len(values)}


def breakdown(trip, events, base, end_ms=None):
    """Causes of the departure error, in points. Each part is None when its inputs are missing, never guessed."""
    tr = trip['trip']
    tid = tr['trip']
    t0, t1 = tr['start_ms'], end_ms or tr['end_ms']
    start = _last(events, 'trip_start', tid)
    end = _last(events, 'trip_end', tid)
    contrib = _first_initial_contrib(events, tid)
    cap = start.get('effective_kwh') or start.get('usable_kwh') or tr.get('usable_kwh')
    first = base['first_prediction']
    predicted_drop = (first['soc_pct'] - first['soc_arrival_pct']
                      if first.get('soc_pct') is not None and first.get('soc_arrival_pct') is not None else None)
    drop, energy = base['drop_pts'], base['energy_kwh']
    kwh_per_pt = cap / 100 if cap else None
    pred_kwh = (contrib.get('predicted_wh') or tr.get('pred_wh') or 0) / 1000 or None
    driven_pred = end.get('driven_predicted_kwh')

    def pts(kwh):
        return None if kwh is None or not kwh_per_pt else round(kwh / kwh_per_pt, 2)

    out = {
        'capacity_model_kwh': cap,
        'capacity_source': start.get('capacity_source'),
        'heater': start.get('heater'),
        'kwh_per_100_measured': base['kwh_per_100_ratio'],
        'predicted_drop_pts': None if predicted_drop is None else round(predicted_drop, 2),
        'measured_drop_pts': drop,
        'error_pts': None if predicted_drop is None else round(predicted_drop - drop, 2),
        'path_pts': (None if driven_pred is None or pred_kwh is None else pts(pred_kwh - driven_pred)),
        'energy_pts': None if driven_pred is None else pts(driven_pred - energy),
        'conversion_pts': None if not kwh_per_pt else round(energy / kwh_per_pt - drop, 2),
        'driven_predicted_kwh': driven_pred,
        'battery_temp_c': _stats([v for _, v in signal(events, 'BATTERY_TEMP_AVG', t0, t1)]
                                 or [v for _, v in signal(events, 'BATTERY_TEMP_MIN', t0, t1)]),
        'outside_temp_c': _stats([e['f']['temp_c'] for e in events if e['type'] == 'weather'
                                  and t0 <= e['t'] <= t1 and isinstance(e['f'].get('temp_c'), (int, float))]),
        'predicted_wh': contrib.get('contrib') and {k: round(v) for k, v in contrib['contrib'].items()
                                                    if isinstance(v, (int, float))},
    }
    parts = [out[k] for k in ('path_pts', 'energy_pts', 'conversion_pts')]
    out['unexplained_pts'] = (None if out['error_pts'] is None or None in parts
                              else round(out['error_pts'] - sum(parts), 2))
    return out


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
    events = load(argv[1:])
    base = analyse(trip, events, end_ms)
    base['breakdown'] = breakdown(trip, events, base, end_ms)
    print(json.dumps(base, indent=1))


if __name__ == '__main__':
    main(sys.argv[1:])
