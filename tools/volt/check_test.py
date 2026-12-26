#!/usr/bin/env python3
"""Tests of check.py: what was proved stays so until something it depends on changes, and nothing is left out in silence."""

import re
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import check
import modules

EV = "android/libs/ev/src/main/java/fr/hexoria/volt/ev/"
APP = "android/app/src/"


class Checks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.files, map_ = check.Files(), modules.load()
        map_.files = [f for f in cls.files.hash if not modules.DOC.search(f)]
        cls.plan = check.Plan(cls.files, map_, modules.users(map_.files))

    def moved(self, path, key):
        """Does a change of this file ask for this test class again?"""
        self.assertIn(path, self.files.hash)
        before = self.plan.jvm_print(*key)
        with mock.patch.dict(self.files.hash, {path: "changed"}):
            self.plan.shared = {}
            after = self.plan.jvm_print(*key)
        self.plan.shared = {}
        return before != after

    def test_a_result_holds_until_a_dependency_changes(self):
        planner = (":libs:ev", "PlannerTest")
        self.assertTrue(self.moved(EV + "EVRoutePlanner.kt", planner))
        self.assertTrue(self.moved("android/gradle/libs.versions.toml", planner))
        self.assertFalse(self.moved("tools/volt/testers/server.py", planner))
        self.assertFalse(self.moved(APP + "main/res/values/strings.xml", planner))

    def test_files_opened_by_their_path_count(self):
        self.assertTrue(self.moved("tools/volt/testers/server.py", (":libs:ev", "TesterServerTest")))
        self.assertTrue(self.moved("data/countries.json", (":libs:ev", "DepartmentMapsTest")))
        self.assertTrue(self.moved("docs/volt/OBD2_COMPATIBILITY.md", (":libs:ev", "ObdCompatibilityTest")))
        self.assertTrue(self.moved("tools/volt/testers/server.py", (":app", "VoltProfileTest")))

    def test_gradle_knows_the_files_that_tests_open(self):
        """Without them in volt-checks.gradle, Gradle gives back an old result after such a file changed."""
        known = re.findall(r"'((?:tools|docs|android|data)/[^'*]+)", (check.ROOT / "android/groovy/volt-checks.gradle").read_text())
        for (project, name), file in self.plan.jvm.items():
            folder = check.PROJECTS[project][0]
            for f in self.plan.read_by_path([modules.read(file)]):
                # DepartmentMapsTest opens "data/$list": the two lists are named in volt-checks.gradle.
                if not f.startswith((folder + "/src/test/", "data/")):
                    self.assertTrue(any(f == k or f.startswith(k + "/") for k in known), f"{name} opens {f}")

    def test_every_test_is_played_somewhere(self):
        """A module with tests that no command names: they would exist and never run."""
        workflow = (check.ROOT / ".github/workflows/volt-android.yaml").read_text()
        for f in self.plan.map.files:
            c = modules.command(f) if f.startswith("android/") and modules.is_test(f) else None
            if c and c[0].startswith("jvm ") and check.TEST.search(modules.read(f)):
                self.assertIn(c[0][4:], check.PROJECTS, f)
        for project, (_, task) in check.PROJECTS.items():
            self.assertRegex(workflow, rf"(?<!\w)(:?){project[1:]}:{task}\b")

    def test_an_app_test_depends_on_every_screen(self):
        key = (":app", "VoltCompactPanelTest")
        self.assertTrue(self.moved(APP + "main/res/values/strings.xml", key))
        self.assertTrue(self.moved(EV + "EVRoutePlanner.kt", key))
        self.assertFalse(self.moved(APP + "test/java/fr/hexoria/volt/app/VoltGarageTest.kt", key))

    def test_quick_takes_the_test_of_the_file_first(self):
        with tempfile.TemporaryDirectory() as d, mock.patch.object(check, "STORE", Path(d) / "passed.json"):
            passed = check.Passed(False)
            passed.add(":app VoltCompactPanelTest", "x", 19)
            changed = {APP + "main/java/fr/hexoria/volt/app/ui/VoltCompactPanel.kt"}
            picked, later = check.choose_quick(self.plan, passed, changed, lambda key: "")
            self.assertIn((":app", "VoltCompactPanelTest"), picked)
            resource = {APP + "main/res/layout/volt_vehicle_picker.xml"}
            self.assertTrue(check.choose_quick(self.plan, passed, resource, lambda key: "")[0], "a layout has tests too")
            self.assertFalse([n for _, n in picked if "Sweep" in n])

    def test_results_are_kept_between_runs_and_fresh_ignores_them(self):
        with tempfile.TemporaryDirectory() as d, mock.patch.object(check, "STORE", Path(d) / "a/passed.json"):
            first = check.Passed(False)
            for state in range(30):
                first.add("T", str(state), 1.5)
            first.save()
            again = check.Passed(False)
            self.assertTrue(again.holds("T", "29"))
            self.assertFalse(again.holds("T", "0"), "only the last states are kept")
            self.assertFalse(again.holds("T", "other"))
            self.assertEqual(1.5, again.seconds("T"))
            self.assertFalse(check.Passed(True).holds("T", "29"))

    def test_every_flow_has_a_share(self):
        """The shares of the CI, together, play every flow."""
        script = (check.ROOT / "tools/volt-e2e/e2e.sh").read_text()
        choice = script[script.index("  mapfile -t FLOWS"):script.index("want() {")].rsplit("fi\n", 1)[0]
        folder = check.ROOT / "tools/volt-e2e"

        def flows(part):
            r = subprocess.run(["bash", "-c", f'DIR="{folder}"; PART="{part}"\n{choice}\nprintf "%s\\n" "${{FLOWS[@]}}"'],
                               capture_output=True, text=True, check=True)
            return [Path(f).name for f in r.stdout.split()]

        whole = flows("")
        parts = set(re.findall(r"part: (flows-\S+?),", (check.ROOT / ".github/workflows/volt-android.yaml").read_text()))
        self.assertEqual({"flows-1/2", "flows-2/2"}, parts)
        self.assertEqual(sorted(whole), sorted(f for p in parts for f in flows(p)))
        steps = {"nav-start.yaml", "nav-check.yaml", "nav-stop.yaml", "voice.yaml"}
        self.assertEqual({p.name for p in (folder / "flows").glob("*.yaml")} - steps, set(whole))


if __name__ == "__main__":
    unittest.main()
