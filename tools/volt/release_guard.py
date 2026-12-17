#!/usr/bin/env python3
"""VoltNav release guard: versionCode, delivered APKs and upgrade compatibility.

The register of delivered APKs is docs/volt/releases/RELEASES.json (procedure: docs/volt/RELEASES.md). Every
long-lived branch carries a copy; the guard reads all of them (main, integration/*, release/*) and merges them, so
an APK delivered from one branch is known to the builds of every other branch.

  release_guard.py code <versionCode>            # when a code was built (new format) or what it means (old one)
  release_guard.py check --code N --sha S --branch B [--remote]
        # before a delivery (CI): N above every delivered APK, and the commit S contains the stable APKs its
        # branch B sits on (its line and the lines below it)
  release_guard.py upgrade-from [--max 2] [--remote]
        # stable APKs in service to update from in the upgrade test: "run artifact sha256 name", newest first
  release_guard.py verify-apk <apk> [--remote]   # an APK file about to be delivered (versionCode read by aapt2)
  release_guard.py compat [--remote]             # JSON for the dashboard: what each APK installs over
  release_guard.py tidy <project files dir> [--apply]  # moves obsolete APK files into an obsoletes/ folder

--remote reads the register of every long-lived branch through the GitHub API (gh CLI, GH_REPO or --repo);
without it, only the local file. Python 3.9+, standard library and gh only.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

LEDGER = "docs/volt/releases/RELEASES.json"
EPOCH = 1767225600  # 2026-01-01T00:00:00Z, the same as tools/unix/version.sh android_code
OFFSET = 30_000_000
STATE_RANK = {"obsolete": 3, "fallback": 2, "test": 1, "current": 0}
LIVE = ("current", "fallback", "test")


# ---------------------------------------------------------------------------------------------- versionCode


def describe_code(code: int) -> str:
    if code >= OFFSET:
        t = dt.datetime.fromtimestamp(EPOCH + (code - OFFSET) * 60, dt.timezone.utc)
        return f"{code}: commit du {t:%Y-%m-%d %H:%M} UTC (format monotone)"
    s = f"{code:08d}"
    return f"{code}: ancien format, 20{s[0:2]}-{s[2:4]}-{s[4:6]}, {int(s[6:8])}e commit du jour sur sa branche"


# -------------------------------------------------------------------------------------------------- register


def merge_ledgers(ledgers: list[dict]) -> dict:
    """One register from the copies of every branch. An APK is identified by its commit and versionCode; when the
    copies disagree, the most retired state wins (an APK declared obsolete anywhere stays obsolete)."""
    lines: dict = {}
    apks: dict = {}
    for ledger in ledgers:
        for name, line in ledger.get("lines", {}).items():
            lines.setdefault(name, line)
        for apk in ledger.get("apks", []):
            key = (apk.get("commit"), apk.get("version_code"))
            old = apks.get(key)
            if old is None or STATE_RANK.get(apk.get("state"), 0) > STATE_RANK.get(old.get("state"), 0):
                apks[key] = {**(old or {}), **apk}
    ordered = sorted(apks.values(), key=lambda a: a.get("version_code") or 0, reverse=True)
    return {"lines": lines, "apks": ordered}


def line_of_branch(ledger: dict, branch: str) -> str | None:
    branch = re.sub(r"^refs/heads/", "", branch or "")
    for name, line in ledger["lines"].items():
        if line.get("branch") == branch:
            return name
    m = re.match(r"integration/(alpha-\d+)$", branch)
    return m.group(1) if m else None


def line_chain(ledger: dict, line: str | None) -> list[str]:
    chain: list[str] = []
    while line and line not in chain:
        chain.append(line)
        line = ledger["lines"].get(line, {}).get("base")
    return chain


def required_stables(ledger: dict, line: str | None) -> list[dict]:
    """The latest stable APK still in use on each line the branch sits on: a build of that branch contains it."""
    out = []
    for name in line_chain(ledger, line):
        stables = [a for a in ledger["apks"] if a.get("line") == name and a.get("kind") == "stable"
                   and a.get("state") in LIVE and a.get("commit")]
        if stables:
            out.append(max(stables, key=lambda a: a.get("version_code") or 0))
    return out


def max_delivered(ledger: dict) -> dict | None:
    coded = [a for a in ledger["apks"] if a.get("version_code")]
    return max(coded, key=lambda a: a["version_code"]) if coded else None


def check(ledger: dict, code: int, branch: str, contains) -> list[str]:
    """Errors that forbid delivering an APK of versionCode [code] built from [branch]; [contains](sha) tells
    whether the built commit contains [sha]."""
    errors = []
    top = max_delivered(ledger)
    if top and code <= top["version_code"]:
        errors.append(
            f"versionCode {code} <= {top['version_code']} ({top.get('name')}) : cette APK ne s'installerait pas "
            "par-dessus une APK déjà livrée. Reconstruire depuis un commit plus récent (tools/unix/version.sh).")
    for apk in required_stables(ledger, line_of_branch(ledger, branch)):
        if not contains(apk["commit"]):
            errors.append(
                f"le commit construit ne contient pas {apk['commit'][:8]} ({apk.get('name')}, ligne {apk['line']}) : "
                f"fusionner {ledger['lines'][apk['line']]['branch']} avant de livrer.")
    return errors


def upgrade_sources(ledger: dict, limit: int) -> list[dict]:
    """Stable APKs in service, newest first: what a driver has installed. An experimental APK is left out: a fix
    of a stable line must not wait for the data format of a later alpha."""
    live = [a for a in ledger["apks"] if a.get("state") in LIVE and a.get("kind") == "stable"
            and a.get("run") and a.get("artifact")]
    return live[:limit]


def compat(ledger: dict) -> list[dict]:
    """For each APK: the live APKs it installs over (lower versionCode) and those it cannot replace."""
    live = [a for a in ledger["apks"] if a.get("state") in LIVE and a.get("version_code")]
    out = []
    for apk in ledger["apks"]:
        code = apk.get("version_code")
        over = [a["name"] for a in live if code and a["version_code"] < code]
        refused = [a["name"] for a in live if code and a["version_code"] > code]
        if apk.get("state") == "obsolete":
            verdict = "obsolète : ne pas installer"
        elif refused:
            verdict = "refusée par-dessus " + ", ".join(refused)
        else:
            verdict = "s'installe par-dessus toutes les APK en service"
        out.append({
            "name": apk.get("name"), "commit": (apk.get("commit") or "")[:8], "version_code": code,
            "state": apk.get("state"), "kind": apk.get("kind"), "line": apk.get("line"),
            "installs_over": over, "refused_over": refused, "verdict": verdict,
            "upgrade_tested_from": apk.get("upgrade_tested_from", []),
        })
    return out


# ---------------------------------------------------------------------------------------------------- sources


def gh(*args: str) -> str:
    return subprocess.run(["gh", "api", *args], check=True, capture_output=True, text=True).stdout


def repo_name(args) -> str:
    return args.repo or os.environ.get("GH_REPO") or os.environ.get("GITHUB_REPOSITORY") or "GuillaumeDavid23/volt"


def load(args) -> dict:
    ledgers = []
    local = Path(args.ledger)
    if local.is_file():
        ledgers.append(json.loads(local.read_text(encoding="utf-8")))
    if args.remote:
        repo = repo_name(args)
        branches = gh(f"repos/{repo}/branches?per_page=100", "--jq", ".[].name").split()
        for br in branches:
            if br == "main" or br.startswith(("integration/", "release/")):
                try:
                    raw = gh(f"repos/{repo}/contents/{LEDGER}?ref={br}", "-H", "Accept: application/vnd.github.raw")
                except subprocess.CalledProcessError:
                    continue  # this branch has no register yet
                ledgers.append(json.loads(raw))
    if not ledgers:
        sys.exit(f"aucun registre trouvé ({LEDGER})")
    return merge_ledgers(ledgers)


def contains_fn(args, sha: str):
    def contains(ancestor: str) -> bool:
        r = subprocess.run(["git", "merge-base", "--is-ancestor", ancestor, sha], capture_output=True)
        if r.returncode in (0, 1):
            return r.returncode == 0
        # Commit not in this (shallow) clone: ask GitHub.
        status = gh(f"repos/{repo_name(args)}/compare/{ancestor}...{sha}", "--jq", ".status").strip()
        return status in ("ahead", "identical")

    return contains


def apk_code(apk: str) -> int:
    sdk = os.environ.get("ANDROID_HOME") or os.path.expanduser("~/Android/Sdk")
    tools = sorted(Path(sdk, "build-tools").glob("*/aapt2")) if Path(sdk, "build-tools").is_dir() else []
    aapt2 = str(tools[-1]) if tools else shutil.which("aapt2")
    if not aapt2:
        sys.exit("aapt2 introuvable (Android build-tools)")
    out = subprocess.run([aapt2, "dump", "badging", apk], check=True, capture_output=True, text=True).stdout
    return int(re.search(r"versionCode='(\d+)'", out).group(1))


# -------------------------------------------------------------------------------------------------------- CLI


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--ledger", default=LEDGER)
    p.add_argument("--repo")
    p.add_argument("--remote", action="store_true")
    sub = p.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("code")
    c.add_argument("code", type=int)
    c = sub.add_parser("check")
    c.add_argument("--code", type=int, required=True)
    c.add_argument("--sha", required=True)
    c.add_argument("--branch", required=True)
    c = sub.add_parser("upgrade-from")
    c.add_argument("--max", type=int, default=2)
    c = sub.add_parser("verify-apk")
    c.add_argument("apk")
    sub.add_parser("compat")
    c = sub.add_parser("tidy")
    c.add_argument("dir")
    c.add_argument("--apply", action="store_true")
    args = p.parse_args(argv)

    if args.cmd == "code":
        print(describe_code(args.code))
        return 0
    ledger = load(args)
    gha = bool(os.environ.get("GITHUB_ACTIONS"))

    if args.cmd == "check":
        line = line_of_branch(ledger, args.branch)
        print(describe_code(args.code))
        print(f"branche {args.branch} → ligne {line or '(aucune)'} ; doit contenir : "
              + (", ".join(f"{a['commit'][:8]} ({a['name']})" for a in required_stables(ledger, line)) or "rien"))
        errors = check(ledger, args.code, args.branch, contains_fn(args, args.sha))
        for e in errors:
            print(f"::error title=Version guard::{e}" if gha else f"ERREUR {e}")
        if not errors:
            top = max_delivered(ledger)
            print(f"OK : {args.code} > {top['version_code'] if top else '-'} (plus haute APK livrée)")
        return 1 if errors else 0

    if args.cmd == "upgrade-from":
        for a in upgrade_sources(ledger, args.max):
            print(a["run"], a["artifact"], a.get("sha256") or "-", re.sub(r"[^A-Za-z0-9]+", "_", a["name"]))
        return 0

    if args.cmd == "verify-apk":
        code = apk_code(args.apk)
        print(describe_code(code))
        top = max_delivered(ledger)
        if top and code <= top["version_code"]:
            print(f"ERREUR versionCode {code} <= {top['version_code']} ({top['name']}) : ne pas livrer cette APK")
            return 1
        print(f"OK : {code} > {top['version_code'] if top else '-'} ({top['name'] if top else '-'})")
        return 0

    if args.cmd == "compat":
        json.dump(compat(ledger), sys.stdout, ensure_ascii=False, indent=2)
        print()
        return 0

    if args.cmd == "tidy":
        root = Path(args.dir)
        for a in ledger["apks"]:
            f = a.get("file")
            if a.get("state") != "obsolete" or not f or not (root / f).is_file():
                continue
            dest = root / Path(f).parent / "obsoletes" / Path(f).name
            print(("déplacé " if args.apply else "à déplacer ") + f"{f} → {dest.relative_to(root)}")
            if args.apply:
                dest.parent.mkdir(exist_ok=True)
                for extra in (root / f, root / (f + ".SHA256.txt")):
                    if extra.is_file():
                        shutil.move(str(extra), str(dest.parent / extra.name))
        return 0
    return 2


if __name__ == "__main__":
    sys.exit(main())
