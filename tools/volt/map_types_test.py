#!/usr/bin/env python3
"""The maps on the phones name a type (road, charger, shop…) by its line in data/types.txt.

A line inserted, removed or moved makes every map already downloaded show and route something else. New types go at the
end. A line replaced by another type (a deprecated one) changes the maps on the phones too: check it with the maps of
the last release, then write the new SHA-256 here.
"""
import hashlib
import pathlib
import unittest

TYPES = pathlib.Path(__file__).resolve().parents[2] / "data/types.txt"
RELEASED_LINES = 1660
RELEASED_SHA256 = "9337799fdeaa4e2caa675c151e0847d130b0c91584299c424b5ae4a72696b81d"


class MapTypesTest(unittest.TestCase):
    def test_the_types_of_the_released_maps_keep_their_line(self):
        lines = TYPES.read_bytes().splitlines(keepends=True)
        self.assertGreaterEqual(len(lines), RELEASED_LINES)
        found = hashlib.sha256(b"".join(lines[:RELEASED_LINES])).hexdigest()
        self.assertEqual(RELEASED_SHA256, found, "the types of the maps on the phones changed place, see this file")


if __name__ == "__main__":
    unittest.main()
