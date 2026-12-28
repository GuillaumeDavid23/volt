#!/usr/bin/env python3
import gzip
import json
import re
import shutil
import tempfile
import unittest
from pathlib import Path

import tables_release as t


class TablesReleaseTest(unittest.TestCase):
    def setUp(self):
        self.repo = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.repo)
        (self.repo / t.SOURCE).mkdir(parents=True)
        (self.repo / t.ASSETS).mkdir(parents=True)
        self.settings(penalty=900)
        (self.repo / t.ASSETS / "charger_food.tsv.gz").write_bytes(gzip.compress("# Généré le 2026-12-24\nA\tB\n".encode()))
        self.n = 0

    def settings(self, penalty):
        text = json.dumps({"generated": "2026-12-28", "schema": 1, "numbers": {"planner.extra_stop_penalty_s": penalty}})
        (self.repo / t.SOURCE / "settings.json").write_text(text)

    def build(self, previous=None, **release):
        base = {"issued_at": "2026-12-28T06:00:00Z", "rollout": 100, "tables": ["settings", "charger-food"]}
        (self.repo / t.SOURCE / "release.json").write_text(json.dumps({**base, **release}))
        self.n += 1
        self.out = self.repo / f"out{self.n}"
        return t.build(self.repo, self.out, previous)

    def test_files_match_the_manifest_and_are_reproducible(self):
        first = self.build(replaces={"settings": "2026-12-27"})
        for f in first["files"]:
            data = (self.out / f["url"].removeprefix(t.BASE_URL)).read_bytes()
            self.assertEqual((f["size"], f["sha256"]), (len(data), t.sha256(data)))
            content = gzip.decompress(data)
            self.assertEqual((f["installed_size"], f["installed_sha256"]), (len(content), t.sha256(content)))
        self.assertEqual(["2026-12-28", "2026-12-24"], [f["version"] for f in first["files"]])
        self.assertEqual("2026-12-27", first["files"][0]["replaces"])
        self.assertEqual(first, self.build(replaces={"settings": "2026-12-27"}))

    def test_refuses_what_the_phones_would_ignore(self):
        served = self.build()
        with self.assertRaisesRegex(t.Refused, "not after"):
            self.build(served)
        self.settings(penalty=1000)
        with self.assertRaisesRegex(t.Refused, "another file"):
            self.build(served, issued_at="2026-12-28T07:00:00Z")
        later = self.build(served, issued_at="2026-12-28T07:00:00Z", versions={"settings": "2026-12-28.1"})
        self.assertEqual("2026-12-28.1", later["files"][0]["version"])

    def test_refuses_a_wrong_description(self):
        wrong = ({"rollout": 101}, {"rollout": True}, {"tables": ["code"]}, {"tables": ["settings", "settings"]},
                 {"issued_at": "2026-12-28"}, {"replace": {}}, {"replaces": {"tolls": "2026-12-01"}},
                 {"versions": {"settings": "v2"}})
        for w in wrong:
            with self.subTest(w), self.assertRaises(t.Refused):
                self.build(**w)
        (self.repo / t.SOURCE / "settings.json").write_text('{"schema": 1}')
        with self.assertRaisesRegex(t.Refused, "no date"):
            self.build()

    def test_same_tables_as_the_app(self):
        kt = (t.REPO / "android/libs/ev/src/main/java/fr/hexoria/volt/ev/tables/DataTable.kt").read_text(encoding="utf-8")
        ids = re.findall(r'^    [A-Z_]+\("([a-z-]+)",', kt, re.M)
        self.assertEqual(ids, list(t.TABLES))

    def test_the_release_of_the_repository_builds(self):
        out = self.repo / "real"
        manifest = t.build(t.REPO, out)
        self.assertEqual(len(manifest["files"]), len(list((out / "tables").iterdir())))


if __name__ == "__main__":
    unittest.main()
