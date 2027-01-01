#!/usr/bin/env python3
"""python3 tools/volt-e2e/drive_test.py"""

import json
import math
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

    def __init__(self, folder, reroutes=True, arrives=True, late=0, whole_route_left=False):
        self.late, self.whole_route_left, self.places = late, whole_route_left, []
        self.route, self.gps, self.away = drive.Route(POINTS), folder, 0
        self.reroutes, self.arrives, self.arrived = reroutes, arrives, False

    def ask(self, what):
        lat, lon = map(float, (self.gps / "pos").read_text().split()[:2])
        if what == "route":
            return "2"
        self.places.append((lat, lon))
        lat, lon = self.places[max(0, len(self.places) - 1 - self.late)]
        m, off = self.route.nearest((lat, lon))
        self.away = self.away + 1 if off > 50 else 0
        if self.away > 10 and self.reroutes:
            self.route = drive.Route([(lat, lon), POINTS[-1]])
            m = 0
        left = self.route.length - m
        self.arrived = self.arrived or (left < 15 and self.arrives)
        if self.arrived:
            return '{"state":"none"}'
        if off > 50 and self.whole_route_left:
            return f'{{"state":"navigating","left_m":{self.route.length + 100_000},"turn":"NoTurn","turn_m":-1}}'
        if off > 50:
            return f'{{"state":"navigating","left_m":{left},"turn":"NoTurn","turn_m":-1}}'
        turn = drive.Route(EAST).length - m
        name = "ExitHighwayToRight" if turn > 0 else "ReachedYourDestination"
        return (f'{{"state":"navigating","left_m":{left},"left_s":60,"turn":"{name}",'
                f'"turn_m":{turn if turn > 0 else left},"junction":true,"lanes":3}}')


class ElectricPhone(Phone):
    """The same app with a charge planned at 4 km: its level falls by 1 % per 500 m, the stop is reached within 30 m."""

    def __init__(self, folder, frozen=False, closes_at=math.inf, ahead_falls=1):
        super().__init__(folder, reroutes=False)
        self.ahead_falls = ahead_falls
        self.frozen, self.closes_at, self.passed, self.charging = frozen, closes_at, False, None
        self.stop = self.route.place(4000)

    def ask(self, what):
        said = json.loads(super().ask(what))
        if what == "route" or said["state"] != "navigating":
            return json.dumps(said)
        off = drive.metres(self.places[-1], self.stop)
        self.passed = self.passed or off < 30
        if off > self.closes_at:
            self.charging = None
        level = 50 if self.frozen else 50 - int(self.route.nearest(self.places[-1])[0] / 500)
        there = 45 - self.ahead_falls * (50 - level)
        said |= {"now": f"≈ {level}\u00a0%", "next": f"≈ {there}\u00a0%", "dest": "≈ 20\u00a0%",
                 "stops": [{"lat": self.stop[0], "lon": self.stop[1], "passed": self.passed}]}
        return json.dumps(said | ({"charging": self.charging} if self.charging else {}))


