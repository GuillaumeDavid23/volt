import datetime as dt
import json
import unittest

from voltplaces import hours


class HoursTest(unittest.TestCase):
    def test_basic(self):
        v = "Mo-Fr 08:00-12:00,14:00-19:00; Sa 09:00-12:00"
        self.assertTrue(hours.is_open(v, dt.datetime(2026, 12, 21, 9, 0)))  # Monday
        self.assertFalse(hours.is_open(v, dt.datetime(2026, 12, 21, 13, 0)))
        self.assertFalse(hours.is_open(v, dt.datetime(2026, 12, 20, 10, 0)))  # Sunday
        self.assertTrue(hours.is_open(v, dt.datetime(2026, 12, 19, 11, 59)))

    def test_midnight_and_247(self):
        self.assertTrue(hours.is_open("Fr-Sa 18:00-02:00", dt.datetime(2026, 12, 20, 1, 30)))  # Sunday 1:30
        self.assertTrue(hours.is_open("24/7", dt.datetime(2026, 12, 25, 3, 0)))

    def test_public_holiday(self):
        v = "Mo-Sa 08:00-20:00; PH off"
        self.assertFalse(hours.is_open(v, dt.datetime(2026, 12, 25, 10, 0)))
        self.assertTrue(hours.is_open(v, dt.datetime(2026, 12, 24, 10, 0)))
        self.assertEqual(hours.easter(2027), dt.date(2027, 3, 28))

    def test_unknown_is_none(self):
        self.assertIsNone(hours.is_open("Jan-Mar Mo-Fr 08:00-12:00", dt.datetime(2026, 1, 5, 9)))
        self.assertIsNone(hours.is_open("sunrise-sunset", dt.datetime(2026, 1, 5, 9)))
        self.assertIsNone(hours.is_open(None, dt.datetime(2026, 1, 5, 9)))

    def test_prix_carburants(self):
        jours = [{"@id": str(i), "@ferme": "", "horaire": {"@ouverture": "07.00", "@fermeture": "20.00"}}
                 for i in range(1, 7)] + [{"@id": "7", "@ferme": "1"}]
        self.assertEqual(hours.from_prix_carburants(json.dumps({"jour": jours})), "Mo-Sa 07:00-20:00; Su off")
        # A day without hours is unknown: no value rather than "closed".
        self.assertIsNone(hours.from_prix_carburants(json.dumps({"jour": jours[:6]})))


if __name__ == "__main__":
    unittest.main()


class AnnuaireHoursTest(unittest.TestCase):
    def test_ranges_and_comment(self):
        import json

        from voltplaces.sources import annuaire_hours
        p = {"nom_jour_debut": "Lundi", "nom_jour_fin": "Jeudi", "valeur_heure_debut_1": "09:00:00",
             "valeur_heure_fin_1": "12:00:00", "valeur_heure_debut_2": "14:00:00", "valeur_heure_fin_2": "17:00:00",
             "commentaire": ""}
        self.assertEqual(annuaire_hours(json.dumps([p])), "Mo-Th 09:00-12:00,14:00-17:00")
        # A free-text exception cannot be read reliably: unknown, not guessed.
        self.assertIsNone(annuaire_hours(json.dumps([dict(p, commentaire="fermé pendant les vacances")])))
        self.assertIsNone(annuaire_hours(None))
