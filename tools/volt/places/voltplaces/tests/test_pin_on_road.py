import math
import os
import tempfile
import unittest

from voltplaces import access, build

LAT, LON = 50.1, 1.83
M_LAT = 1 / 111_320
M_LON = 1 / (111_320 * math.cos(math.radians(LAT)))


def _ring(r_m, n=16):
    pts = [(LAT + r_m * M_LAT * math.sin(2 * math.pi * i / n), LON + r_m * M_LON * math.cos(2 * math.pi * i / n))
           for i in range(n)]
    return pts + [pts[0]]


OSM = {"roads": [
    {"id": 1, "hw": "primary", "junction": "roundabout", "pts": _ring(20)},
    {"id": 2, "hw": "residential", "pts": [(LAT + 200 * M_LAT, LON - 100 * M_LON), (LAT + 200 * M_LAT, LON + 100 * M_LON)]},
]}


class PinOnRoadTest(unittest.TestCase):
    def test_generic_rules(self):
        places = [
            {"vid": "centre", "lat": LAT, "lon": LON},  # inside the roundabout island
            {"vid": "ring", "lat": LAT + 20 * M_LAT, "lon": LON},  # on the ring itself
            {"vid": "road", "lat": LAT + 201 * M_LAT, "lon": LON},  # 1 m from a residential centreline
            {"vid": "shop", "lat": LAT + 215 * M_LAT, "lon": LON},  # 15 m off the road: a normal pin
            {"vid": "far", "lat": LAT + 60 * M_LAT, "lon": LON},  # 40 m outside the roundabout
        ]
        got = access.pins_on_road(places, OSM)
        self.assertEqual(got, {"centre": "roundabout", "ring": "roundabout", "road": "carriageway"})


class ParkingGatesTest(unittest.TestCase):
    def test_only_gates_outside_the_pin_road(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "g.tsv")
            with open(p, "w") as f:
                f.write("id\tlat\tlon\tgate_to_pin_m\troad_between\tpin_road_in_parking\tparking_osm_id\n")
                f.write("vn:FR-80:1\t50.1\t1.8\t30\t1\t0\tw1\n")
                f.write("vn:FR-80:2\t50.2\t1.9\t20\t0\t1\tw2\n")
            g = build.load_parking_gates(p)
        self.assertEqual(list(g), ["vn:FR-80:1"])
        self.assertEqual(g["vn:FR-80:1"]["kind"], "parking_gate")
        self.assertEqual(g["vn:FR-80:1"]["note"], "road_between")
        self.assertLessEqual(g["vn:FR-80:1"]["conf"], 0.6)


if __name__ == "__main__":
    unittest.main()


class PinIncoherentTest(unittest.TestCase):
    def test_field_and_no_building(self):
        from array import array
        b = (array("f", [LAT]), array("f", [LON]), array("f", [10 * M_LAT]))  # one building at the origin
        field = [(LAT + 500 * M_LAT + dy * M_LAT, LON + dx * M_LON) for dy, dx in
                 ((0, 0), (0, 200), (200, 200), (200, 0), (0, 0))]
        osm = {"buildings": b, "land": [("farmland", field)]}
        places = [
            {"vid": "shop", "cat": "food.bakery", "lat": LAT + 30 * M_LAT, "lon": LON},  # next to the building
            {"vid": "field", "cat": "mobility.fuel", "lat": LAT + 600 * M_LAT, "lon": LON + 100 * M_LON},
            {"vid": "lonely", "cat": "shop.furniture", "lat": LAT - 300 * M_LAT, "lon": LON},
            {"vid": "charger", "cat": "mobility.ev_charging", "lat": LAT - 300 * M_LAT, "lon": LON},  # no building needed
        ]
        self.assertEqual(access.pins_incoherent(places, osm), {"field": "open_land", "lonely": "no_building"})
        self.assertEqual(access.pins_incoherent(places, {"roads": []}), {})
