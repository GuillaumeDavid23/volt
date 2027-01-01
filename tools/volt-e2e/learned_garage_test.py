#!/usr/bin/env python3
"""python3 tools/volt-e2e/learned_garage_test.py"""

import copy
import unittest

from learned_garage import DRIVES, check, teach


def garage():
    return {"version": 1, "selectedId": "b", "vehicles": [{"id": "a", "name": "A"}, {"id": "b", "name": "B"}]}


class LearnedGarageTest(unittest.TestCase):
    def test_the_car_chosen_learns(self):
        first, second = teach(garage())["vehicles"]
        self.assertNotIn("learned", first)
        self.assertEqual(DRIVES, len(second["learned"]["samples"]))

    def test_what_was_learned_stays_even_moved_to_the_earlier_engine(self):
        before = teach(garage())
        self.assertEqual("", check(before, before))
        after = copy.deepcopy(before)
        learned = after["vehicles"][1]["learned"]
        learned |= {"engine": "energy-2.2", "earlier": learned.pop("samples")}
        self.assertEqual("", check(before, after))
        del learned["earlier"]
        self.assertIn("0 drives kept", check(before, after))

    def test_a_car_lost_or_changed_is_told(self):
        before = teach(garage())
        self.assertTrue(check(before, {"version": 1, "vehicles": []}))
        self.assertTrue(check(before, before | {"selectedId": "a"}))


if __name__ == "__main__":
    unittest.main()
