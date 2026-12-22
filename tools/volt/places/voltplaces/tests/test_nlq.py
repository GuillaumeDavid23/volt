import unittest

from voltplaces.nlq import parse


class NlqTest(unittest.TestCase):
    def test_examples(self):
        i = parse("McDo sur mon trajet")
        self.assertEqual((i.brand, i.along_route, i.text), ("mcdonald s", True, ""))
        i = parse("Burger King dans 100 km")
        self.assertEqual((i.brand, i.within_km), ("burger king", 100.0))
        i = parse("Restaurant ouvert à mon arrivée")
        self.assertEqual((i.categories[0], i.open_at_arrival), ("food.restaurant", True))
        i = parse("Lidl avec parking")
        self.assertEqual((i.brand, i.requires), ("lidl", ["parking"]))
        i = parse("Boulangerie à moins de 5 minutes de détour")
        self.assertEqual((i.categories, i.max_detour_min, i.along_route, i.text_is_category), (["food.bakery"], 5.0, True, True))
        i = parse("Toilettes sur les 30 prochains kilomètres")
        self.assertEqual((i.categories, i.within_km, i.along_route), (["services.toilets"], 30.0, True))
        i = parse("Aire de repos avec recharge")
        self.assertEqual((i.categories[0], i.requires), ("mobility.rest_area", ["ev_charging"]))
        i = parse("Restaurant accessible à pied depuis une borne")
        self.assertTrue(i.near_charger)
        i = parse("Hôtel avec recharge électrique")
        self.assertEqual((i.categories[0], i.requires), ("lodging.hotel", ["ev_charging"]))
        i = parse("Supermarché proche de ma prochaine recharge")
        self.assertEqual((i.categories[0], i.near_next_charge), ("food.supermarket", True))

    def test_city_and_free_text(self):
        i = parse("lidl hesdin")
        self.assertEqual((i.brand, i.text), ("lidl", "hesdin"))
        i = parse("quick à abbeville")
        self.assertEqual((i.brand, i.city), ("quick", "abbeville"))
        i = parse("my kebab house")
        self.assertEqual((i.text, i.text_is_category), ("my kebab house", False))


if __name__ == "__main__":
    unittest.main()
