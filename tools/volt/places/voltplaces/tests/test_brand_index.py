import unittest

from voltplaces.brand_index import _landmark_ok, _merge


class BrandIndexTest(unittest.TestCase):
    def test_chain_pins_merge_but_drive_stays_apart(self):
        plain = lambda n: n == "Lidl"  # noqa: E731
        items = [("overture", "Lidl", 50.3651, 2.0359, None), ("sirene", "Lidl", 50.36716, 2.02986, "62549"),
                 ("overture", "Lidl Drive", 50.3652, 2.0360, None)]
        kept = _merge(items, plain)
        self.assertEqual(len(kept), 2)
        self.assertEqual(kept[0][4], "62549")  # SIRENE first: it carries the commune code

    def test_far_plain_records_stay_apart(self):
        items = [("sirene", "Lidl", 50.0, 2.0, "1"), ("sirene", "Lidl", 50.01, 2.0, "2")]  # 1.1 km
        self.assertEqual(len(_merge(items, lambda n: True)), 2)

    def test_hospital_filter(self):
        self.assertTrue(_landmark_ok("services.hospital", "Centre Hospitalier d'Abbeville"))
        self.assertTrue(_landmark_ok("services.hospital", "Polyclinique de Picardie"))
        self.assertFalse(_landmark_ok("services.hospital", "Hopital de Jour Psychiatrie"))
        self.assertFalse(_landmark_ok("services.hospital", "Centre Medico Psych 78-G-04"))
        self.assertTrue(_landmark_ok("mobility.train_station", "Gare d'Angers-Saint-Laud"))


if __name__ == "__main__":
    unittest.main()
