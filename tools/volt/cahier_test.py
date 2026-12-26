#!/usr/bin/env python3
"""python3 tools/volt/cahier_test.py"""

import unittest

import cahier

LINE = "- [{x}] **{id}** Une demande.\n  - État : **{state}** (essai). Preuve : écran. Suite : rien.{end}\n"


def request(id="1.1", x="x", state="Validé sur émulateur", end=" Modules : energy, charge."):
    return LINE.format(id=id, x=x, state=state, end=end)


class CahierTest(unittest.TestCase):
    def test_reads_modules_with_or_without_a_kind(self):
        items, errors = cahier.parse(request() + request("1.2", end=" Nature : exploratoire. Modules : map."))
        self.assertEqual([], errors)
        self.assertEqual([["energy", "charge"], ["map"]], [i["modules"] for i in items])
        self.assertEqual(["", "exploratoire"], [i["kind"] for i in items])

    def test_a_request_without_module_is_refused(self):
        self.assertEqual(["1.1: no module"], cahier.parse(request(end=""))[1])

    def test_only_what_was_seen_working_is_reviewed(self):
        items, _ = cahier.parse(
            request("1.1") + request("1.2", " ", "Compilé") + request("1.3", end=" Modules : map.")
            + request("1.4", end=" Modules : voice."))
        again, tests = cahier.to_review(items, ["charge"], ["map", "charge"])
        self.assertEqual(["1.1"], [i["id"] for i in again])
        self.assertEqual(["1.3"], [i["id"] for i in tests])


if __name__ == "__main__":
    unittest.main()
