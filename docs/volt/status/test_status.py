"""Consistency tests of the status dashboard: python3 -m unittest docs/volt/status/test_status.py (no network)."""
import copy
import datetime
import json
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "server"))
import status as S  # noqa: E402

NOW = datetime.datetime(2026, 12, 17, 16, 0, tzinfo=datetime.timezone.utc)


def base():
    return {
        "name": "T", "updated": "2026-12-17T15:30:00+00:00",
        "workstreams": [
            {"id": "a3", "name": "A3", "release": "Alpha 3", "subtasks": [
                {"name": "x", "level": "emulator", "target": "car"},
                {"name": "y", "level": "auto_tested", "target": "phone"},
                {"name": "z", "level": "todo", "target": "car", "deferred": "Alpha 4"}]},
            {"id": "a4", "name": "A4", "release": "Alpha 4", "subtasks": [{"name": "w", "level": "todo", "target": "car"}]},
        ],
        "release": {"name": "Alpha 3", "next_release": "Alpha 4", "merge_pr": 43, "criteria": [
            {"id": "replays", "text": "Rejeux", "status": "met"},
            {"id": "regressions", "text": "Non-régression", "status": "todo"},
            {"id": "merge", "text": "Fusion", "status": "todo"},
            {"id": "final_checks", "text": "CI finale", "status": "todo"},
            {"id": "apk", "text": "APK", "status": "todo"}],
            "tests": {"commit": "new1", "updated": "2026-12-17T15:00:00+00:00", "items": [
                {"name": "t1", "where": "emulator", "blocking": True,
                 "results": [{"commit": "old1", "status": "passed", "t": None}]},
                {"name": "t2", "where": "emulator", "results": [{"commit": "new1", "status": "passed", "t": None}]},
                {"name": "v1", "where": "vehicle"}]}},
        "human_actions": [{"ws": "a3", "what": "Essai routier", "priority": "now", "kind": "test", "after": "apk"},
                          {"ws": "a3", "what": "Essai AA", "priority": "parallel", "kind": "test"}],
        "deliveries": [{"name": "APK", "channel": "recommended", "commit": "abc1234"}],
    }


def v(data):
    return S.view_checked(data, now=NOW)


class Indicators(unittest.TestCase):
    def test_other_release_and_deferred_never_count(self):
        st = v(base())["release"]["stages"]
        self.assertEqual((st["dev"]["done"], st["dev"]["total"]), (2, 2))  # z deferred, a4 other release
        self.assertEqual((st["phys"]["done"], st["phys"]["total"]), (0, 2))

    def test_ratios_only(self):
        for s in v(base())["release"]["stages"].values():
            if s["total"]:
                self.assertAlmostEqual(s["ratio"], s["done"] / s["total"])


class Steps(unittest.TestCase):
    def test_not_done_is_not_a_blocker(self):
        r = v(base())["release"]
        self.assertEqual(r["current"]["id"], "regressions")
        self.assertEqual(r["current"]["state"], "next")
        self.assertEqual(r["steps"][2]["state"], "waiting_previous")
        self.assertEqual(v(base())["blocking"], [])

    def test_github_merge_wins_and_flags_late_declarations(self):
        d = base()
        d["github"] = {"merge": {"pr": 43, "merged_at": "2026-12-17T15:05:52Z", "base": "integration/alpha-3",
                                 "merge_sha": "d74475fd", "head_sha": "6c78810b"},
                       "final": {"state": "running", "run": 1}}
        out = v(d)
        steps = {s["id"]: s for s in out["release"]["steps"]}
        self.assertEqual(steps["merge"]["state"], "validated")
        self.assertEqual(steps["merge"]["source"], "GitHub")
        self.assertEqual(steps["final_checks"]["state"], "in_progress")
        self.assertEqual(out["release"]["current"]["id"], "final_checks")
        self.assertEqual(steps["regressions"]["state"], "undeclared")
        self.assertTrue(any("Non-régression" in c for c in out["checks"]))

    def test_failed_final_ci_is_a_blocking_bug(self):
        d = base()
        d["github"] = {"merge": {"pr": 43, "merged_at": "x", "base": "b", "merge_sha": "s", "head_sha": "h"},
                       "final": {"state": "failure", "run": 2}}
        steps = {s["id"]: s for s in v(d)["release"]["steps"]}
        self.assertEqual(steps["final_checks"]["state"], "blocking_bug")


