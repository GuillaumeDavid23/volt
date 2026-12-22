#!/usr/bin/env python3
"""Tests of play_data_safety.py. Run: python3 tools/volt/play_data_safety_test.py"""

import copy
import csv
import io
import json
import unittest

import play_data_safety as ds

TEMPLATE = (ds.HERE / "template.csv").read_text(encoding="utf-8")
ANSWERS = json.loads((ds.HERE / "answers.json").read_text(encoding="utf-8"))


def table(text):
    return list(csv.reader(io.StringIO(text, newline="")))


class DataSafety(unittest.TestCase):
    def test_only_the_value_column_changes(self):
        for version in ("googlePlaytest", "googleRelease"):
            before, after = table(TEMPLATE), table(ds.fill(TEMPLATE, ANSWERS[version]))
            self.assertEqual([r[:2] + r[3:] for r in before], [r[:2] + r[3:] for r in after])
            self.assertEqual(before[0], after[0])

    def test_every_declared_type_is_fully_answered_and_no_other(self):
        for version in ("googlePlaytest", "googleRelease"):
            types = ANSWERS[version]["types"]
            values = {(r[0], r[1]): r[2] for r in table(ds.fill(TEMPLATE, ANSWERS[version]))[1:]}
            self.assertEqual(set(types), {k[1] for k, v in values.items() if k[0].startswith("PSL_DATA_TYPES_") and v})
            for (q, _), v in values.items():
                if q.startswith(ds.USAGE) and q.split(":")[1] not in types:
                    self.assertEqual("", v, q)
            for kind in types:
                q = "%s:%s:" % (ds.USAGE, kind)
                self.assertEqual("false", values[q + "PSL_DATA_USAGE_EPHEMERAL", ""])
                self.assertEqual(1, sum(v == "true" for k, v in values.items() if k[0] == q + "DATA_USAGE_USER_CONTROL"))
                for how, column in (("collected", "COLLECTION"), ("shared", "SHARING")):
                    told = {k[1] for k, v in values.items() if k[0] == q + "DATA_USAGE_%s_PURPOSE" % column and v == "true"}
                    self.assertEqual(set(types[kind].get(how, [])), told)

    def test_the_public_version_declares_no_tester_data(self):
        self.assertEqual({"PSL_APPROX_LOCATION"}, set(ANSWERS["googleRelease"]["types"]))
        self.assertEqual(["PSL_ACM_NONE"], ANSWERS["googleRelease"]["account"]["methods"])

    def test_nothing_is_invented(self):
        a = copy.deepcopy(ANSWERS["googleRelease"])
        a["types"]["PSL_UNKNOWN"] = {"collected": ["PSL_ANALYTICS"], "optional": True}
        with self.assertRaisesRegex(ValueError, "PSL_UNKNOWN"):
            ds.fill(TEMPLATE, a)
        with self.assertRaisesRegex(ValueError, "PSL_NEW_QUESTION"):
            ds.fill(TEMPLATE + "PSL_NEW_QUESTION,,,REQUIRED,New\n", ANSWERS["googleRelease"])
        with self.assertRaisesRegex(ValueError, "five columns"):
            ds.fill("a,b\n", ANSWERS["googleRelease"])

    def test_the_line_ends_of_the_export_are_kept(self):
        self.assertEqual(TEMPLATE.count("\n"), ds.fill(TEMPLATE.replace("\n", "\r\n"), ANSWERS["googleRelease"]).count("\r\n"))

    def test_an_account_without_a_deletion_page_is_reported(self):
        self.assertTrue(ds.missing(ANSWERS["googlePlaytest"]) or ANSWERS["googlePlaytest"]["account"]["deletion_url"])
        self.assertEqual([], ds.missing(ANSWERS["googleRelease"]))


if __name__ == "__main__":
    unittest.main()
