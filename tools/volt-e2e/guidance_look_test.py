#!/usr/bin/env python3
import struct
import unittest

from guidance_look import missing

W, H = 108, 240
LAND, LINE, DOT = (238, 240, 238, 255), (23, 108, 198, 255), (40, 150, 240, 255)


def screen(*boxes):
    pixels = [LAND] * (W * H)
    for (x0, y0, x1, y1), color in boxes:
        for y in range(y0, y1):
            pixels[y * W + x0:y * W + x1] = [color] * (x1 - x0)
    return struct.pack("<IIII", W, H, 1, 0) + bytes(c for p in pixels for c in p)


ROUTE, ARROW = ((50, 60, 54, 150), LINE), ((97, 168, 101, 173), (84, 156, 238, 255))


class GuidanceLookTest(unittest.TestCase):
    def test_guidance_with_its_route(self):
        self.assertEqual([], missing(screen(ROUTE, ARROW)))

    def test_a_map_without_route_that_follows_nothing(self):
        # The dot of the position is blue too, but it is not a route.
        self.assertEqual(["the car is not followed", "the route is not drawn"], missing(screen(((72, 105, 76, 110), DOT))))

    def test_each_one_alone(self):
        self.assertEqual(["the car is not followed"], missing(screen(ROUTE)))
        self.assertEqual(["the route is not drawn"], missing(screen(ARROW)))


if __name__ == "__main__":
    unittest.main()
