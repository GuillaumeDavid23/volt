import unittest

from gap_log import verdict

ADDED = "12-29 15:00:10.000  1  2 I VoltStopAdder: Stop added while driving\n"
GAP = "12-29 15:00:{}.500  1  2 I VoltReplan: New route from 86.0 %: {}\n"


class GapLogTest(unittest.TestCase):
    def test_only_a_gap_told_soon_after_the_stop_passes(self):
        for log, start in ((ADDED + GAP.format(14, "Gap(next=true)"), "PASS gap: told 4.5 s"),
                           (ADDED + GAP.format(40, "Gap(next=true)"), "FAIL gap: told 30.5 s"),
                           (ADDED + GAP.format(14, "covered"), "FAIL gap: the new route is never"),
                           (GAP.format("04", "Gap(next=true)") + ADDED, "FAIL gap: the new route is never"),
                           ("", "FAIL gap: no stop")):
            self.assertTrue(verdict(log, 15).startswith(start), verdict(log, 15))


if __name__ == "__main__":
    unittest.main()
