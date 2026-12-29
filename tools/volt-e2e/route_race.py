#!/usr/bin/env python3
"""route_race.py LOGCAT LINES [WHAT]: after that many lines, what the driver changed came before WHAT was first said by
VoltTrip, « route built » (and after the route was asked for) or « position 1 after the start »."""

import sys

BUILT = "route built"


def verdict(text, skip, what=BUILT):
    lines = text.split("\n")[int(skip):]

    def said(*words):
        return [i for i, line in enumerate(lines) if any(word in line for word in words)]

    changes = said("VoltScenario: driver:")
    ends = said(*(f"VoltTrip: {w}" for w in ([BUILT, "route through chargers built"] if what == BUILT else [what])))
    starts = said("Calculating the route") if what == BUILT else [-1]
    if not changes or not ends or not starts:
        return f"FAIL race: {len(starts)} start, {len(changes)} change(s), « {what} » {len(ends)} times: nothing is proven"
    if not starts[0] < changes[0] <= changes[-1] < ends[0]:
        return f"FAIL race: not before « {what} », nothing is proven"
    return f"PASS race: {len(changes)} change(s) before « {what} »"


if __name__ == "__main__":
    with open(sys.argv[1], encoding="utf-8", errors="replace") as log:
        print(verdict(log.read(), *sys.argv[2:4]))
