"""The warning when the nightly NAS backup fails or does not run, without restic."""
import contextlib
import datetime
import io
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

    def mail_env(self, key="xkeysib-abc123"):
        key_file = os.path.join(self.dir.name, "brevo.key")
        with open(key_file, "w") as f:
            f.write(key + "\n")
        return {"VOLTNAV_ALERT_EMAIL": "alert@example.org", "VOLTNAV_ALERT_FROM": "backup@example.org", "VOLTNAV_BREVO_KEY_FILE": key_file}

    def test_an_email_alone_warns(self):
        self.hours = 40
        env = self.mail_env()
        with open(self.log, "w") as f:
            f.write(OK_NIGHT)
        when = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=40)).isoformat()
        backups = [{"time": when, "short_id": "ab12", "tags": ["voltnav-testers"]}]
        ways = []
        with mock.patch.object(watch.nas, "snapshots", return_value=backups), mock.patch.dict(os.environ, env):
            os.environ.pop("VOLTNAV_ALERT_URL", None)
            watch.main(self.state, self.log, send=lambda text, way: ways.append(way))
        self.assertEqual([("alert@example.org", "backup@example.org", env["VOLTNAV_BREVO_KEY_FILE"], None)], ways)

    def test_an_incomplete_email_is_not_a_way(self):
        env = self.mail_env()
        del env["VOLTNAV_ALERT_FROM"]
        self.assertEqual([], watch.targets(env))

    def test_an_api_key_goes_to_the_brevo_api_and_is_never_printed(self):
        env = self.mail_env()
        seen = []

        class Answer:
            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False

        def urlopen(req, timeout):
            seen.append(req)
            return Answer()
        with mock.patch.object(watch.urllib.request, "urlopen", urlopen):
            watch.warn("VoltNav: NAS backup in trouble", watch.targets(env)[0])
        self.assertEqual(watch.BREVO_API, seen[0].full_url)
        self.assertEqual("xkeysib-abc123", seen[0].get_header("Api-key"))
        body = json.loads(seen[0].data)
        self.assertEqual([{"email": "alert@example.org"}], body["to"])
        self.assertEqual({"email": "backup@example.org"}, body["sender"])

    def test_an_smtp_key_needs_its_login(self):
        env = self.mail_env("xsmtpsib-abc123")
        with self.assertRaises(OSError):
            watch.warn("x", watch.targets(env)[0])

    def test_a_failed_email_prints_no_key(self):
        self.hours = 40
        env = self.mail_env()
        with open(self.log, "w") as f:
            f.write(OK_NIGHT)
        when = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=40)).isoformat()
        backups = [{"time": when, "short_id": "ab12", "tags": ["voltnav-testers"]}]

        def refused(text, way):
            raise OSError("401 key xkeysib-abc123 not valid")
        out = io.StringIO()
        with mock.patch.object(watch.nas, "snapshots", return_value=backups), mock.patch.dict(os.environ, env), contextlib.redirect_stdout(out):
            os.environ.pop("VOLTNAV_ALERT_URL", None)
            watch.main(self.state, self.log, send=refused)
        self.assertNotIn("xkeysib", out.getvalue())
        self.assertIn("by e-mail could not be sent", out.getvalue())
        with open(self.state) as f:
            self.assertEqual({}, json.load(f))


if __name__ == "__main__":
    unittest.main()
