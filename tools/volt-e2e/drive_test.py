#!/usr/bin/env python3
"""python3 tools/volt-e2e/drive_test.py"""

import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import mock

import drive

# 10 km to the east along a parallel, then 5 km to the north.
EAST = [(49.0, 2.0 + i * 0.0137) for i in range(11)]
POINTS = EAST + [(49.0 + i * 0.009, EAST[-1][1]) for i in range(1, 6)]


class Phone:
    """An app that follows, turns once, and finds a new route from the car after ten fixes away from its route."""

    def __init__(self, folder, reroutes=True, arrives=True):
        self.route, self.gps, self.away = drive.Route(POINTS), folder, 0
        self.reroutes, self.arrives, self.arrived = reroutes, arrives, False

    def ask(self, what):
        lat, lon = map(float, (self.gps / "pos").read_text().split()[:2])
        if what == "route":
            return "2"
        m, off = self.route.nearest((lat, lon))
        self.away = self.away + 1 if off > 50 else 0
        if self.away > 10 and self.reroutes:
            self.route = drive.Route([(lat, lon), POINTS[-1]])
            m = 0
        left = self.route.length - m
        self.arrived = self.arrived or (left < 15 and self.arrives)
        if self.arrived:
            return '{"state":"none"}'
        turn = drive.Route(EAST).length - m
        name = "ExitHighwayToRight" if turn > 0 else "ReachedYourDestination"
        return (f'{{"state":"navigating","left_m":{left},"left_s":60,"turn":"{name}",'
                f'"turn_m":{turn if turn > 0 else left},"junction":true,"lanes":3}}')


class DriveTest(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.out = Path(folder.name)
        (self.out / "pos").write_text("49.0 2.0\n")

    def drive(self, phone, *orders):
        with mock.patch.multiple(drive, OUT=self.out, GPS=self.out, ask=phone.ask, app_route=lambda: phone.route,
                                 shot=lambda name: None, say=self.say), mock.patch("time.sleep"):
            return [drive.main(o.split()) for o in orders]

    def say(self, result, text):
        with open(self.out / "said", "a", encoding="utf-8") as f:
            f.write(f"{result} {text}\n")
        return result != "FAIL"

    def said(self):
        return (self.out / "said").read_text(encoding="utf-8")

    def test_the_whole_trip(self):
        self.assertEqual([True] * 3, self.drive(Phone(self.out), "go 3", "exit", "arrive"))
        self.assertIn("3D view prepared, 3 lanes", self.said())

    def test_a_missed_exit_then_the_new_route_to_the_end(self):
        self.assertEqual([True, True], self.drive(Phone(self.out), "miss", "arrive"))
        self.assertIn("missed exit: new route", self.said())

    def test_no_new_route_is_a_failure(self):
        self.assertEqual([False], self.drive(Phone(self.out, reroutes=False), "miss"))

    def test_an_arrival_never_said_is_a_failure(self):
        self.assertEqual([False], self.drive(Phone(self.out, arrives=False), "arrive"))

    def test_wrong_guidance_is_a_failure(self):
        self.assertIsNone(drive.problem({"state": "navigating", "left_m": 100_000.0}, 101_000))
        self.assertIn("km left said", drive.problem({"state": "navigating", "left_m": 100_000.0}, 60_000))
        self.assertIn("stopped", drive.problem({"state": "planning"}, 60_000))
        self.assertIn("nothing", drive.problem({"state": "navigating"}, 60_000))

    def test_places_along_the_route(self):
        route = drive.Route(POINTS)
        self.assertAlmostEqual(15_000, route.length, delta=60)
        self.assertEqual(POINTS[0], route.place(-5))
        self.assertEqual(POINTS[-1], route.place(1e9))
        m, off = route.nearest(route.place(12_345))
        self.assertAlmostEqual(12_345, m, delta=2)
        self.assertLess(off, 1)
        # Straight on at the turn: the car leaves the route to the east.
        self.assertAlmostEqual(800, route.nearest(route.straight_on(drive.Route(EAST).length, 800))[1], delta=5)


if __name__ == "__main__":
    unittest.main()