class DriveTest(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.out = Path(folder.name)
        (self.out / "pos").write_text("49.0 2.0\n")

    def drive(self, phone, *orders, shot=lambda name: None):
        with mock.patch.multiple(drive, OUT=self.out, GPS=self.out, ask=phone.ask, app_route=lambda: phone.route,
                                 shot=shot, say=self.say), mock.patch("time.sleep"):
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

    def test_a_charging_stop_ahead_is_never_jumped_over(self):
        start = (self.out / "pos").read_text()
        for way in ("go 4.3", "arrive"):
            (self.out / "pos").write_text(start)
            phone = ElectricPhone(self.out)
            self.drive(phone, way)
            self.assertTrue(phone.passed, way)

    def test_the_pace_is_the_one_of_the_route(self):
        with mock.patch.multiple(drive, GPS=self.out, app_route=lambda: Phone(self.out).route):
            car = drive.Drive()
        car.said = {"left_s": 1000, "limit_mps": 22}
        self.assertEqual(22, car.pace())
        car.m, car.said = 1500, {"left_s": 950, "limit_mps": 36}
        self.assertEqual(30, car.pace())
        car.said = {"left_s": 1900, "limit_mps": -1}
        self.assertEqual(drive.ROAD_MPS, car.pace())

    def test_a_missed_exit_then_the_new_route_to_the_end(self):
        self.assertEqual([True, True], self.drive(Phone(self.out), "miss", "arrive"))
        self.assertIn("missed exit: new route", self.said())
        self.assertRegex(self.said(), r"seen after \d+ s and \d+ m at 12 m/s, (5\d|6\d) m beside the old route")

    def test_a_resumed_trip_says_the_way_left_before(self):
        self.assertEqual([True] * 3, self.drive(Phone(self.out), "go 3", "leave", "resumed"))
        (self.out / drive.LEFT_FILE).write_text("60000")
        self.assertEqual([False], self.drive(Phone(self.out), "resumed"))

    def test_the_exit_is_seen_from_where_it_is_said_with_late_answers(self):
        phone, seen = Phone(self.out, late=2), {}

        def shot(name):
            place = tuple(map(float, (self.out / "pos").read_text().split()[:2]))
            seen[name] = drive.Route(EAST).length - phone.route.nearest(place)[0]

        self.assertEqual([True], self.drive(phone, "exit", shot=shot))
        for m in drive.SHOTS_M:
            self.assertAlmostEqual(m, seen[f"exit-{m}m"], delta=2 * drive.ROAD_MPS)

    def test_the_whole_route_said_as_left_after_a_missed_exit_is_a_failure(self):
        self.assertEqual([False], self.drive(Phone(self.out, whole_route_left=True), "miss"))
        self.assertIn("km left said", self.said())

    def test_a_charge_reached_then_a_walk_around(self):
        phone = ElectricPhone(self.out)
        self.assertEqual([True] * 5, self.drive(phone, "plan", "levels", "go 1", "levels lower", "charge 0"))
        phone.charging = 1
        self.assertEqual([True, True], self.drive(phone, "walk 150", "charging"))
        self.assertEqual([False], self.drive(phone, "plan"))

    def test_without_a_stop_left_only_the_level_now_must_fall(self):
        phone = ElectricPhone(self.out)
        with mock.patch.object(drive, "OUT", self.out):
            before = {"now": "60%", "next": "Hesdin", "dest": "48%"}
            for level, result in (("56%", True), ("60%", False)):
                (self.out / drive.LEVELS_FILE).write_text(json.dumps(before))
                trip = mock.Mock(said=before | {"now": level})
                with mock.patch.object(drive, "say", self.say):
                    self.assertEqual(result, drive.Drive.levels(trip, "lower"))

    def test_a_charge_closed_by_a_walk_is_a_failure(self):
        phone = ElectricPhone(self.out, closes_at=100)
        self.drive(phone, "charge 0")
        phone.charging = 1
        self.assertEqual([False, False], self.drive(phone, "walk 150", "charging"))

    def test_a_car_parked_away_must_pass_its_stop_once_the_charge_is_started(self):
        phone = ElectricPhone(self.out)
        self.assertEqual([True], self.drive(phone, "charge 60"))
        phone.charging = 1
        self.assertEqual([False], self.drive(phone, "charging"))
        phone.passed = True
        self.assertEqual([True], self.drive(phone, "charging"))

    def test_levels_ahead_follow_a_car_at_its_real_speed(self):
        clock = [0.0]

        def sleep(seconds):
            clock[0] += seconds

        for frozen, falls, result in ((False, 0, True), (True, 0, False), (False, 2, False)):
            phone = ElectricPhone(self.out, frozen=frozen, ahead_falls=falls)
            (self.out / "pos").write_text("49.0 2.0\n")
            with mock.patch.multiple(drive, OUT=self.out, GPS=self.out, ask=phone.ask, app_route=lambda p=phone: p.route,
                                     received_speed=lambda: 36.0, say=self.say), \
                    mock.patch("time.sleep", sleep), mock.patch("time.time", lambda: clock[0]):
                self.assertEqual(result, drive.main(["cruise", "1"]), self.said())

    def test_a_battery_too_low_must_be_told(self):
        for told, result in (("La batterie risque de ne pas suffire jusqu’à l’arrivée", True), ("Arrêt repas ?", False)):
            clock, phone = [0.0], ElectricPhone(self.out)
            real = phone.ask
            phone.ask = lambda what, r=real, t=told: r(what) if what == "route" else json.dumps(
                json.loads(r(what)) | {"question": t})
            (self.out / "pos").write_text("49.0 2.0\n")
            with mock.patch.multiple(drive, OUT=self.out, GPS=self.out, ask=phone.ask, app_route=lambda p=phone: p.route,
                                     received_speed=lambda: 36.0, say=self.say, shot=lambda name: None), \
                    mock.patch("time.sleep", lambda s, c=clock: c.__setitem__(0, c[0] + s)), \
                    mock.patch("time.time", lambda c=clock: c[0]):
                self.assertEqual(result, drive.main(["alert", "1"]), self.said())

    def test_a_battery_followed_down_to_the_end(self):
        levels = [f"{p} %" for p in range(50, 0, -2)]
        plan = [{"now": now, "next": "3 %", "dest": "2 %"} for now in levels]
        lost = plan[:20] + [{"next": "17 %", "dest": "15 %"}] * 30
        for said, result in ((plan, True), (lost, False)):
            phone, turn = ElectricPhone(self.out), iter(said)
            real = phone.ask
            phone.ask = lambda what, r=real, t=turn, last=said[-1]: r(what) if what == "route" else json.dumps(
                {"state": "navigating", "left_m": 9000} | next(t, last))
            (self.out / "pos").write_text("49.0 2.0\n")
            self.assertEqual([result], self.drive(phone, "drain 8"), self.said())
        self.assertIn("lost; next climbs back; dest climbs back", self.said())

    def timed(self, phone, order, change):
        """The order with a clock that sleeps move, on what the phone says once changed."""
        clock, real = [0.0], phone.ask
        ask = lambda what: real(what) if what == "route" else json.dumps(change(json.loads(real(what))))
        with mock.patch.multiple(drive, OUT=self.out, GPS=self.out, ask=ask, app_route=lambda: phone.route,
                                 say=self.say, shot=lambda name: None), \
                mock.patch("time.sleep", lambda s: clock.__setitem__(0, clock[0] + s)), \
                mock.patch("time.time", lambda: clock[0]):
            return drive.main(order.split())

    def test_no_level_ahead_is_told_at_a_charger_without_a_charge(self):
        for there, result in (("Niveau inconnu", True), ("13 %", False)):
            phone, still = ElectricPhone(self.out), {}

            def change(said, there=there, still=still):
                parked = still.get("left") == said["left_m"]
                still["left"] = said["left_m"]
                return said | ({"next": there, "dest": None} if parked else {"next": "0 %", "dest": None})

            (self.out / "pos").write_text("49.0 2.0\n")
            self.assertEqual(result, self.timed(phone, "drain 40 36 30", change), self.said())
        self.assertIn("PASS parked 30 s at the charger, no charge", self.said())
        self.assertIn("a level told at the charger", self.said())

    def test_levels_that_climb_while_standing_still_are_a_failure(self):
        for there, result in (("17 %", True), ("22 %", False), ("D 927", False)):
            self.timed(ElectricPhone(self.out), "levels", lambda said: said | {"next": "16 %"})
            change = lambda said, there=there: said | {"next": there}
            self.assertEqual(result, self.timed(ElectricPhone(self.out), "levels same", change), self.said())
        self.assertIn("moved: next", self.said())
        self.timed(ElectricPhone(self.out), "levels", lambda said: said | {"next": "D 675"})
        self.assertTrue(self.timed(ElectricPhone(self.out), "levels same", lambda said: said | {"next": "D 927"}))
        self.assertFalse(self.timed(ElectricPhone(self.out), "levels same", lambda said: said | {"dest": None}))

    def test_a_stop_added_on_the_way_is_placed_and_its_levels_told(self):
        self.assertTrue(self.timed(ElectricPhone(self.out), "axis", lambda said: said))
        self.assertTrue(self.timed(ElectricPhone(self.out), "added", lambda said: said))
        self.assertIn("PASS added: 1 charging stop(s), the first 0 m off the route before, 45 % there", self.said())
        self.assertFalse(self.timed(ElectricPhone(self.out), "added", lambda said: said | {"next": "D 1314"}))
        self.assertFalse(self.timed(ElectricPhone(self.out), "added", lambda said: said | {"stops": []}))

    def test_the_route_chosen_is_kept_but_around_the_charge(self):
        phone = ElectricPhone(self.out)
        self.assertTrue(self.timed(phone, "axis", lambda said: said))
        self.assertTrue(self.timed(phone, "kept 1", lambda said: said), self.said())
        self.assertFalse(self.timed(phone, "kept 0", lambda said: said))
        self.assertTrue(self.timed(phone, "kept 0", lambda said: said | {"stops": []}))
        # Another way to the same place.
        phone.route = drive.Route([POINTS[0], (49.03, 2.06), POINTS[-1]])
        self.assertFalse(self.timed(phone, "kept 0", lambda said: said | {"stops": []}))
        self.assertRegex(self.said(), r"FAIL route kept: \d+% of the way")

    def test_a_charger_replaced_is_another_one_on_the_way(self):
        phone = ElectricPhone(self.out)
        self.assertTrue(self.timed(phone, "plan", lambda said: said))
        lat, lon = phone.route.place(6000)
        other = {"lat": lat, "lon": lon, "passed": False}
        for stops, result, why in (([other], True, "another charger"), ([], False, "0 charge.s. for 1"),
                                   (None, False, "still there"), ([other | {"lat": lat + 0.01}], False, "misses it")):
            change = lambda said, stops=stops: said | ({} if stops is None else {"stops": stops})
            self.assertEqual(result, self.timed(phone, "replaced", change), self.said())
            self.assertRegex(self.said(), why)

    def test_the_way_driven_with_the_app_closed_is_counted(self):
        for km, now, result in ((5, "88 %", True), (5, "90 %", False), (5, None, False), (15, "84 %", True),
                                (15, "88 %", False), (15, "70 %", False)):
            phone, asked = ElectricPhone(self.out), []
            change = lambda said, now=now, asked=asked: (asked.append(1), said | {"now": now if len(asked) > drive.SAVED_S else "90 %"})[1]
            with mock.patch.object(drive, "adb", return_value=b"") as adb:
                self.assertTrue(self.timed(phone, f"carried {km}", change))
                self.assertIn("force-stop", adb.call_args_list[0].args)
            self.assertEqual(drive.SAVED_S, len(asked))  # asking would start the app
            self.assertEqual(result, self.timed(phone, "fallen", change), self.said())

    def test_a_slow_start_must_not_give_the_arrival_back(self):
        for by, result in ((0.0, True), (0.05, True), (0.2, False)):
            phone, asked = ElectricPhone(self.out), []
            change = lambda said, by=by, asked=asked: (asked.append(1), said | {"dest": f"{11 + int(by * len(asked))} %"})[1]
            self.assertEqual(result, self.timed(phone, "steady 1", change), self.said())

    def test_a_charge_nobody_confirms_keeps_its_level(self):
        for now, left_s, result in (("12 %", 700, True), (None, 700, False), ("12 %", 100, False)):
            phone = ElectricPhone(self.out)

            def drained(car, *_, left_s=left_s):
                car.left = drive.time.time() - left_s
                return True

            with mock.patch.object(drive.Drive, "drain", drained):
                self.assertEqual(result, self.timed(phone, "unanswered 3 330", lambda said, now=now: said | {"now": now}),
                                 self.said())

    def test_a_stop_gone_by_unseen_is_behind(self):
        for forgets, result in ((True, True), (False, False)):
            phone = ElectricPhone(self.out)
            (self.out / "pos").write_text("49.0 2.0\n")
            change = lambda said: said | {"stops": [s | {"passed": forgets and phone.route.nearest(phone.places[-1])[0] > 4000}
                                                    for s in said["stops"]]}
            with mock.patch.object(drive, "gps"), mock.patch.object(drive, "adb", return_value=b"Location[gps vel=28.0 bear=90.0]"):
                self.assertEqual(result, self.timed(phone, "beyond", change), self.said())
            self.assertIn("90 degrees from the north, the phone received ['Location[gps vel=28.0 bear=90.0]']", self.said())
            self.assertRegex((self.out / "pos").read_text(), r" 54 90$")

    def test_vague_positions_followed_are_a_failure(self):
        for leap, result in ((0, True), (9000, False)):
            asked = iter(range(10_000))
            change = lambda said: said | {"left_m": 15_000 - (leap if next(asked) else 0)}
            with mock.patch.object(drive, "adb"):
                self.assertEqual(result, self.timed(ElectricPhone(self.out), "vague 5", change), self.said())

    def test_a_level_corrected_upwards_is_told_higher(self):
        for there, result in (("30 %", True), ("16 %", False)):
            self.timed(ElectricPhone(self.out), "levels", lambda said: said | {"now": "20 %", "next": "16 %"})
            change = lambda said, there=there: said | {"now": "28 %", "next": there}
            self.assertEqual(result, self.timed(ElectricPhone(self.out), "levels higher", change), self.said())

    def test_a_level_lost_before_the_charger_is_told(self):
        phone = ElectricPhone(self.out)
        real = phone.ask

        def ask(what):
            said = json.loads(real(what))
            if what != "route" and said.get("now", "") < "≈ 45":
                said.pop("now", None)
            return json.dumps(said)

        phone.ask = ask
        self.drive(phone, "charge 0")
        self.assertIn("FAIL charge: the level now was lost", self.said())

    def test_the_speed_the_phone_received(self):
        said = b"  last location=Location[gps 49.8,2.2 hAcc=5.0 et=+1m2s alt=0.0 vel=36.01 bear=9.0 {Bundle[x]}]\n"
        with mock.patch.object(drive, "adb", lambda *args: said):
            self.assertEqual(36.01, drive.received_speed())

    def test_levels_that_never_move_are_a_failure(self):
        phone = ElectricPhone(self.out, frozen=True)
        self.assertEqual([True, True, False, False], self.drive(phone, "levels", "go 1", "levels lower", "charge 0"))
        self.assertIn("stuck: now, next", self.said())

    def test_a_charge_lost_after_the_app_was_killed_is_a_failure(self):
        phone = ElectricPhone(self.out)
        self.assertEqual([True, True], self.drive(phone, "plan", "plan kept"))
        phone.passed = True
        self.assertEqual([False], self.drive(phone, "plan kept"))

    def test_no_new_route_is_a_failure(self):
        self.assertEqual([False], self.drive(Phone(self.out, reroutes=False), "miss"))

    def test_a_missed_exit_along_the_real_motorway(self):
        # Two motorway pieces going on to the east where the route turns north, the other carriageway and the exit.
        east = [{"type": "node", "id": i, "lat": 49.0, "lon": 2.13 + i * 0.01} for i in range(6)]
        back = [{"type": "node", "id": 10 + i, "lat": 49.0001, "lon": 2.18 - i * 0.01} for i in range(6)]
        ways = [([0, 1, 2], "motorway"), ([2, 3, 4, 5], "motorway"), (list(range(10, 16)), "motorway"),
                ([1, 12], "motorway_link")]
        osm = east + back + [{"type": "way", "id": 90 + i, "nodes": n, "tags": {"highway": h}}
                             for i, (n, h) in enumerate(ways)]
        with mock.patch.object(drive, "osm_around", lambda place: []):
            self.assertEqual([False], self.drive(Phone(self.out), "miss road"))
        self.assertIn("nothing is proven", self.said())
        with mock.patch.object(drive, "osm_around", lambda place: osm):
            self.assertEqual([True], self.drive(Phone(self.out), "miss road"))
        self.assertRegex(self.said(), r"seen after \d+ s and \d+ m at 30 m/s")

    def test_the_level_reached_is_the_one_told(self):
        phone = ElectricPhone(self.out)
        self.assertEqual([True, True, False], self.drive(phone, "go 9", "reached 34 3", "reached 60 3"))
        self.assertEqual([False], self.drive(phone, "reached nan 3"))

    def test_a_car_park_close_to_the_destination(self):
        class Parked(Phone):
            def ask(self, what):
                still = self.places[-20:]
                if what != "route" and len(still) == 20 and len(set(still)) == 1:
                    return '{"state":"none"}'
                return super().ask(what)

        self.assertEqual([True], self.drive(Parked(self.out, reroutes=False), "near"))
        self.assertRegex(self.said(), r"parked 1\d\d m from the destination, 45 m aside: the guidance ended")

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
