#!/usr/bin/env python3
"""Is the route drawn and the car followed? Neither is in the accessibility tree, so Maestro cannot tell.

  adb exec-out screencap | guidance_look.py     (guidance on a phone screen, portrait)

Says what is missing and exits 1. Seen on 25/12/2026: right instructions over a map without route, not following the car.
"""

import struct
import sys

# Shares of the screen: inside the « My position » button (blue only while following), and the map between the controls.
BUTTON = (0.88, 0.6875, 0.954, 0.7333)
MAP = (0.167, 0.175, 0.833, 0.6875)
BUTTON_MIN, MAP_MIN = 0.03, 0.002


def share(raw, box, is_blue):
    """Share of the pixels of [box] that are blue. [raw]: 16 bytes of header, then RGBA."""
    width, height = struct.unpack_from("<II", raw)
    pixels = memoryview(raw)[len(raw) - width * height * 4:]
    left, top, right, bottom = (int(s * n) for s, n in zip(box, (width, height) * 2))
    found = 0
    for y in range(top, bottom):
        row = pixels[(y * width + left) * 4:(y * width + right) * 4]
        found += sum(map(is_blue, row[0::4], row[1::4], row[2::4]))
    return found / ((right - left) * (bottom - top))


def missing(raw):
    said = []
    if share(raw, BUTTON, lambda r, g, b: b > 180 and r < 90) < BUTTON_MIN:
        said.append("the car is not followed")
    if share(raw, MAP, lambda r, g, b: b > 180 and r < 70 and g < 140) < MAP_MIN:
        said.append("the route is not drawn")
    return said


if __name__ == "__main__":
    said = missing(sys.stdin.buffer.read())
    print(", ".join(said) or "route drawn, car followed")
    sys.exit(bool(said))
