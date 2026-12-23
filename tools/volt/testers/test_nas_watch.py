"""The warning when the nightly NAS backup fails or does not run, without restic."""
import datetime
import importlib.util
import json
import os
import sys
import tempfile
import time
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "deploy"))
spec = importlib.util.spec_from_file_location("nas_watch", os.path.join(HERE, "deploy", "nas_watch.py"))
watch = importlib.util.module_from_spec(spec)
spec.loader.exec_module(watch)

OK_NIGHT = "saved\nrestored: ab12 of 2026-12-23T03:50, same bytes as sent\n2026-12-23T04:50:01+01:00 apply\nresult: compliant, nothing older than 14 days\n"


class NasWatchTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.log, self.state = os.path.join(self.dir.name, "nas.log"), os.path.join(self.dir.name, "w", "state.json")
        self.sent = []
        self.hours = 5

    def run_watch(self, log_text, url="https://alert.example/x"):
        with open(self.log, "w") as f:
            f.write(log_text)
        when = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=self.hours)).isoformat()
        backups = [{"time": when, "short_id": "ab12", "tags": ["voltnav-testers"]}]
        with mock.patch.object(watch.nas, "snapshots", return_value=backups), mock.patch.dict(os.environ, {"VOLTNAV_ALERT_URL": url} if url else {}, clear=False):
            if not url:
                os.environ.pop("VOLTNAV_ALERT_URL", None)
            return watch.main(self.state, self.log, send=lambda text, u: self.sent.append(text))

    def test_a_good_night_warns_nobody(self):
        self.assertEqual(0, self.run_watch(OK_NIGHT + OK_NIGHT))
        self.assertEqual([], self.sent)

    def test_an_old_failure_is_forgotten_but_the_last_night_counts(self):
        failed = "FAILED save: restic backup: connection refused\n2026-12-24T04:50:01+01:00 apply\nresult: compliant, nothing older than 14 days\n"
        self.assertEqual(0, self.run_watch(failed + OK_NIGHT))
        self.assertEqual(1, self.run_watch(OK_NIGHT + failed))
        self.assertIn("FAILED save", self.sent[0])

    def test_a_job_that_never_ran_is_seen_through_restic(self):
        self.hours = 40
        self.assertEqual(1, self.run_watch(OK_NIGHT))
        self.assertIn("no backup for 40 hours", self.sent[0])

    def test_warned_once_then_once_a_day_then_when_fixed(self):
        self.hours = 40
        self.run_watch(OK_NIGHT)
        self.run_watch(OK_NIGHT)
        self.assertEqual(1, len(self.sent))
        with open(self.state) as f:
            state = json.load(f)
        state["warned"] = time.time() - 25 * 3600  # a day later
        with open(self.state, "w") as f:
            json.dump(state, f)
        self.run_watch(OK_NIGHT)
        self.assertEqual(2, len(self.sent))
        self.hours = 5
        self.assertEqual(0, self.run_watch(OK_NIGHT))
        self.assertEqual("VoltNav: NAS backup working again", self.sent[-1])

    def test_the_message_holds_no_path_nor_secret(self):
        self.hours = 40
        with mock.patch.object(watch.nas, "snapshots", side_effect=watch.nas.Refused("restic snapshots: Fatal: wrong password for /root/x")):
            with open(self.log, "w") as f:
                f.write(OK_NIGHT)
            os.environ["VOLTNAV_ALERT_URL"] = "https://alert.example/x"
            watch.main(self.state, self.log, send=lambda text, u: self.sent.append(text))
        self.assertNotIn("/root", self.sent[0])
        self.assertNotIn("password", self.sent[0])

    def test_without_address_nobody_is_warned_but_it_fails(self):
        self.hours = 40
        self.assertEqual(1, self.run_watch(OK_NIGHT, url=None))
        self.assertEqual([], self.sent)

    def test_a_warning_not_sent_is_sent_once_the_address_is_set(self):
        self.hours = 40
        self.run_watch(OK_NIGHT, url=None)
        self.run_watch(OK_NIGHT)
        self.assertEqual(1, len(self.sent))
        self.assertIn("no backup for 40 hours", self.sent[0])

    def test_a_failed_post_is_tried_again(self):
        self.hours = 40
        with open(self.log, "w") as f:
            f.write(OK_NIGHT)
        when = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=40)).isoformat()
        backups = [{"time": when, "short_id": "ab12", "tags": ["voltnav-testers"]}]

        def down(text, url):
            raise OSError("unreachable")
        with mock.patch.object(watch.nas, "snapshots", return_value=backups), mock.patch.dict(os.environ, {"VOLTNAV_ALERT_URL": "https://alert.example/x"}):
            watch.main(self.state, self.log, send=down)
        self.run_watch(OK_NIGHT)
        self.assertEqual(1, len(self.sent))


if __name__ == "__main__":
    unittest.main()
