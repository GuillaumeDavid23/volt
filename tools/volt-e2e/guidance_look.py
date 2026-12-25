#!/usr/bin/env python3
"""Is the route drawn and the car followed? Neither is in the accessibility tree, so Maestro cannot tell.

  adb exec-out screencap | guidance_look.py     (guidance on a phone screen, portrait)

Says what is missing and exits 1. Seen on 25/12/2026: right instructions over a map without route, not following the car.
"""

import struct
import sys

# Shares of the width: inside the « My position » button (its arrow is blue only while following), its white right edge,
# and the map between the controls.
BUTTON, EDGE, MAP = (0.88, 0.954), 0.963, (0.167, 0.833)
MAP_TOP = 0.175
BUTTON_MIN, MAP_MIN = 0.03, 0.002


def pixels_of(raw):
    """(width, height, RGBA) of a raw capture: 16 bytes of header, then the pixels."""
    width, height = struct.unpack_from("<II", raw)
    return width, height, memoryview(raw)[len(raw) - width * height * 4:]


def button_rows(width, height, pixels):
    """(top, bottom) of the button: the lowest white block of its height. The sheet under it moves with its content."""
    x, start, found = int(EDGE * width), None, None
    for y in range(height // 2, height):
        at = (y * width + x) * 4
        white = min(pixels[at:at + 3]) >= 248
        if white and start is None:
            start = y
        elif not white and start is not None:
            if 0.09 * width < y - start < 0.14 * width:
                found = (start, y)
            start = None
    return found


def share(width, pixels, across, rows, is_blue):
    left, right = (int(s * width) for s in across)
    top, bottom = rows
    found = 0
    for y in range(top, bottom):
        row = pixels[(y * width + left) * 4:(y * width + right) * 4]
        found += sum(map(is_blue, row[0::4], row[1::4], row[2::4]))
    return found / ((right - left) * (bottom - top))


def missing(raw):
    width, height, pixels = pixels_of(raw)
    button = button_rows(width, height, pixels)
    if not button:
        return ["no « My position » button: not the guidance screen"]
    said = []
    if share(width, pixels, BUTTON, button, lambda r, g, b: b > 180 and r < 90) < BUTTON_MIN:
        said.append("the car is not followed")
    if share(width, pixels, MAP, (int(MAP_TOP * height), button[1]), lambda r, g, b: b > 180 and r < 70 and g < 140) < MAP_MIN:
        said.append("the route is not drawn")
    return said


if __name__ == "__main__":
    said = missing(sys.stdin.buffer.read())
    print(", ".join(said) or "route drawn, car followed")
    sys.exit(bool(said))
