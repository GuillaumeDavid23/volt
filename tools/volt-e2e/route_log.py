#!/usr/bin/env python3
"""Reads the core log (stdin): the first calculation from A to B that ended.

  adb logcat -d -s OMcore:I | route_log.py <lat,lon> <lat,lon>     prints « seconds metres eta », or the failure

Other calculations share the log: the one of the previous route when it ends late, the variants, the one with charges.
Exit 1 while the calculation is not over, 2 when it failed.
"""

import re
import sys

POINT = re.compile(r"ms::LatLon\(([-\d.]+), ([-\d.]+)\)")


def near(point, wanted):
    return all(abs(float(a) - float(b)) < 1e-3 for a, b in zip(point, wanted.split(",")))


def find(lines, start, finish):
    """(seconds, metres, eta) of the route, a text when it failed, None when it is not over."""
    ours, size = False, None
    for line in lines:
        if "Calculating the route of direct length" in line:
            points = POINT.findall(line)
            ours, size = bool(points) and near(points[0], start) and near(points[-1], finish), None
        elif not ours:
            continue
        elif m := re.search(r"Route length: ([\d.]+) meters\. ETA: ([\d.]+) seconds", line):
            size = size or (float(m[1]), float(m[2]))
        elif m := re.search(r"Route (?:found|has warnings), elapsed seconds: ([\d.e-]+)", line):
            return (float(m[1]), *size) if size else "a route without length"
        elif "calculation cancelled" in line:
            ours = False  # started again by the app
        elif "LogCode()" in line:
            return line.strip()
    return None


if __name__ == "__main__":
    found = find(sys.stdin, *sys.argv[1:])
    if found:
        print(found if isinstance(found, str) else "%.3f %.0f %.0f" % found)
    sys.exit(1 if found is None else 2 if isinstance(found, str) else 0)
