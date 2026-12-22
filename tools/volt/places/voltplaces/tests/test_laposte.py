import unittest
from datetime import date, timedelta

from voltplaces.laposte import _day_value, weekly


def cal(start, weeks, week, overrides=None):
    out = {}
    for i in range(weeks * 7):
        d = start + timedelta(days=i)
        out[d] = (overrides or {}).get(d, week[d.weekday()])
    return out


WEEK = ["off", "09:00-12:00,14:00-17:00", "09:00-12:00,14:00-17:00", "09:00-12:00,14:00-17:00",
        "09:00-12:00,14:00-17:00", "09:00-12:00", "off"]


class LaPosteTest(unittest.TestCase):
    def test_regular_week_with_exceptions_and_expiry(self):
        start = date(2026, 12, 21)
        c = cal(start, 12, WEEK, {date(2026, 12, 25): "off", date(2027, 1, 1): "off"})
        oh, exc, until = weekly(c, start)
        self.assertEqual(oh, "Mo off; Tu-Fr 09:00-12:00,14:00-17:00; Sa 09:00-12:00; Su off")
        self.assertEqual([e["date"] for e in exc], ["2026-12-25", "2027-01-01"])
        self.assertEqual(until, (start + timedelta(days=83)).isoformat())

    def test_irregular_weekday_gives_nothing(self):
        start = date(2026, 12, 21)
        c = cal(start, 6, WEEK)
        for i, d in enumerate(sorted(x for x in c if x.weekday() == 1)):
            c[d] = ["09:00-12:00", "14:00-17:00", "off"][i % 3]
        self.assertEqual(weekly(c, start), (None, [], None))

    def test_past_dates_ignored_and_unreadable_rows(self):
        self.assertEqual(_day_value(["FERME", "", ""]), "off")
        self.assertIsNone(_day_value(["sur rendez-vous"]))
        self.assertEqual(weekly({date(2026, 1, 5): "off"}, date(2026, 12, 20)), (None, [], None))


if __name__ == "__main__":
    unittest.main()
