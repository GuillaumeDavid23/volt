#!/usr/bin/env python3
import io
import json
import unittest

import chargy_pack


def place(name, address, at, *devices):
    data = "".join('<Data name="chargingdevice"><value>%s</value></Data>' % json.dumps(
        {"name": cp, "connectors": [{"maxchspeed": kw, "description": "AVAILABLE"} for kw in powers]})
        for cp, powers in devices)
    return ("<Placemark><name>%s</name><address>%s</address><ExtendedData>%s</ExtendedData>"
            "<Point><coordinates>%s</coordinates></Point></Placemark>" % (name, address, data, at))


def read(*places):
    kml = '<kml xmlns="http://www.opengis.net/kml/2.2"><Document>%s</Document></kml>' % "".join(places)
    return chargy_pack.stations(io.BytesIO(kml.encode("utf-8")))


class ChargyPackTest(unittest.TestCase):
    def test_a_motorway_area_and_a_car_park(self):
        rows = read(
            place("SuperChargy - Aire", "Aire, L-8309 Capellen Luxembourg", "5.972754,49.634833",
                  ("CP2028", [350.0]), ("CP2023", [400.0, 400.0])),
            place("Brill - Place", "Rue, L-4276 Esch-sur-Alzette Luxembourg", "5.97622,49.492728,0",
                  ("CP0002", [22.08, 22.08])))
        self.assertEqual([
            ["LUCHARGYCP0002", "49.49273", "5.97622", "22.1", "T", "2", "Chargy", "Brill - Place", "", "",
             "Esch-sur-Alzette", "", "0"],
            ["LUCHARGYCP2023", "49.63483", "5.97275", "400", "C", "3", "Chargy", "SuperChargy - Aire", "", "",
             "Capellen", "", "3"],
        ], rows)

    def test_what_cannot_be_used_is_left_out(self):
        self.assertEqual([], read(place("No plug", "", "6.1,49.6"), place("Far away", "", "2.3,48.8", ("CP1", [22]))))

    def test_a_small_file_is_refused(self):
        self.assertLess(len(read(place("One", "", "6.1,49.6", ("CP1", [22])))), chargy_pack.MIN_STATIONS)


if __name__ == "__main__":
    unittest.main()
