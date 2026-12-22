#!/usr/bin/env python3
"""Refuses a push that would publish somebody's trip (docs/volt/TEST_TELEMETRY.md, « Dépôt public »).

usage: trip_privacy_check.py            every file Git tracks
       VOLT_PRIVATE_WORDS=FILE ...      also refuses each word of that private file, one a line

Looks for what a real trip leaves behind: a telemetry export, the day or hour of a trip told in a report, the id of a
session or a trip. It names the file and the line, never the words of the private file. A line that is right in spite
of the check carries « trip-privacy: ok » and why.
"""
import json
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
OURS = ("docs/volt/", "docs/design/", "tools/volt", "website/", "android/libs/ev/", "android/app/src/")
TEXT = {".md", ".kt", ".java", ".py", ".json", ".csv", ".tsv", ".txt", ".js", ".ts", ".yaml", ".yml", ".sh", ".astro"}
# The publisher's own address is public by law.
LEGAL = ("website/src/content/legal/", "website/src/layouts/Base.astro", "website/src/i18n/")
ALLOWED = "trip-privacy: ok"

DAY = r"(?:\b[0-3]?\d/[01]\d\b(?:/20\d\d)?|\b20\d\d-[01]\d-[0-3]\d\b)"
HOUR = r"\b[0-2]?\d ?[h:] ?[0-5]\d\b"
TRIP = r"(?:trajets?|trips?|roul(?:é|age|ant)|drove|driving|garée?|parked|arrivée|arrived)"
RULES = (
    ("day and hour of a trip", re.compile(r"%s[^|]{0,40}%s.{0,80}\b%s\b|\b%s\b[^|]{0,60}%s[^|]{0,40}%s"
                                          % (DAY, HOUR, TRIP, TRIP, DAY, HOUR), re.I)),
    ("day of a real trip", re.compile(r"\b(?:trajets?|trips?) (?:réels? )?(?:du|of|of the) (?:[0-3]?\d-)?%s" % DAY, re.I)),
    ("id of a trip or session", re.compile(r"\b(?:trajet|trip|session)s? ?\(?`[0-9a-f]{8}(?:-[0-9a-f-]+)?`", re.I)),
)


def export(path):
    """True for a telemetry export: its records carry a session with a place or a trip."""
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (ValueError, OSError):
        return False
    records = data.get("events", []) if isinstance(data, dict) else data
    if isinstance(data, dict) and {"track", "predictions"} <= data.keys():
        return bool(data["track"])
    return isinstance(records, list) and any(isinstance(r, dict) and {"sid", "t", "f"} <= r.keys() for r in records[:50])


def problems(name, text, private=()):
    for number, line in enumerate(text.splitlines(), 1):
        if ALLOWED in line:
            continue
        for what, rule in RULES:
            if name.startswith("docs/") and rule.search(line):
                yield "%s:%d: %s" % (name, number, what)
        if not name.startswith(LEGAL) and any(word.search(line) for word in private):
            yield "%s:%d: private word" % (name, number)


def private_words():
    path = os.environ.get("VOLT_PRIVATE_WORDS")
    if not path:
        return []
    words = pathlib.Path(path).read_text(encoding="utf-8").splitlines()
    return [re.compile(r"\b%s\b" % re.escape(w.strip()), re.I) for w in words if w.strip() and not w.startswith("#")]


def main():
    tracked = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z", *OURS], capture_output=True, text=True,
                             check=True).stdout.split("\0")
    private, found = private_words(), []
    for name in filter(None, tracked):
        path = ROOT / name
        if path.suffix not in TEXT or not path.is_file():
            continue
        found += problems(name, path.read_text(encoding="utf-8", errors="replace"), private)
        if path.suffix == ".json" and export(path):
            found.append("%s: telemetry export" % name)
    print("\n".join(found) or "no trip found")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
