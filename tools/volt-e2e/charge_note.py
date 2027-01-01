#!/usr/bin/env python3
"""The notification of the charge, as Android holds it.

  adb shell dumpsys notification --noredact | charge_note.py title      its title, nothing without one
  charge_note.py compare <title before> <title after> <minutes>         PASS, or FAIL and exit 1
"""

import re
import sys

ID = 0x0A1E31
TOLERANCE_MIN = 2  # the times are told to the minute, and the charge goes on between the two


def title_of(dump):
    for record in re.split(r"(?=NotificationRecord\()", dump):
        if re.search(rf"\bid={ID}\b", record):
            found = re.search(r"android\.title=\w*\s?\((.*)\)", record)
            if found:
                return found.group(1)
    return ""


def read(title):
    """(target in %, minutes of the day it should be reached at)."""
    target, time = re.search(r"(\d+)\s*%", title), re.search(r"(\d{1,2}):(\d{2})\s*([AP]M)?", title)
    if not target or not time:
        return None
    hour = int(time[1]) % 12 + 12 * (time[3] == "PM") if time[3] else int(time[1])
    return int(target[1]), hour * 60 + int(time[2])


def compare(before, after, minutes):
    was, now = read(before), read(after)
    if not was or not now:
        return False, f"notification: « {before} » then « {after} »: no target or no time to read"
    later = (now[1] - was[1]) % (24 * 60)
    # A battery full before the minutes asked for: later, but by less.
    right = now[0] > was[0] and (abs(later - minutes) <= TOLERANCE_MIN or (now[0] == 100 and 0 < later < minutes))
    return right, f"notification: + {minutes} min asked, {later} min later, {was[0]} % then {now[0]} %"


if __name__ == "__main__":
    if sys.argv[1] == "title":
        print(title_of(sys.stdin.read()))
        sys.exit()
    good, text = compare(sys.argv[2], sys.argv[3], int(sys.argv[4]))
    print("PASS" if good else "FAIL", text)
    sys.exit(0 if good else 1)
