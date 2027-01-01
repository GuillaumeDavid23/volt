#!/usr/bin/env python3
"""gap_log.py LOGCAT SECONDS: from the last stop added while driving to the battery told too short on the new route."""

import re
import sys
from datetime import datetime

STAMP = r"^(\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) .*"


def verdict(text, most_s):
    def times(what):
        found = re.findall(STAMP + what, text, re.M)
        return [datetime.strptime("2000-" + t, "%Y-%m-%d %H:%M:%S.%f") for t in found]

    added = times("Stop added while driving")
    if not added:
        return "FAIL gap: no stop added while driving"
    said = [t for t in times(r"New route from (?!.*covered)") if t >= added[-1]]
    if not said:
        return "FAIL gap: the new route is never told too long for the battery"
    after = (said[0] - added[-1]).total_seconds()
    return f"{'PASS' if after <= most_s else 'FAIL'} gap: told {after:.1f} s after the new route"


if __name__ == "__main__":
    with open(sys.argv[1], encoding="utf-8", errors="replace") as log:
        print(verdict(log.read(), float(sys.argv[2])))
