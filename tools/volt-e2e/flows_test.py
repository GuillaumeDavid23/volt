#!/usr/bin/env python3
"""The Maestro flows never tap the buttons of Android's navigation bar when they look for a button of the app."""
import re
import unittest
from pathlib import Path

FLOWS = Path(__file__).with_name("flows")
SYSTEM = [f"com.android.systemui:id/{name}" for name in ("back", "home", "home_button", "recent_apps", "center_group")]


def matches(selector, resource_id):
    """As Maestro does: the whole id, or what follows its last slash."""
    return any(re.fullmatch(selector, value) for value in (resource_id, resource_id.rsplit("/", 1)[-1]))


def selectors(text):
    return [value.strip("'\"") for value in re.findall(r"^\s*(?:- )?id: *(.+?) *$", text, re.M)]


class FlowsTest(unittest.TestCase):
    def test_no_selector_finds_the_navigation_bar(self):
        found = [(str(f.relative_to(FLOWS)), s) for f in sorted(FLOWS.rglob("*.yaml")) for s in selectors(f.read_text())]
        self.assertGreater(len(found), 50)
        self.assertEqual([], [(f, s) for f, s in found if any(matches(s, i) for i in SYSTEM)])

    def test_home_still_finds_the_buttons_of_the_app(self):
        close = [s for s in selectors((FLOWS / "sub/home.yaml").read_text()) if "volt_trip_close" in s]
        self.assertEqual(2, len(close))
        for package in ("fr.hexoria.volt.debug", "fr.hexoria.volt"):
            for name in ("back", "volt_trip_close"):
                self.assertTrue(all(matches(s, f"{package}:id/{name}") for s in close))
        self.assertTrue(matches(close[0], "android:id/button2"))


if __name__ == "__main__":
    unittest.main()
