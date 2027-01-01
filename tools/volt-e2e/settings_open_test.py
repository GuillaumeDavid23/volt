#!/usr/bin/env python3
"""The rows of the settings read from a screen: not the switches, the greyed rows nor the headings."""
import unittest

from settings_open import rows


def row(title, inside="", enabled="true"):
    return (f'<node clickable="true" enabled="{enabled}" resource-id="" text="" bounds="[0,0][1080,200]">'
            f'<node clickable="false" enabled="{enabled}" resource-id="android:id/title" text="{title}" '
            f'bounds="[84,100][996,160]"/>{inside}</node>')


class RowsTest(unittest.TestCase):
    def test_only_the_rows_that_open_something(self):
        switch = '<node clickable="false" checkable="true" resource-id="android:id/switch_widget" bounds="[0,0][9,9]"/>'
        heading = '<node clickable="false" resource-id="android:id/title" text="Heading" bounds="[84,100][996,160]"/>'
        dump = ("<?xml version='1.0'?><hierarchy rotation=\"0\">" + heading + row("Map theme") + row("Zoom buttons", switch)
                + row("Profile", enabled="false") + "</hierarchy>UI hierchary dumped to: /dev/tty")
        self.assertEqual([("Map theme", (540, 130))], rows(dump))

    def test_no_screen(self):
        self.assertEqual([], rows("ERROR: could not get idle state."))


if __name__ == "__main__":
    unittest.main()
