#!/usr/bin/env python3
"""route_race.py LOGCAT LINES: after that many lines, what the driver changed came before the first route was built."""

import re
import sys


def verdict(text, skip):
    lines = text.split("\n")[int(skip):]

    def first(what):
        return next((i for i, line in enumerate(lines) if re.search(what, line)), None)

    changes = [i for i, line in enumerate(lines) if "VoltScenario: driver:" in line]
    asked, built = first("Calculating the route"), first(r"VoltTrip: route (built|through chargers built)")
    if not changes or built is None or asked is None:
        return f"FAIL race: route asked {asked}, {len(changes)} change(s), route built {built}: nothing is proven"
    if not asked < changes[0] <= changes[-1] < built:
        return "FAIL race: the route was there before the change, nothing is proven"
    return f"PASS race: {len(changes)} change(s) while the route was calculated"


if __name__ == "__main__":
    with open(sys.argv[1], encoding="utf-8", errors="replace") as log:
        print(verdict(log.read(), sys.argv[2]))
