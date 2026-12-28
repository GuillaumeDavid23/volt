#!/usr/bin/env python3
import tempfile
import unittest
from pathlib import Path

import validations as v


class ValidationsTest(unittest.TestCase):
    def test_every_proof_named_exists(self):
        found, errors = v.rules(v.RULES.read_text())
        self.assertGreater(len(found), 300)
        self.assertEqual([], errors + v.check(found, v.test_names()))

    def test_reading(self):
        found, errors = v.rules("# no\n1.1 1.2 | voiture | V1 | ATest, flow:b | why\n1.3 | automatique | | CTest\n")
        self.assertEqual([], errors)
        self.assertEqual(["1.1", "1.2", "1.3"], list(found))
        self.assertEqual(["ATest", "flow:b"], found["1.2"]["proofs"])

    def test_mistakes(self):
        _, errors = v.rules("1.1 | voiture | | A\n1.1 | automatique | | \n1.2 | peut-être | | A\n1.3 | automatique | T1 | A")
        self.assertEqual(5, len(errors), errors)

    def test_a_lost_proof_and_a_written_scenario_are_said(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / "tools/volt-e2e/scenarios").mkdir(parents=True)
            found, _ = v.rules("1.1 | automatique | | Gone\n1.2 | à écrire | | Here, scenario:night\n")
            self.assertEqual(["1.1: Gone does not exist"], v.check(found, {"Here"}, root))
            (root / "tools/volt-e2e/scenarios/night.sh").touch()
            self.assertEqual(2, len(v.check(found, {"Here"}, root)))


if __name__ == "__main__":
    unittest.main()