class Tests(unittest.TestCase):
    def test_history_survives_a_new_commit_without_validating_it(self):
        t = v(base())["release"]["tests"]
        states = {i["name"]: i["state"] for i in t["items"]}
        self.assertEqual(states, {"t1": "to_replay", "t2": "passed", "v1": "remaining"})
        self.assertEqual(t["history"]["passed_items"], 2)
        self.assertEqual(t["current"]["passed"], 1)
        self.assertEqual(t["physical"]["remaining"], 1)

    def test_same_code_commit_counts(self):
        d = base()
        d["release"]["tests"]["same_code_as"] = ["old1"]
        states = {i["name"]: i["state"] for i in v(d)["release"]["tests"]["items"]}
        self.assertEqual(states["t1"], "passed")

    def test_legacy_status_field_is_read(self):
        d = base()
        d["release"]["tests"]["items"] = [{"name": "t", "where": "emulator", "status": "passed"}]
        self.assertEqual(v(d)["release"]["tests"]["items"][0]["state"], "passed")


class Coherence(unittest.TestCase):
    def test_actions_one_source(self):
        out = v(base())
        now_ready = [a for a in out["actions"] if a["priority"] == "now" and a["ready"]]
        self.assertEqual(now_ready, [])  # the road test waits for the APK step
        self.assertEqual(out["actions"][0]["after_label"], "APK")

    def test_blocking_bug_contradiction_is_flagged(self):
        d = base()
        d["release"]["criteria"].insert(1, {"id": "blocking_bugs", "text": "Aucun bug", "status": "met"})
        d["problems"] = [{"id": "p", "title": "Crash", "state": "blocking_bug"}]
        self.assertTrue(any("bug bloquant" in c for c in v(d)["checks"]))

    def test_physical_tests_without_test_action_are_flagged(self):
        d = base()
        d["human_actions"] = []
        self.assertTrue(any("essais réels" in c for c in v(d)["checks"]))

    def test_stale_declarations_are_flagged(self):
        d = base()
        d["updated"] = "2026-12-17T10:00:00+00:00"
        d["agents"] = [{"id": "a", "name": "Fil", "status": "working", "updated": "2026-12-17T10:00:00+00:00"}]
        checks = v(d)["checks"]
        self.assertTrue(any("plus de 2 h" in c and "déclarations" in c for c in checks))
        self.assertTrue(any(c.startswith("Fil") for c in checks))

    def test_missing_live_channel_is_explicit(self):
        src = {s["id"]: s for s in v(base())["sources"]}
        self.assertTrue(src["agents"]["missing"])
        self.assertIsNone(src["github"]["t"])


