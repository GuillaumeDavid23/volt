#!/usr/bin/env python3
"""Tests of release_guard.py (python3 tools/volt/release_guard_test.py)."""

import subprocess
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import release_guard as rg  # noqa: E402

LINES = {
    "alpha-2": {"branch": "integration/alpha-2", "base": None},
    "alpha-3": {"branch": "integration/alpha-3", "base": "alpha-2"},
}


def apk(name, line, code, commit, state="current", kind="stable", **kw):
    return {"name": name, "line": line, "version_code": code, "commit": commit, "state": state, "kind": kind, **kw}


class ReleaseGuardTest(unittest.TestCase):
    def setUp(self):
        self.ledger = rg.merge_ledgers([{"lines": LINES, "apks": [
            apk("A2", "alpha-2", 26121703, "a2", "fallback", run=1, artifact="x"),
            apk("A3", "alpha-3", 26121771, "a3", run=2, artifact="y"),
            apk("A3 old", "alpha-3", 26121717, "a3old", "obsolete"),
            apk("A4 test", "alpha-4", 26121784, "a4", "test", "experimental"),
        ]}])

    def test_version_script_is_monotonic_and_above_the_old_format(self):
        out = subprocess.run(["bash", "tools/unix/version.sh", "android_code"], capture_output=True, text=True,
                             cwd=Path(__file__).parents[2], check=True).stdout
        self.assertGreater(int(out), 26129999)
        self.assertLess(int(out) * 10 + 1, 2_100_000_000)  # wear module, Google Play limit

    def test_describe_both_formats(self):
        self.assertIn("2026-12-17 15:19 UTC", rg.describe_code(30504919))
        self.assertIn("2026-12-17", rg.describe_code(26121771))

    def test_lower_or_equal_code_is_refused(self):
        errors = rg.check(self.ledger, 26121784, "integration/alpha-3", lambda s: True)
        self.assertEqual(1, len(errors))
        self.assertIn("26121784", errors[0])
        self.assertEqual([], rg.check(self.ledger, 30504919, "integration/alpha-3", lambda s: True))

    def test_build_must_contain_the_stables_of_its_line_and_below(self):
        missing = rg.check(self.ledger, 30504919, "integration/alpha-3", lambda s: s != "a2")
        self.assertEqual(1, len(missing))
        self.assertIn("integration/alpha-2", missing[0])
        # Obsolete and experimental APKs are never required.
        self.assertEqual(["a3", "a2"], [a["commit"] for a in rg.required_stables(self.ledger, "alpha-3")])

    def test_unknown_branch_only_checks_the_code(self):
        self.assertEqual([], rg.check(self.ledger, 30504919, "claude/x", lambda s: False))
        self.assertEqual("alpha-5", rg.line_of_branch(self.ledger, "refs/heads/integration/alpha-5"))

    def test_obsolete_anywhere_stays_obsolete(self):
        merged = rg.merge_ledgers([
            {"lines": LINES, "apks": [apk("A3", "alpha-3", 26121771, "a3")]},
            {"lines": {}, "apks": [apk("A3", "alpha-3", 26121771, "a3", "obsolete")]},
        ])
        self.assertEqual("obsolete", merged["apks"][0]["state"])

    def test_compat_and_upgrade_sources(self):
        table = {c["name"]: c for c in rg.compat(self.ledger)}
        self.assertEqual(["A4 test"], table["A3"]["refused_over"])
        self.assertIn("obsolète", table["A3 old"]["verdict"])
        self.assertEqual(["A3", "A2"], [a["name"] for a in rg.upgrade_sources(self.ledger, 2)])


if __name__ == "__main__":
    unittest.main()
