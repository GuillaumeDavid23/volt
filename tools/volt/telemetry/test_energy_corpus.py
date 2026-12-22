import unittest

import energy_corpus


def event(t, kind, **fields):
    return {"t": t, "type": kind, "trip": "x", "f": fields}


def prediction(t, soc, remaining, source="MEASURED"):
    return event(t, "energy_prediction", soc_pct=soc, soc_source=source, remaining_kwh=remaining, soc_arrival_pct=40.0)


class EnergyCorpusTest(unittest.TestCase):
    def test_only_durations_energies_and_levels(self):
        base = 1_900_000_000_000
        table = energy_corpus.rows([
            event(base, "energy_sample", kwh_used=1.0, kwh_regen=0.5),
            prediction(base + 1000, 60.0, 5.0),
            event(base + 9000, "energy_sample", kwh_used=1.4, kwh_regen=0.6),
            event(base + 10000, "route_recalc", reason="rebuilt"),
            prediction(base + 16000, 59.0, 4.8),
        ], "x")
        self.assertEqual(energy_corpus.csv(table).splitlines()[1:],
                         ["0,5.000,60.00,0.000,0,40.00", "15,4.800,59.00,0.300,1,40.00"])

    def test_refuses_a_hole_and_estimated_levels(self):
        meter = event(0, "energy_sample", kwh_used=1.0)
        with self.assertRaises(ValueError):
            energy_corpus.rows([meter, prediction(1, 60.0, 5.0), prediction(200, 59.0, 4.0)], "x")
        with self.assertRaises(ValueError):
            energy_corpus.rows([meter, prediction(1, 60.0, 5.0, "ESTIMATED"), prediction(9, 59.0, 4.0, "ESTIMATED")], "x")


if __name__ == "__main__":
    unittest.main()
