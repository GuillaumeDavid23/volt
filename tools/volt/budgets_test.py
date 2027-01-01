import tempfile
import unittest
from pathlib import Path

import budgets


class BudgetsTest(unittest.TestCase):
    def test_only_what_crosses_its_ceiling_is_refused(self):
        with tempfile.TemporaryDirectory() as d:
            t = Path(d) / "timings.tsv"
            t.write_text("step\tseconds\tresult\ncold-start\t12.5\tpass\nrouting\t90\tpass\n", encoding="utf-8")
            found = budgets.measures(t)
            b = Path(d) / "bundle.json"
            b.write_text('{"size": 113139265}', encoding="utf-8")
            found.update(budgets.measures(b))
        self.assertEqual({"cold-start_s": 12.5, "routing_s": 90.0, "bundle_mb": 113.139265}, found)
        lines, over = budgets.compare(found, {"cold-start_s": 10, "bundle_mb": 125})
        self.assertEqual(["cold-start_s"], over)
        self.assertIn("| routing_s | 90.0 | none |", lines)


if __name__ == "__main__":
    unittest.main()
