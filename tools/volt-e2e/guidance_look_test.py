#!/usr/bin/env python3
import struct
import unittest

from guidance_look import is_bare, is_blank, missing

W, H = 108, 240
LAND, LINE, DOT = (238, 240, 238, 255), (23, 108, 198, 255), (40, 150, 240, 255)


def screen(*boxes):
    pixels = [LAND] * (W * H)
    for (x0, y0, x1, y1), color in boxes:
        for y in range(y0, y1):
            pixels[y * W + x0:y * W + x1] = [color] * (x1 - x0)
    return struct.pack("<IIII", W, H, 1, 0) + bytes(c for p in pixels for c in p)


WHITE = (254, 254, 254, 255)
ROUTE = ((50, 60, 54, 150), LINE)


def controls(sheet, followed=True):
    """The zoom buttons, then « My position » just above the sheet, wherever its content puts it."""
    boxes = [((92, sheet - 45, 106, sheet - 18), WHITE), ((92, sheet - 14, 106, sheet - 2), WHITE), ((0, sheet, W, H), WHITE)]
    return boxes + [((97, sheet - 11, 101, sheet - 5), (84, 156, 238, 255))] * followed


class GuidanceLookTest(unittest.TestCase):
    def test_guidance_with_its_route(self):
        self.assertEqual([], missing(screen(ROUTE, *controls(180))))

    def test_a_shorter_sheet_moves_the_button(self):
        for sheet in (170, 200, 212):
            self.assertEqual([], missing(screen(ROUTE, *controls(sheet))))
            self.assertEqual(["the car is not followed"], missing(screen(ROUTE, *controls(sheet, followed=False))))

    def test_another_screen(self):
        self.assertIn("not the guidance", missing(screen())[0])

    def test_a_map_without_route_that_follows_nothing(self):
        # The dot of the position is blue too, but it is not a route.
        self.assertEqual(["the car is not followed", "the route is not drawn"], missing(screen(((72, 105, 76, 110), DOT), *controls(180, followed=False))))

    def test_each_one_alone(self):
        self.assertEqual(["the car is not followed"], missing(screen(ROUTE, *controls(180, followed=False))))
        self.assertEqual(["the route is not drawn"], missing(screen(*controls(180))))

    def test_a_blank_map(self):
        dark = ((0, 0, W, H), (12, 14, 18, 255))
        self.assertTrue(is_blank(screen(dark, *controls(180))))
        self.assertFalse(is_blank(screen(dark, ROUTE, *controls(180))))
        self.assertFalse(is_blank(screen(ROUTE, *controls(180))))

    def test_streets_only_far_away(self):
        far = [((x, 44, x + 3, 70), WHITE) for x in range(0, W, 9)]
        near = [((x, 76, x + 3, 113), WHITE) for x in range(0, W, 9)]
        self.assertTrue(is_bare(screen(*far, *controls(180))))
        self.assertFalse(is_blank(screen(*far, *controls(180))))
        self.assertFalse(is_bare(screen(*far, *near, *controls(180))))


if __name__ == "__main__":
    unittest.main()
