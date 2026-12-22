import csv
import pathlib
import tempfile
import unittest

import bench

COLUMNS = ["elapsed_s", "remaining_kwh", "level_pct", "meter_kwh", "new_route", "shown_pct", "fuel_l"]


def electric(group=0, **over):
    rows = [[0, 5.0, 60.0, 0.0, False, 49.0, None], [15, 4.5, 59.0, 0.5, True, 49.0, None],
            [30, 4.0, 58.0, 1.0, False, 49.0, None]]
    return {"group": group, "powertrain": "ELECTRIC", "soc_source": "MEASURED", "kwh_per_point": 0.46,
            "columns": COLUMNS, "rows": rows, **over}


def fuel(group=0, **over):
    return {"group": group, "powertrain": "DIESEL", "fuel_source": "MEASURED", "fuel_pred_l": 5.0,
            "fuel_used_l": 5.5, "distance_km": 90, "columns": [], "rows": [], **over}


class BenchTest(unittest.TestCase):
    def files(self, trips):
        with tempfile.TemporaryDirectory() as name:
            folder = pathlib.Path(name)
            known = bench.write(trips, folder)
            return known, {p.name: list(csv.reader(p.read_text().splitlines())) for p in folder.iterdir()}

    def test_battery_and_fuel_go_to_their_own_file(self):
        known, files = self.files([electric(), fuel(1), electric(2, **{
            k: v for k, v in fuel(powertrain="PLUG_IN_HYBRID").items() if k.startswith(("fuel", "dist", "power"))})])
        self.assertEqual({"0": ("ELECTRIC", 0), "1": ("DIESEL", 1), "2": ("PLUG_IN_HYBRID", 2)}, known)
        self.assertEqual(["15", "4.5", "59.0", "0.5", "1"], files["trip-0.csv"][2])
        self.assertEqual([["1", "1", "1", "90", "5.0", "5.5"], ["2", "2", "0", "90", "5.0", "5.5"]],
                         files["fuel.csv"][1:])
        self.assertEqual(["0", "2"], [row[0] for row in files["index.csv"][1:]])

    def test_estimated_missing_or_refuelled_trips_are_left_out(self):
        known, _ = self.files([
            electric(soc_source="ESTIMATED"), electric(kwh_per_point=None), electric(columns=COLUMNS[:3]),
            electric(powertrain=None), fuel(fuel_source="ESTIMATED"), fuel(refuelled=True), fuel(fuel_used_l=None),
            fuel(fuel_used_l=1.0), fuel(fuel_pred_l=None), fuel(distance_km=None)])
        self.assertEqual({}, known)

    def scores(self, cars, value=1.0):
        known = {str(i): ("ELECTRIC", car) for i, car in enumerate(cars)}
        lines = [{"trip": str(i), "reading": "fine", "initial": str(value), "detection": "0.7"}
                 for i in range(len(cars))]
        return lines, known

    def test_a_small_group_gives_no_figure(self):
        key = "ELECTRIC/fine/initial"
        self.assertIsNone(bench.summary(*self.scores([0, 1, 2, 2]), False)[key])
        self.assertIsNone(bench.summary(*self.scores([0, 1, 1, 1, 1]), False)[key])
        self.assertEqual({"trips": 5, "cars": 3, "median": 1.0},
                         bench.summary(*self.scores([0, 1, 2, 2, 2]), False)[key])
        self.assertIn("p90", bench.summary(*self.scores(list(range(20))), False)[key])

    def test_worse_looks_the_right_way(self):
        def at(figure, median):
            return {"ELECTRIC/fine/" + figure: {"median": median}}
        self.assertTrue(bench.worse(at("in_trip", 1.5), at("in_trip", 1.0)))
        self.assertFalse(bench.worse(at("in_trip", 1.0), at("in_trip", 1.5)))
        self.assertTrue(bench.worse(at("detection", 0.5), at("detection", 0.7)))
        self.assertFalse(bench.worse(at("detection", 0.7), at("detection", 0.5)))
        self.assertFalse(bench.worse({"ELECTRIC/fine/in_trip": None}, at("in_trip", 1.0)))


if __name__ == "__main__":
    unittest.main()
