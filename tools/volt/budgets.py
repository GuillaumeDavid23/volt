#!/usr/bin/env python3
"""Compares measures with the ceilings of budgets.json: size of the Google Play bundle, times on the CI emulator.

  budgets.py bundle.json | timings.tsv ...     (report of play_bundle.py, timings of tools/volt-e2e)

A measure without a ceiling is printed, not judged. Raise a ceiling in the pull request that needs it, with the reason.
"""

import json
import sys
from pathlib import Path


def measures(path):
    text = path.read_text(encoding="utf-8")
    if path.suffix == ".json":
        return {"bundle_mb": json.loads(text)["size"] / 1e6}
    rows = [line.split("\t") for line in text.splitlines()[1:]]
    return {"%s_s" % r[0]: float(r[1]) for r in rows if len(r) > 1}


def compare(found, ceilings):
    """(lines of a Markdown table, names over their ceiling)"""
    lines, over = ["| Measure | Value | Ceiling |", "|---|---|---|"], []
    for name, value in found.items():
        limit = ceilings.get(name)
        if limit is not None and value > limit:
            over.append(name)
        lines.append("| %s | %.1f | %s%s |" % (name, value, "none" if limit is None else limit, " **over**" if name in over else ""))
    return lines, over


def main(paths):
    ceilings = json.loads((Path(__file__).parent / "budgets.json").read_text(encoding="utf-8"))
    found = {}
    for p in paths:
        found.update(measures(Path(p)))
    lines, over = compare(found, ceilings)
    print("\n".join(lines))
    return "Over budget: " + ", ".join(over) if over else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]) if sys.argv[1:] else __doc__)
