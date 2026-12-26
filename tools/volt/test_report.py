#!/usr/bin/env python3
"""What the tests really did, from their JUnit reports: how many ran, failed, and which skipped themselves.

  test_report.py NAME=FOLDER_OR_FILE ... [--json OUT] [--min NAME=N]

Prints a Markdown table (added to the summary of a GitHub run). Fails when a suite left no report, ran fewer tests than
its --min, or failed: a job that is green because nothing ran is the worst kind of regression.
"""

import argparse
import json
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def read(where):
    files = [where] if where.is_file() else sorted(where.rglob("TEST-*.xml")) or sorted(where.rglob("*junit*.xml"))
    ran, failed, skipped, seconds = 0, [], [], 0.0
    for f in files:
        for case in ET.parse(f).getroot().iter("testcase"):
            name = "%s.%s" % (case.get("classname", "").rsplit(".", 1)[-1], case.get("name"))
            seconds += float(case.get("time") or 0)
            if case.find("skipped") is not None or case.get("status") in ("notrun", "disabled"):
                skipped.append(name)
                continue
            ran += 1
            if case.find("failure") is not None or case.find("error") is not None:
                failed.append(name)
    return {"ran": ran, "failed": failed, "skipped": skipped, "seconds": round(seconds, 1)}


def problems(suites, minimum):
    wrong = []
    for name, r in suites.items():
        if r["ran"] < minimum.get(name, 1):
            wrong.append("%s: %d tests ran, at least %d expected" % (name, r["ran"], minimum.get(name, 1)))
        if r["failed"]:
            wrong.append("%s: %d failed" % (name, len(r["failed"])))
    return wrong


def table(suites):
    out = ["| Tests | Ran | Failed | Skipped | Seconds |", "|---|---|---|---|---|"]
    out += ["| %s | %d | %d | %d | %.0f |" % (n, r["ran"], len(r["failed"]), len(r["skipped"]), r["seconds"])
            for n, r in suites.items()]
    for kind in ("failed", "skipped"):
        names = sorted({x for r in suites.values() for x in r[kind]})
        if names:
            out += ["", "<details><summary>%s: %d</summary>\n" % (kind.capitalize(), len(names)), *("- " + x for x in names), "", "</details>"]
    return "\n".join(out) + "\n"


def main():
    pair = lambda s: tuple(s.split("=", 1))
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("suites", nargs="+", type=pair)
    p.add_argument("--json", type=Path)
    p.add_argument("--min", action="append", default=[], type=pair)
    a = p.parse_args()
    suites = {name: read(Path(where)) for name, where in a.suites}
    text = table(suites)
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(text)
    if a.json:
        a.json.write_text(json.dumps(suites, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    wrong = problems(suites, {k: int(v) for k, v in a.min})
    if wrong:
        sys.exit("\n".join(wrong))


if __name__ == "__main__":
    main()
