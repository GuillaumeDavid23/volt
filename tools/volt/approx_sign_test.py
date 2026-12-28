#!/usr/bin/env python3
"""No « ≈ » on any screen, phone or car: an estimate is said in words (« environ », « estimé »).

Looks at the texts of the app, and at the code of its screens outside comments.
"""
import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SIGN = re.compile(r"≈|\\u2248|&#(8776|x2248);", re.I)
SHOWN = ["android/*/src/main/res/*.xml", "data/strings", "iphone/*.strings", "iphone/*.stringsdict"]
CODE = ["android/*/src/main/*.kt", "android/*/src/main/*.java", "android/libs/ev-kmp-poc/*.kt", "iphone/*.swift"]
COMMENT = re.compile(r"^\s*(//|/?\*)")


def found(paths, skip=None):
    files = subprocess.run(["git", "ls-files", "-z", "--", *paths], cwd=ROOT, capture_output=True, text=True, check=True)
    names = [f for f in files.stdout.split("\0") if f and (ROOT / f).is_file()]
    lines = [f"{f}:{i}: {line.strip()}" for f in names
             for i, line in enumerate((ROOT / f).read_text(errors="replace").splitlines(), 1)
             if SIGN.search(line) and not (skip and skip.match(line))]
    return names, lines


class ApproxSignTest(unittest.TestCase):
    def test_no_text_has_the_sign(self):
        names, lines = found(SHOWN)
        self.assertTrue(any("values-fr/volt_" in n for n in names) and any(n.endswith(".strings") for n in names))
        self.assertEqual([], lines)

    def test_no_screen_writes_the_sign_itself(self):
        names, lines = found(CODE, COMMENT)
        self.assertGreater(len(names), 100)
        self.assertEqual([], lines)


if __name__ == "__main__":
    unittest.main()
