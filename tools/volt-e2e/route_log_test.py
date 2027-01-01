#!/usr/bin/env python3
import unittest

from route_log import find

TAG = "I OMcore  : routing/async_router.cpp:"


def start(a, b):
    return TAG + f"370 CalculateRoute(): Calculating the route of direct length 42 m. checkpoints: Checkpoints(ms::LatLon({a}); ms::LatLon({b}); passed: 0) startDirection: x"


LENGTH = TAG + "1176 RedressRoute(): Route length: %s meters. ETA: %s seconds."
FOUND = TAG + "280 LogCode(): Route found, elapsed seconds: %s"
A, B, C = "49.8906, 2.308", "49.8697, 2.2588", "50.1028, 1.8246"


class RouteLogTest(unittest.TestCase):
    def find(self, *lines):
        return find(lines, "49.8906,2.3080", "49.8697,2.2588")

    def test_the_end_of_the_previous_route_is_not_this_one(self):
        late = [LENGTH % (4142, 388), FOUND % 9]
        self.assertIsNone(self.find(*late))
        self.assertEqual((3.4, 5611, 583), self.find(*late, start(A, B), LENGTH % (5611, 583), FOUND % 3.4))
        self.assertIsNone(self.find(start(A, C), LENGTH % (4142, 388), FOUND % 9))

    def test_the_first_length_counts_not_the_variants(self):
        self.assertEqual((3, 5611, 583), self.find(start(A, B), LENGTH % (5611, 583), LENGTH % (7000, 700), FOUND % 3))

    def test_cancelled_then_started_again(self):
        cancelled = TAG + "280 LogCode(): Route calculation cancelled, elapsed seconds: 1"
        self.assertIsNone(self.find(start(A, B), cancelled))
        self.assertEqual((2, 5, 6), self.find(start(A, B), cancelled, start(A, B), LENGTH % (5, 6), FOUND % 2))

    def test_failures_are_said(self):
        self.assertIn("not found", self.find(start(A, B), TAG + "280 LogCode(): Route not found"))
        self.assertEqual("a route without length", self.find(start(A, B), FOUND % 1))


if __name__ == "__main__":
    unittest.main()
