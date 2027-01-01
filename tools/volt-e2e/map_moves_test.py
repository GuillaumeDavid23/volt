#!/usr/bin/env python3
"""python3 tools/volt-e2e/map_moves_test.py"""

import struct
import unittest

import map_moves


def screen(shift=0, sheet=0, width=360, height=800):
    """Grey with a road across, [shift] pixels lower; the sheet of the bottom has its own colour."""
    rows = bytearray()
    for y in range(height):
        colour = (sheet, 0, 0, 255) if y > 0.7 * height else (250,) * 4 if (y - shift) % 120 < 24 else (120, 120, 120, 255)
        rows += bytes(colour) * width
    return struct.pack("<IIII", width, height, 1, 1) + bytes(rows)


class MapMovesTest(unittest.TestCase):
    def test_the_map_moves_the_figures_of_the_sheet_do_not_count(self):
        look = map_moves.look
        self.assertTrue(map_moves.moved(look(screen()), look(screen(shift=40))))
        self.assertFalse(map_moves.moved(look(screen()), look(screen(sheet=200))))

    def test_a_map_that_keeps_up(self):
        looks = [(i * 2, i > 0) for i in range(20)] + [(40 + i * 2, i < 2) for i in range(6)]
        right, text = map_moves.verdict(looks, 38, 30, 30)
        self.assertTrue(right, text)
        self.assertIn("stopped 4 s after the car", text)

    def test_a_map_that_stands_still_then_leaps(self):
        looks = [(i * 2, i in (1, 19)) for i in range(20)] + [(40 + i, False) for i in range(5)]
        self.assertFalse(map_moves.verdict(looks, 38, 30, 30)[0])
        # To the end of the way: the time still counts although nothing moved again.
        looks = [(i * 2, i == 1) for i in range(20)] + [(40 + i, False) for i in range(5)]
        self.assertFalse(map_moves.verdict(looks, 38, 30, 30)[0])

    def test_a_map_that_goes_on_long_after_the_car(self):
        looks = [(i * 2, i > 0) for i in range(80)]
        self.assertFalse(map_moves.verdict(looks, 40, 30, 30)[0])

    def test_a_map_never_seen_moving_proves_nothing(self):
        self.assertFalse(map_moves.verdict([(0, False), (5, False), (9, False)], 9, 30, 30)[0])


if __name__ == "__main__":
    unittest.main()
