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

    def test_the_buttons_of_the_header_are_counted_from_the_left(self):
        def button(box):
            return f'<node clickable="true" bounds="{box}"/>'

        # Back, routes, options, then a row, « Démarrer » and the zoom of the map.
        boxes = "[422,98][486,162] [22,98][86,162] [350,98][414,162] [16,173][656,409] [30,424][474,488] [1332,88][1396,152]"
        dump = DUMP.replace("</node></hierarchy>", "".join(map(button, boxes.split())) + "</node></hierarchy>")
        self.assertEqual((54, 130), car_ui.header_button(dump, 0))
        self.assertEqual((382, 130), car_ui.header_button(dump, 1))
        self.assertIsNone(car_ui.header_button(dump, 3))

    def test_the_second_route_of_the_list_is_the_second_text_with_a_length(self):
        rows = '<node text="36 min · 50 km" bounds="[0,0][10,10]"/><node text="46 min · 51 km" bounds="[0,20][10,30]"/>'
        dump = DUMP.replace("</node></hierarchy>", rows + "</node></hierarchy>")
        self.assertEqual((5, 25), car_ui.nth(dump, "km$", 1))
        self.assertIsNone(car_ui.nth(dump, "km$", 2))

    def test_nothing_is_found_when_it_is_not_shown(self):
        self.assertIsNone(car_ui.find(DUMP, "Hidden"))
        self.assertIsNone(car_ui.find("ERROR: null root node returned by UiTestAutomationBridge.", ".*"))


if __name__ == "__main__":
    unittest.main()
