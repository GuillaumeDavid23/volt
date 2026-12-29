import unittest

from route_race import verdict

ASKED = "I OMcore  : CalculateRoute(): Calculating the route of direct length 146652 m.\n"
CHANGED = "I VoltScenario: driver: car same, level 70\n"
BUILT = "I VoltTrip: route built (build #1)\n"


class RouteRaceTest(unittest.TestCase):
    def test_only_a_change_while_the_route_is_calculated_proves_something(self):
        for log, skip, start in ((ASKED + CHANGED + BUILT, 0, "PASS race: 1"),
                                 (ASKED + CHANGED + CHANGED + BUILT, 0, "PASS race: 2"),
                                 (ASKED + BUILT + CHANGED, 0, "FAIL"),
                                 (ASKED + CHANGED + BUILT + CHANGED, 0, "FAIL"),
                                 (ASKED + BUILT, 0, "FAIL"),
                                 (ASKED + BUILT + ASKED + CHANGED + BUILT, 2, "PASS race: 1")):
            self.assertTrue(verdict(log, skip).startswith(start), log)


if __name__ == "__main__":
    unittest.main()
