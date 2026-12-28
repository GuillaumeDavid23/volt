#!/usr/bin/env python3
import unittest

import car_ui

DUMP = (
    '<?xml version="1.0"?><hierarchy rotation="0"><node text="" content-desc="" bounds="[0,0][1408,792]">'
    '<node text="Recherche" content-desc="" bounds="[100,200][300,240]"/>'
    '<node text="" content-desc="Paramètres" bounds="[10,20][30,40]"/>'
    '<node text="Hidden" bounds="[0,0][0,0]"/></node></hierarchy>UI hierarchy dumped to: /dev/tty'
)

RESULTS = (
    '<node class="android.widget.EditText" text="Abbeville" bounds="[0,0][100,20]"/>'
    '<node class="android.widget.TextView" text="Abbeville" bounds="[0,100][100,120]"/>'
)


class CarUiTest(unittest.TestCase):
    def test_a_text_or_a_description_is_found_at_its_centre(self):
        self.assertEqual((200, 220), car_ui.find(DUMP, "^Recherche$"))
        self.assertEqual((20, 30), car_ui.find(DUMP, "Param"))

    def test_a_result_is_not_the_words_the_driver_typed(self):
        dump = DUMP.replace("</node></hierarchy>", RESULTS + "</node></hierarchy>")
        self.assertEqual((50, 10), car_ui.find(dump, "^Abbeville"))
        self.assertEqual((50, 110), car_ui.find(dump, "^Abbeville", typed=False))

    def test_nothing_is_found_when_it_is_not_shown(self):
        self.assertIsNone(car_ui.find(DUMP, "Hidden"))
        self.assertIsNone(car_ui.find("ERROR: null root node returned by UiTestAutomationBridge.", ".*"))


if __name__ == "__main__":
    unittest.main()
