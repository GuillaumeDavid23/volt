import tempfile
import unittest
from pathlib import Path

import test_report

XML = """<testsuite><testcase classname="a.b.C" name="ok" time="1.5"/>
<testcase classname="a.b.C" name="ko"><failure message="x"/></testcase>
<testcase classname="a.b.C" name="later"><skipped/></testcase></testsuite>"""


class TestReportTest(unittest.TestCase):
    def test_counts_and_refuses(self):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / "TEST-c.xml").write_text(XML, encoding="utf-8")
            r = test_report.read(Path(d))
            self.assertEqual((2, ["C.ko"], ["C.later"], 1.5), (r["ran"], r["failed"], r["skipped"], r["seconds"]))
            self.assertEqual(["s: 1 failed"], test_report.problems({"s": r}, {}))
            self.assertIn("C.later", test_report.table({"s": r}))

    def test_nothing_run_is_a_failure(self):
        with tempfile.TemporaryDirectory() as d:
            r = test_report.read(Path(d))
            self.assertEqual(["s: 0 tests ran, at least 1 expected"], test_report.problems({"s": r}, {}))
            self.assertEqual(1, len(test_report.problems({"s": {**r, "ran": 5}}, {"s": 10})))


if __name__ == "__main__":
    unittest.main()
