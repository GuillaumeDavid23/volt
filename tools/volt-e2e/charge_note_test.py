#!/usr/bin/env python3
"""python3 tools/volt-e2e/charge_note_test.py"""

import unittest

import charge_note

DUMP = """  Notification List:
    NotificationRecord(0x0b: pkg=fr.hexoria.volt user=UserHandle{0} id=12345678 tag=null importance=2 key=0|a)
        extras={
                android.title=String (300 m)
        }
    NotificationRecord(0x0c: pkg=fr.hexoria.volt user=UserHandle{0} id=663089 tag=null importance=2 key=0|b)
        extras={
                android.title=String (Recharge : 80\u00a0% vers 14:32)
                android.text=String (Batterie : 24 %)
        }
"""


class ChargeNoteTest(unittest.TestCase):
    def test_the_title_is_the_one_of_the_charge(self):
        self.assertEqual("Recharge : 80\u00a0% vers 14:32", charge_note.title_of(DUMP))
        self.assertEqual("", charge_note.title_of(DUMP.replace("663089", "1")))

    def compare(self, before, after, minutes):
        return charge_note.compare(f"Recharge : {before[0]} % vers {before[1]}", f"Recharge : {after[0]} % vers {after[1]}",
                                   minutes)[0]

    def test_the_time_and_the_target_move_as_asked(self):
        self.assertTrue(self.compare((80, "14:32"), (84, "14:37"), 5))
        self.assertTrue(self.compare((80, "23:57"), (87, "00:07"), 10))
        self.assertTrue(self.compare((97, "14:32"), (100, "14:36"), 10))
        self.assertFalse(self.compare((80, "14:32"), (80, "14:32"), 5))
        self.assertFalse(self.compare((80, "14:32"), (84, "14:52"), 5))
        self.assertFalse(self.compare((80, "14:32"), (79, "14:37"), 5))

    def test_the_clock_of_twelve_hours(self):
        self.assertEqual((80, 14 * 60 + 5), charge_note.read("Charging: 80% around 2:05\u202fPM"))
        self.assertIsNone(charge_note.read("Recharge en pause"))


if __name__ == "__main__":
    unittest.main()
