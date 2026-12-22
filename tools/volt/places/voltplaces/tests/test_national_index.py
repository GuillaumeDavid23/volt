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


class CommuneAlternativeTest(unittest.TestCase):
    """A real commune typed by the user stays the pivot; a single installed big town one letter away is only offered."""

    def engine(self):
        from voltplaces.search import Engine
        e = Engine.__new__(Engine)
        e.communes = {"calais": (50.95, 1.86, 67000), "calas": (43.4, 5.3, 500), "clais": (49.8, 1.4, 150),
                      "abbeville": (50.1, 1.8, 23000), "amiens": (49.9, 2.3, 134000)}
        e.local_communes = {"calais", "abbeville", "amiens"}
        e.commune_names = {"calais": "Calais", "abbeville": "Abbeville", "amiens": "Amiens"}
        return e

    def test_offer_for_typed_real_commune(self):
        s = self.engine()._alternative("calas", "subway calas")
        self.assertEqual(s, {"kind": "commune", "typed": "calas", "proposed": "Calais", "query": "subway calais"})

    def test_no_offer_when_town_not_typed_as_is(self):
        # "abeville" was corrected by the search itself (not a commune): nothing to offer.
        self.assertIsNone(self.engine()._alternative("abbeville", "leclerc abeville"))

    def test_no_offer_for_a_big_town_or_unknown_word(self):
        e = self.engine()
        self.assertIsNone(e._alternative("amiens", "lidl amiens"))
        self.assertIsNone(e._alternative(None, "lidl"))
