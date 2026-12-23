"""The clean-up of the NAS backups, with a real restic and a local repository."""
import contextlib
import datetime
import importlib.util
import io
import os
import shutil
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("nas_retention", os.path.join(HERE, "deploy", "nas_retention.py"))
nas = importlib.util.module_from_spec(spec)
spec.loader.exec_module(nas)


@unittest.skipUnless(shutil.which("restic"), "restic is not installed")
class NasRetentionTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        env = {"RESTIC_REPOSITORY": self.dir + "/repo", "RESTIC_PASSWORD": "test", "RESTIC_CACHE_DIR": self.dir + "/cache"}
        patch = mock.patch.dict(os.environ, env)
        patch.start()
        self.addCleanup(patch.stop)
        nas.restic("init")

    def save(self, days, folder="data", name="testers.db", tag=nas.TAG):
        path = os.path.join(self.dir, folder)
        os.makedirs(path, exist_ok=True)
        with open(os.path.join(path, name), "wb") as f:
            f.write(os.urandom(50000))
        day = (datetime.datetime.now() - datetime.timedelta(days=days)).strftime("%Y-%m-%d %H:%M:%S")
        nas.restic("backup", "--tag", tag, "--time", day, path)

    def run_it(self, action):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = nas.main(["x", action])
        return code, out.getvalue()

    def ages(self):
        return sorted(round(nas.age_days(s)) for s in nas.snapshots())

    def test_the_age_counts_from_today_whatever_the_folder(self):
        for days, folder in ((40, "a"), (13, "b"), (11, "data"), (1, "data")):
            self.save(days, folder)
        self.assertEqual(1, self.run_it("check")[0])
        self.assertEqual(0, self.run_it("plan")[0])
        self.assertEqual([1, 11, 13, 40], self.ages())
        code, out = self.run_it("apply")
        self.assertEqual(0, code, out)
        self.assertEqual([1, 11], self.ages())

    def test_stopped_backups_leave_nothing_old_and_are_reported(self):
        self.save(30)
        self.save(20)
        code, out = self.run_it("apply")
        self.assertEqual(1, code)
        self.assertIn("no backup for", out)
        self.assertEqual([], self.ages())

    def test_a_shared_repository_is_refused_and_untouched(self):
        self.save(30)
        self.save(30, "other", tag="another-project")
        for action in ("plan", "apply", "check", "trial"):
            code, out = self.run_it(action)
            self.assertEqual(1, code)
            self.assertIn("REFUSED", out)
        self.assertEqual(2, nas.restic("snapshots", "--json").count('"short_id"'))

    def test_forgotten_but_not_pruned_is_not_compliant(self):
        self.save(30)
        self.save(0)
        nas.restic("forget", next(s["id"] for s in nas.snapshots() if nas.age_days(s) > 20))
        self.assertEqual(1, self.run_it("check")[0])
        self.assertEqual(0, self.run_it("apply")[0])

    def test_a_copy_of_a_copy_is_reported(self):
        self.save(0, "data/backup", "testers-20260101-032000.db")
        code, out = self.run_it("check")
        self.assertEqual(1, code)
        self.assertIn("older copies", out)

    def test_the_trial_removes_what_it_added_only(self):
        self.save(1)
        code, out = self.run_it("trial")
        self.assertEqual(0, code, out)
        self.assertIn("was removed", out)
        self.assertEqual([1], self.ages())

    def test_wrong_password_is_refused(self):
        with mock.patch.dict(os.environ, {"RESTIC_PASSWORD": "no"}):
            self.assertEqual(1, self.run_it("apply")[0])


if __name__ == "__main__":
    unittest.main()
