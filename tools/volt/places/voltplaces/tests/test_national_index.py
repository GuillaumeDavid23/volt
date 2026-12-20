import unittest

from voltplaces.national_index import name_variants


class NameVariantsTest(unittest.TestCase):
    def test_saint_both_ways_and_article(self):
        v = name_variants("Saint-Omer")
        self.assertIn("saint omer", v)
        self.assertIn("st omer", v)
        self.assertIn("touquet paris plage", name_variants("Le Touquet-Paris-Plage"))
        self.assertIn("sainte marie", name_variants("STE MARIE"))


if __name__ == "__main__":
    unittest.main()
