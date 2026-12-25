#!/usr/bin/env python3
"""Tests of modules.py: a change must light up the parts that use it, and no test may be forgotten."""

import unittest

import modules as m

EV = "android/libs/ev/src/main/java/fr/hexoria/volt/ev/"


class RealTree(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.modules = m.load()
        cls.used_by = m.users(cls.modules.files)

    def impact(self, *files):
        for f in files:
            self.assertIn(f, self.modules.files)
        return m.impact(self.modules, files, self.used_by)

    def test_the_file_is_up_to_date(self):
        self.assertEqual([], m.check(self.modules, self.used_by)[0])

    def test_the_most_precise_path_wins(self):
        self.assertEqual("charge", self.modules.of(EV + "EVRoutePlanner.kt"))
        self.assertEqual("common", self.modules.of(EV + "Geo.kt"))
        self.assertEqual("map", self.modules.of("libs/drape_frontend/route_renderer.cpp"))
        self.assertEqual("engine", self.modules.of("libs/base/assert.hpp"))
        self.assertIsNone(self.modules.of("docs/volt/README.md"))
        self.assertIsNone(self.modules.of("website/README.md"))

    def test_the_planner_reaches_the_trip_and_its_tests(self):
        r = self.impact(EV + "EVRoutePlanner.kt")
        self.assertEqual(["charge"], r["changed"])
        self.assertLessEqual({"trip", "energy"}, set(r["dependents"]))
        self.assertLessEqual({"PlannerTest", "RoyanScenarioTest", "PlanCheckTest"}, set(r["tests"]["jvm :libs:ev"]))
        self.assertNotIn("c++", r["tests"])

    def test_native_routing_reaches_the_screens_that_use_it(self):
        r = self.impact("libs/routing/volt_avoid.cpp")
        self.assertLessEqual({"trip", "navigation", "auto"}, set(r["dependents"]))
        self.assertIn("routing_tests", r["tests"]["c++"])
        self.assertIn("map_tests", r["tests"]["c++"])
        self.assertNotIn("coding_tests", r["tests"]["c++"])

    def test_a_low_library_runs_every_program_above_it(self):
        self.assertEqual(m.cpp_suites(self.modules.files, self.used_by, None),
                         m.cpp_suites(self.modules.files, self.used_by, ["CMakeLists.txt"]))
        above = m.cpp_suites(self.modules.files, self.used_by, ["libs/indexer/feature.cpp"])
        self.assertLessEqual({"indexer_tests", "search_tests", "routing_tests", "map_tests"}, set(above))
        self.assertNotIn("base_tests", above)

    def test_the_server_reaches_its_client(self):
        r = self.impact("tools/volt/testers/server.py")
        self.assertIn("TesterServerTest", r["tests"]["jvm :libs:ev"])
        self.assertIn("tools/volt/testers/test_testers.py", r["tests"]["python"])

    def test_documents_ask_for_nothing(self):
        r = m.impact(self.modules, ["docs/volt/CI.md", "README.md"], self.used_by)
        self.assertEqual(([], [], {}), (r["changed"], r["dependents"], r["tests"]))

    def test_every_python_test_is_run(self):
        found = m.python_tests(self.modules.files)
        self.assertIn("tools/volt/telemetry/test_corpus.py", found)
        self.assertNotIn("tools/volt/voice/blind_test.py", found)


if __name__ == "__main__":
    unittest.main()
