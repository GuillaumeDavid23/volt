#!/usr/bin/env python3
"""Is the route drawn and the car followed? Neither is in the accessibility tree, so Maestro cannot tell.

  adb exec-out screencap | guidance_look.py     (guidance on a phone screen, portrait)

  adb exec-out screencap | guidance_look.py --blank     (is there a map at all, by day or by night?)
  adb exec-out screencap | guidance_look.py --bare      (are the streets ahead of the car drawn?)

Says what is missing and exits 1. Seen on 25/12/2026: right instructions over a map without route, not following the car.
"""

import struct
import sys
from collections import Counter

# Shares of the width: inside the « My position » button (its arrow is blue only while following), its white right edge,
# and the map between the controls.
BUTTON, EDGE, MAP = (0.88, 0.954), 0.963, (0.167, 0.833)
MAP_TOP = 0.175
BUTTON_MIN, MAP_MIN = 0.03, 0.002
BLANK_BOTTOM, BLANK_SHARE = 0.55, 0.97
# Ahead of the car, where a town always has streets.
AHEAD, BARE_SHARE = (0.32, 0.47), 0.9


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


def one_colour(raw, rows):
    """The share of the most common colour in these rows of the map."""
    width, height, pixels = pixels_of(raw)
    left, right = (int(s * width) for s in MAP)
    colours = Counter()
    for y in range(int(rows[0] * height), int(rows[1] * height), 4):
        row = pixels[(y * width + left) * 4:(y * width + right) * 4]
        colours.update(zip(row[0::16], row[1::16], row[2::16]))
    return colours.most_common(1)[0][1] / colours.total()


def is_blank(raw):
    """One colour almost everywhere between the banner and the sheet: no road, no name, no route."""
    return one_colour(raw, (MAP_TOP, BLANK_BOTTOM)) >= BLANK_SHARE


def is_bare(raw):
    """No street just ahead of the car, whatever is drawn farther away."""
    return one_colour(raw, AHEAD) >= BARE_SHARE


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
    capture = sys.stdin.buffer.read()
    if sys.argv[1:] == ["--blank"]:
        sys.exit(is_blank(capture))
    if sys.argv[1:] == ["--bare"]:
        sys.exit(is_bare(capture))
    said = missing(capture)
    print(", ".join(said) or "route drawn, car followed")
    sys.exit(bool(said))
