import json
import tempfile
import unittest
from pathlib import Path

import reference


class ReferenceTest(unittest.TestCase):
    def test_sources_are_read_from_the_commit(self):
        s = reference.sources("HEAD")
        self.assertRegex(s["commit"], r"^[0-9a-f]{40}$")
        self.assertIn("3party/boost", " ".join(s["engine_sources"]))
        self.assertGreater(len(s["libraries"]), 10)
        self.assertEqual(s["formats"]["telemetry"], s["formats"]["telemetry in the app"])
        self.assertTrue(all(s["maps_in_the_app"].values()))

    def complete(self, folder):
        for kind in reference.EVIDENCE:
            (folder / (kind + ".json")).write_text(json.dumps({"commit": "abc", "result": "pass"}), encoding="utf-8")
        return {"sources": {"commit": "abcdef"}, "evidence": reference.evidence(folder), "limits": ["x"]}

    def test_stable_needs_every_evidence_on_this_commit(self):
        with tempfile.TemporaryDirectory() as d:
            r = self.complete(Path(d))
        self.assertEqual([], reference.missing(r))
        r["evidence"]["tests"]["content"] = {"app": {"ran": 3, "failed": ["A.b"]}}
        r["evidence"]["bundle"]["content"]["refused"] = ["debuggable"]
        r["evidence"]["apk"]["content"]["commit"] = "999"
        r["evidence"]["phone"]["content"]["result"] = "partial"
        del r["evidence"]["car"]
        r["limits"] = []
        self.assertEqual(6, len(reference.missing(r)))


if __name__ == "__main__":
    unittest.main()