class Live(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        os.environ["DATA_DIR"] = self.tmp
        import importlib
        import server
        self.server = importlib.reload(server)
        self.server.INGEST_TOKEN = "x"
        self.live = self.server.Live()

    def test_checklist_reply_decision(self):
        text = "Livrer l'Alpha 3\n\n✓ Rejeux\n✱ Non-régression voix\n○ Fusion\n○ APK"
        self.live.ingest({"session": "s1", "kind": "checklist", "text": text, "branch": "b",
                          "remote": "https://x/GuillaumeDavid23/volt"})
        self.live.ingest({"session": "s1", "kind": "decision", "text": "Fusionner ?"})
        snap = self.live.snapshot("GuillaumeDavid23/volt")
        a = snap["agents"]["s1"]
        self.assertEqual((a["title"], a["task"], a["done"], a["remaining"]),
                         ("Livrer l'Alpha 3", "Non-régression voix", 1, 3))
        d = base()
        d["_live"] = snap
        out = v(d)
        self.assertEqual(out["actions"][0]["kind"], "decision")
        self.assertEqual(out["agents"][0]["source"], "live")
        self.live.ingest({"session": "s1", "kind": "wake", "text": "decision-chosen"})
        self.assertNotIn("decision", self.live.snapshot(None)["agents"]["s1"])
        with open(os.path.join(self.tmp, "journal", S.now_iso()[:10] + ".jsonl"), encoding="utf-8") as f:
            self.assertEqual(len(f.readlines()), 3)

    def test_declaration_applied_on_the_nas_without_git(self):
        p = self.server.Project({"id": "t", "repo": "GuillaumeDavid23/volt", "declarations": "nas"})
        p.sync = lambda gh: None
        p.decl = base()
        p.apply_op("step", ["regressions", "status=met", "evidence=voix OK"])
        self.assertEqual(p.decl["release"]["criteria"][1]["status"], "met")
        with open(p.decl_file, encoding="utf-8") as f:
            self.assertEqual(json.load(f)["release"]["criteria"][1]["evidence"], "voix OK")
        with self.assertRaises(ValueError):
            p.apply_op("refresh", [])
        with self.assertRaises(ValueError):
            p.apply_op("step", ["inconnu", "status=met"])

    def test_late_event_never_overwrites(self):
        self.live.ingest({"session": "s3", "kind": "checklist", "text": "T\n✱ récent", "t": 200.0})
        self.live.ingest({"session": "s3", "kind": "checklist", "text": "T\n✱ ancien", "t": 100.0})
        self.assertEqual(self.live.snapshot(None)["agents"]["s3"]["task"], "récent")

    def test_subagent_has_its_own_line(self):
        self.live.ingest({"session": "s4", "kind": "tool", "text": "Read"})
        self.live.ingest({"session": "s4", "kind": "tool", "text": "Grep", "agent_id": "sub1"})
        self.assertEqual({"s4", "s4:sub1"} & set(self.live.snapshot(None)["agents"]), {"s4", "s4:sub1"})

    def test_other_repository_is_ignored(self):
        self.live.ingest({"session": "s2", "kind": "tool", "text": "Bash", "remote": "https://x/other/repo"})
        self.assertNotIn("s2", self.live.snapshot("GuillaumeDavid23/volt")["agents"])


class Hook(unittest.TestCase):
    def test_sends_no_command_or_prompt(self):
        sys.path.insert(0, os.path.join(HERE, "agent"))
        import hook
        k, t = hook.classify({"hook_event_name": "PostToolUse", "tool_name": "Bash",
                              "tool_input": {"command": "cat secret"}})
        self.assertEqual((k, t), ("tool", "Bash"))
        k, t = hook.classify({"hook_event_name": "UserPromptSubmit", "prompt": "mon mot de passe"})
        self.assertEqual((k, t), ("wake", None))
        k, t = hook.classify({"hook_event_name": "PostToolUse", "tool_name": "mcp__hearthbot__update_progress_checklist",
                              "tool_input": {"text": "T\n✱ a"}})
        self.assertEqual(k, "checklist")
        k, t = hook.classify({"hook_event_name": "PostToolUse", "tool_name": "mcp__hearthbot__post_message",
                              "tool_input": {"text": "**PR fusionnée.** Détail privé. Suite\nautre ligne"}})
        self.assertEqual(t, "PR fusionnée")


class Releases(unittest.TestCase):
    LEDGER = {"apks": [
        {"name": "A3", "line": "alpha-3", "kind": "stable", "state": "current", "version_code": 30, "commit": "d74475fd11",
         "run": 5, "sha256": "ee"},
        {"name": "A2", "line": "alpha-2", "kind": "stable", "state": "fallback", "version_code": 20, "commit": "621da78011"},
        {"name": "A4 old", "line": "alpha-4", "kind": "experimental", "state": "test", "version_code": 25,
         "commit": "5bacee0911"}]}

    def fetch(self, copies):
        def f(path):
            if path.startswith("repos/o/r/branches?"):
                return [{"name": b} for b in copies]
            ref = path.split("ref=")[1]
            if copies.get(ref) is None:
                raise OSError("404")
            raw = json.dumps(copies[ref]).encode()
            return {"content": S.base64.b64encode(raw).decode()}
        return f

    def test_register_drives_deliveries_and_retired_state_wins(self):
        other = copy.deepcopy(self.LEDGER)
        other["apks"][2]["state"] = "obsolete"  # declared obsolete on another branch
        d = base()
        d["repo"] = "o/r"
        d["releases"] = S.releases_facts(d, self.fetch({"integration/alpha-3": self.LEDGER,
                                                        "integration/alpha-4": other, "main": None}))
        self.assertEqual(d["releases"]["refs"], ["integration/alpha-3", "integration/alpha-4"])
        out = v(d)
        by = {x["name"]: x for x in out["deliveries"]}
        self.assertEqual(out["recommended"]["name"], "A3")
        self.assertEqual(by["A4 old"]["channel"], "obsolete")
        self.assertEqual(by["A2"]["installs_over"], [])
        self.assertEqual(by["A2"]["refused_over"], ["A3"])
        self.assertTrue(by["A2"]["verdict"].startswith("refusée"))
        self.assertEqual(by["A3"]["url"], "https://github.com/o/r/actions/runs/5")
        self.assertEqual(next(s for s in out["sources"] if s["id"] == "releases")["missing"], None)

    def test_without_register_declared_deliveries_stay(self):
        out = v(base())
        self.assertEqual(out["recommended"]["commit"], "abc1234")
        self.assertTrue(next(s for s in out["sources"] if s["id"] == "releases")["missing"])


class RealFile(unittest.TestCase):
    def test_current_file_renders(self):
        with open(S.JSON_PATH, encoding="utf-8") as f:
            data = json.load(f)
        out = v(copy.deepcopy(data))
        json.dumps(out)
        self.assertTrue(out["release"]["steps"])


if __name__ == "__main__":
    unittest.main()
