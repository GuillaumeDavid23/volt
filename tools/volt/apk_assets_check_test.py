import gzip
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apk_assets_check as c  # noqa: E402

SQLITE = c.SQLITE_HEADER + b"rest"


class ApkAssetsCheckTest(unittest.TestCase):
    def run_check(self, apk, sources, expected):
        return c.check(set(apk), apk.__getitem__, sources, expected)

    def test_gunzipped_asset_under_the_plain_name_passes(self):
        sources = {"volt/places-index-FR.sqlite.gz": gzip.compress(SQLITE)}
        apk = {"assets/volt/places-index-FR.sqlite": SQLITE}
        self.assertEqual([], self.run_check(apk, sources, [("assets/volt/places-index-FR.sqlite", "sqlite")]))

    def test_the_bug_of_22_12_is_caught(self):
        # The app listed (opened) the .gz name, which the APK never holds.
        sources = {"volt/places-index-FR.sqlite.gz": gzip.compress(SQLITE)}
        apk = {"assets/volt/places-index-FR.sqlite": SQLITE}
        problems = self.run_check(apk, sources, [("assets/volt/places-index-FR.sqlite.gz", "gzip")])
        self.assertTrue(any("l'APK ne l'a pas" in p for p in problems), problems)

    def test_missing_altered_unlisted_and_wrong_kind(self):
        sources = {"volt/a.json": b"{}", "volt/b.tsv": b"x", "volt/new.bin": b"n", "volt/a_LICENSES.txt": b"l"}
        apk = {"assets/volt/a.json": b"{", "assets/volt/new.bin": b"n", "assets/volt/a_LICENSES.txt": b"l"}
        problems = self.run_check(apk, sources, [("assets/volt/a.json", "json")])
        self.assertTrue(any("a.json : contenu différent" in p for p in problems))
        self.assertTrue(any("b.tsv absent" in p for p in problems))
        self.assertTrue(any("new.bin n'est pas dans apk_assets.tsv" in p for p in problems))
        self.assertTrue(any("a.json : n'est pas un fichier json" in p for p in problems))
        self.assertFalse(any("LICENSES" in p for p in problems))

    def test_gz_name_opened_directly_in_the_code(self):
        sources = {"volt/places-index-FR.sqlite.gz": b""}
        bad = {"A.kt": 'val X = "volt/places-index-FR.sqlite.gz"\nGZIPInputStream(assets.open(X))'}
        good = {"A.kt": 'val X = "volt/places-index-FR.sqlite.gz"\nPackedAsset.stream(X, assets::open)'}
        self.assertEqual(1, len(c.code_problems(bad, sources)))
        self.assertEqual([], c.code_problems(good, sources))

    def test_the_app_code_of_the_repository_passes(self):
        root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
        self.assertEqual([], c.code_problems(c.read_code(root), c.read_sources(root)))

    def test_the_repository_list_matches_the_sources(self):
        root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
        expected = c.expected_list(os.path.join(root, "tools", "volt", "apk_assets.tsv"))
        listed = {n for n, _ in expected}
        for rel in c.read_sources(root):
            if rel.endswith(("LICENSES.txt", "README.md")):
                continue
            name = "assets/" + (rel[:-3] if rel.endswith(".gz") else rel)
            self.assertIn(name, listed, rel)


if __name__ == "__main__":
    unittest.main()
