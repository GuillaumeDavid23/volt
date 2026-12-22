import json
import pathlib
import re
import tempfile
import unittest

import trip_privacy_check as check


def found(line, name="docs/volt/x.md", private=()):
    return list(check.problems(name, line, private))


class TripPrivacyTest(unittest.TestCase):
    def test_what_a_trip_leaves_behind(self):
        for line in ("Trajet réel, 19/12, 12h53-13h20 : 29 km", "Trajets du 20/12 : batterie froide",
                     "| `x` | trajet `5ce6851c` | oui |", "Parked on 2026-01-04 at 14:12, 1 km away",
                     "replay of the trip of 03/01"):
            self.assertTrue(found(line), line)

    def test_work_dates_and_engineering_stay(self):
        for line in ("Correction du 20/12 (contre-expertise)", "Campagne émulateur, 20/12 0 h 21", "commit `5ce6851c`",
                     "Trajet A : 29 km en 26 min", "Trajets du 20/12 <!-- trip-privacy: ok, simulated -->"):
            self.assertFalse(found(line), line)

    def test_a_private_word_is_never_repeated(self):
        words = [re.compile(r"\bSecretville\b", re.I)]
        self.assertEqual(["android/libs/ev/a.kt:1: private word"], found("from secretville", "android/libs/ev/a.kt", words))
        self.assertFalse(found("Secretville", "website/src/content/legal/cgu.md", words))

    def test_a_telemetry_export(self):
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "e.json"
            path.write_text(json.dumps({"events": [{"sid": "a", "t": 1, "type": "gps", "f": {}}]}))
            self.assertTrue(check.export(path))
            path.write_text(json.dumps({"events": [{"id": 1}]}))
            self.assertFalse(check.export(path))


if __name__ == "__main__":
    unittest.main()
