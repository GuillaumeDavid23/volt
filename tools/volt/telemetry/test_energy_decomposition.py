#!/usr/bin/env python3
"""Departure error split of energy_decomposition.py on a synthetic trip shaped like trip 2 of 20/12."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import energy_decomposition as ed  # noqa: E402

T0 = 1_000_000


def obd(t, name, value):
    return {'type': 'obd_sample', 't': t, 'trip': None, 'f': {'signal': name, 'value': value, 'origin': 'MEASURED'}}


def trip_two():
    """759 s at a constant 8 320 W: 1.754 kWh, level 52.66 -> 47.87 %."""
    events = [
        {'type': 'trip_start', 't': T0, 'trip': 'abcdef12', 'f': {'usable_kwh': 46.3, 'heater': 'resistive'}},
        {'type': 'energy_contrib', 't': T0, 'trip': 'abcdef12',
         'f': {'reason': 'initial', 'predicted_wh': 1363.0, 'contrib': {'aux_wh': 271.0, 'regen_wh': -376.0}}},
        {'type': 'weather', 't': T0 + 5000, 'trip': None, 'f': {'temp_c': 6.0}},
    ]
    duration = 759_000
    watts = 1.754 * 3.6e6 / (duration / 1000)
    for t in range(0, duration + 1, 2000):
        events.append(obd(T0 + t, 'PACK_VOLTAGE', 350.0))
        events.append(obd(T0 + t, 'PACK_CURRENT', watts / 350.0))
    for t in range(0, duration + 1, 10_000):
        events.append(obd(T0 + t, 'SOC_DISPLAY', 52.66 - 4.79 * t / duration))
        events.append(obd(T0 + t, 'BATTERY_TEMP_AVG', 9.0 + t / duration))
    events.append(obd(T0 + duration, 'SOC_DISPLAY', 52.66 - 4.79))
    events.append({'type': 'trip_end', 't': T0 + duration, 'trip': 'abcdef12',
                   'f': {'driven_observed_kwh': 1.75, 'driven_predicted_kwh': 1.470}})
    trip = {'trip': {'trip': 'abcdef12', 'start_ms': T0, 'end_ms': T0 + duration},
            'predictions': [{'soc_pct': 52.66, 'soc_arrival_pct': 52.66 - 1.363 / 0.463}]}
    return trip, events


class Breakdown(unittest.TestCase):
    def test_parts_add_up_to_the_error(self):
        trip, events = trip_two()
        base = ed.analyse(trip, events)
        b = ed.breakdown(trip, events, base)
        self.assertAlmostEqual(b['error_pts'], -1.84, delta=0.02)
        self.assertAlmostEqual(b['path_pts'], -0.23, delta=0.01)
        self.assertAlmostEqual(b['energy_pts'], -0.61, delta=0.02)
        self.assertAlmostEqual(b['conversion_pts'], -1.00, delta=0.02)
        self.assertAlmostEqual(b['unexplained_pts'], 0.0, delta=0.03)
        self.assertEqual(b['battery_temp_c']['min'], 9.0)
        self.assertEqual(b['outside_temp_c']['mean'], 6.0)
        self.assertEqual(b['predicted_wh']['aux_wh'], 271)
        self.assertEqual(b['heater'], 'resistive')

    def test_missing_inputs_stay_missing(self):
        trip, events = trip_two()
        events = [e for e in events if e['type'] not in ('trip_end', 'trip_start', 'energy_contrib')]
        base = ed.analyse(trip, events)
        b = ed.breakdown(trip, events, base)
        self.assertIsNone(b['path_pts'])
        self.assertIsNone(b['energy_pts'])
        self.assertIsNone(b['conversion_pts'])
        self.assertIsNone(b['unexplained_pts'])


if __name__ == '__main__':
    unittest.main()
