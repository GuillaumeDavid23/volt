import unittest

from voltplaces.match import cluster


def rec(src, name, lat, lon, cat="food.fast_food", brand=None, **kw):
    return dict(src=src, name=name, lat=lat, lon=lon, cat=cat, brand=brand, **kw)


class MatchTest(unittest.TestCase):
    def groups(self, recs):
        return sorted(sorted(g) for g in cluster(recs))

    def test_brand_variants_merge(self):
        r = [rec("overture", "McDonald's", 50.10, 1.83, brand="mcdonald s"),
             rec("sirene", "Mc Donalds", 50.1004, 1.8304, brand="mcdonald s")]
        self.assertEqual(self.groups(r), [[0, 1]])

    def test_same_building_different_shops(self):
        r = [rec("overture", "Pharmacie du Centre", 50.0, 1.0, cat="services.pharmacy"),
             rec("sirene", "Boulangerie du Centre", 50.0001, 1.0001, cat="food.bakery")]
        self.assertEqual(self.groups(r), [[0], [1]])

    def test_register_does_not_chain_two_shops(self):
        # "Agence d'Ailly-sur-Noye" (bank, SIRENE) shares only the town name with the town hall.
        r = [rec("overture", "Caisse d'Épargne", 49.7568, 2.3631, cat="services.bank", brand="caisse d epargne",
                 city="Ailly-sur-Noye"),
             rec("overture", "Mairie d'Ailly-sur-Noye", 49.75675, 2.36246, cat="services.townhall",
                 city="Ailly-sur-Noye"),
             rec("sirene", "Agence d'Ailly sur Noye", 49.75711, 2.36248, cat="services.bank", city="Ailly-sur-Noye")]
        self.assertNotIn([0, 1, 2], self.groups(r))
        self.assertIn([1], self.groups(r))

    def test_different_brands_never_merge(self):
        r = [rec("overture", "Burger King", 50.0, 1.0, brand="burger king"),
             rec("sirene", "Quick", 50.0, 1.0, brand="quick")]
        self.assertEqual(self.groups(r), [[0], [1]])

    def test_one_sirene_per_group(self):
        r = [rec("overture", "Lidl", 50.0, 1.0, cat="food.supermarket", brand="lidl"),
             rec("sirene", "Lidl", 50.0002, 1.0, cat="food.supermarket", brand="lidl"),
             rec("sirene", "Lidl", 50.0003, 1.0, cat="food.supermarket", brand="lidl")]
        self.assertEqual(len(cluster(r)), 2)

    def test_register_twins_join(self):
        # Same sign, same street number: one shop registered by two companies (successor not yet closing the old).
        r = [rec("overture", "Le Nautilus", 50.0, 1.0, cat="food.bar", street="3 Rue du Port"),
             rec("sirene", "Le Nautilus", 50.0, 1.0001, cat="food.bar", street="3 Rue du Port"),
             rec("sirene", "Le Nautilus", 50.0001, 1.0001, cat="food.bar", street="3 rue du Port")]
        self.assertEqual(self.groups(r), [[0, 1, 2]])

    def test_register_twins_other_number_stay_apart(self):
        r = [rec("sirene", "Armand Thiery", 50.0, 1.0, cat="shop.clothes", street="4 Rue Haute"),
             rec("sirene", "Armand Thiery", 50.0001, 1.0, cat="shop.clothes", street="12 Rue Haute")]
        self.assertEqual(self.groups(r), [[0], [1]])

    def test_fuel_joins_nearest_station(self):
        r = [rec("overture", "Total Access", 50.0, 1.0, cat="mobility.fuel", brand="total"),
             rec("fuel", None, 50.0005, 1.0, cat="mobility.fuel")]
        self.assertEqual(self.groups(r), [[0, 1]])

    def test_far_apart_stays_apart(self):
        r = [rec("overture", "Lidl", 50.0, 1.0, brand="lidl"), rec("sirene", "Lidl", 50.01, 1.0, brand="lidl")]
        self.assertEqual(len(cluster(r)), 2)

    def test_chain_pins_merge(self):
        r = [rec("overture", "Lidl", 50.367, 2.0298, cat="food.supermarket", brand="lidl"),
             rec("overture", "Lidl", 50.3651, 2.0359, cat="food.supermarket", brand="lidl")]
        self.assertEqual(self.groups(r), [[0, 1]])

    def test_franchise_operator(self):
        r = [rec("overture", "Quick", 50.0985, 1.8660, brand="quick"),
             rec("sirene", "Amirest657", 50.0988, 1.8663, status="open")]
        self.assertEqual(self.groups(r), [[0, 1]])


if __name__ == "__main__":
    unittest.main()
