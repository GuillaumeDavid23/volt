"""Tests of compare_rejeu.py: python3 -m unittest tools/volt/alpha5/test_compare_rejeu.py"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import compare_rejeu as cr  # noqa: E402

META = {"irvePackDate": "2026-12-20", "seasons": [1], "vehicles": [2], "plannerDefaults": {"arrivalMinSocPercent": 10},
        "energyEngineVersion": "a"}


def trip(stops=1, arrival=15.0, total=3600, detour=1.0, passes=1):
    return {"status": "ok", "stops": [{"detourKm": detour}] * stops, "arrivalPct": arrival, "totalS": total,
            "chargeS": 600, "engineLog": ["plan on x"] * passes}


def failed(reason="le routeur n'a pas construit l'itinéraire (ROUTE_FAILED)"):
    return {"status": "unavailable", "reason": reason, "engineLog": []}


K = ("annecy", "auto", "e208", 80, "ete")


class CompareRejeuTest(unittest.TestCase):
    def run_v(self, x, y, meta_b=None, exceptions=None):
        return cr.verdict(META, {K: x}, meta_b or META, {K: y}, exceptions or {})

    def test_identical_passes(self):
        v = self.run_v(trip(), trip())
        self.assertEqual(v["code"], 0)

    def test_each_rule(self):
        cases = {
            "plus_de_trajet": (trip(), failed("NO_FEASIBLE_PLAN")),
            "arret_en_plus": (trip(stops=1), trip(stops=2)),
            "arrivee_sous_minimum": (trip(arrival=15), trip(arrival=8)),
            "recharge_inutile": (trip(arrival=15), trip(arrival=35)),
            "plus_long": (trip(total=3600), trip(total=3600 + 700)),
            "detour": (trip(detour=1), trip(detour=7)),
            "route_failed_toujours": (failed(), failed()),
        }
        for rule, (x, y) in cases.items():
            v = self.run_v(x, y)
            self.assertIn((K, rule), v["failures"], rule)
            self.assertEqual(v["code"], 1, rule)

    def test_small_changes_are_not_regressions(self):
        v = self.run_v(trip(total=3600, detour=1), trip(total=3600 + 500, detour=5))
        self.assertEqual(v["code"], 0)

    def test_improvement(self):
        v = self.run_v(failed(), trip())
        self.assertEqual(v["code"], 0)
        self.assertEqual(v["improvements"], [K])

    def test_missing_case(self):
        v = cr.verdict(META, {K: trip()}, META, {}, {})
        self.assertEqual(v["missing_after"], [K])
        self.assertEqual(v["code"], 1)

    def test_different_parameters_refused(self):
        v = self.run_v(trip(), trip(), meta_b=dict(META, irvePackDate="2026-12-21"))
        self.assertEqual(v["code"], 2)
        v = self.run_v(trip(), trip(), meta_b=dict(META, energyEngineVersion="b"))
        self.assertEqual(v["code"], 0)
        self.assertTrue(v["notes"])

    def test_documented_exception(self):
        v = self.run_v(trip(stops=1), trip(stops=2), exceptions={K + ("arret_en_plus",): "borne retirée du paquet"})
        self.assertEqual(v["code"], 0)
        self.assertEqual(len(v["accepted"]), 1)
        v = self.run_v(trip(), trip(), exceptions={K + ("arret_en_plus",): "plus utile"})
        self.assertEqual(len(v["unused_exceptions"]), 1)

    def test_cost_warning(self):
        v = self.run_v(trip(passes=1), trip(passes=3))
        self.assertEqual(v["code"], 0)
        self.assertEqual(len(v["warnings"]), 1)


if __name__ == "__main__":
    unittest.main()
