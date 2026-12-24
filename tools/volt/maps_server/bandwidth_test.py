import unittest

import bandwidth


class BandwidthTest(unittest.TestCase):
    def test_sums_per_day_and_class_and_ignores_anything_else(self):
        lines = [
            "2026-12-22T18:00:01+00:00 206 524288 maps",
            "2026-12-22T18:00:02+00:00 206 524288 maps",
            "2026-12-22T18:00:03+00:00 429 0 maps",
            "2026-12-23T00:00:00+00:00 200 812000 packs",
            "1.2.3.4 - - something else",
        ]
        t = bandwidth.add({}, lines)
        self.assertEqual({"bytes": 1048576, "requests": 3}, t["2026-12-22"]["maps"])
        self.assertEqual(1, t["2026-12-22"]["429"])
        self.assertEqual(812000, t["2026-12-23"]["packs"]["bytes"])
        self.assertNotIn("1.2.3.4", repr(t))


if __name__ == "__main__":
    unittest.main()
