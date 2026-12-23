"""The NAS backups and their clean-up, with a real restic and a local repository."""
import contextlib
import datetime
import importlib.util
import io
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))


def load(name):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, "deploy", name + ".py"))
    sys.modules[name] = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(sys.modules[name])
    return sys.modules[name]


nas = load("nas_retention")
backup = load("nas_backup")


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


@unittest.skipUnless(shutil.which("restic"), "restic is not installed")
class NasBackupTest(unittest.TestCase):
    setUpRepository = NasRetentionTest.setUp

    def setUp(self):
        self.setUpRepository()
        self.sources = {}
        for name in ("testers", "telemetry"):
            folder = os.path.join(self.dir, name)
            os.makedirs(folder)
            db = sqlite3.connect(os.path.join(folder, name + ".db"))
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("CREATE TABLE things(x)")
            db.execute("INSERT INTO things VALUES (1)")
            db.commit()
            self.addCleanup(db.close)  # open, as in service: the last lines are only in the -wal file
            self.sources["voltnav-" + name] = (os.path.join("/data", name + ".db"), folder)
        with open(os.path.join(self.dir, "testers", "testers.db.erasures"), "w") as f:
            f.write("{}\n")

        def here(container, code, *args):
            folder = self.sources[container][1]
            subprocess.run([sys.executable, "-c", code, *[a.replace("/data", folder) for a in args]], check=True)

        for name, value in (("SOURCES", self.sources), ("STAGE", self.dir + "/stage"), ("in_container", here)):
            patch = mock.patch.object(backup, name, value)
            patch.start()
            self.addCleanup(patch.stop)

    def run_it(self, action):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = backup.main(["x", action])
        return code, out.getvalue()

    def test_a_night_saves_restores_and_cleans(self):
        nas.restic("backup", "--tag", nas.TAG, "--time", "2026-01-01 03:00:00", self.dir + "/testers")
        code, out = self.run_it("nightly")
        self.assertEqual(0, code, out)
        self.assertIn("testers.db: sound, things 1", out)
        self.assertIn("telemetry.db: sound, things 1", out)
        self.assertIn("compliant, nothing older", out)
        self.assertEqual(1, len(nas.snapshots()))
        self.assertIn("testers.db.erasures", nas.restic("ls", "latest"))
        self.assertFalse(os.path.exists(self.dir + "/stage"))
        self.assertFalse([f for _, d in self.sources.values() for f in os.listdir(d) if "part" in f])

    def test_a_failed_backup_is_reported_and_the_old_ones_still_go(self):
        nas.restic("backup", "--tag", nas.TAG, "--time", "2026-01-01 03:00:00", self.dir + "/testers")
        with mock.patch.object(backup, "in_container", side_effect=subprocess.CalledProcessError(1, "docker")):
            code, out = self.run_it("nightly")
        self.assertEqual(1, code)
        self.assertIn("FAILED save", out)
        self.assertEqual([], nas.snapshots())

    def test_altered_files_are_not_a_restoration(self):
        self.assertEqual(0, self.run_it("save")[0])
        with mock.patch.object(backup, "sums", return_value={}):
            code, out = self.run_it("verify")
        self.assertEqual(1, code)
        self.assertIn("differ", out)

    def test_a_shared_repository_receives_nothing(self):
        nas.restic("backup", "--tag", "another-project", self.dir + "/testers")
        self.assertEqual(1, self.run_it("save")[0])
        self.assertEqual(1, nas.restic("snapshots", "--json").count('"short_id"'))


if __name__ == "__main__":
    unittest.main()
