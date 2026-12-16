#!/usr/bin/env python3
"""Render VoltNav's legacy launcher icons (Android 7.1 and older) as PNG.

Android 8+ uses the adaptive icon (mipmap-anydpi-v26, drawable/ic_volt_launcher_foreground.xml).
Older versions fall back to mipmap-<density>/ic_launcher.png and ic_launcher_round.png, which still
showed the Organic Maps logo. This draws the same symbol, with the same geometry and colours as the
vector, on the bleu-nuit background: a rounded square and a disc.

Usage: python3 -I tools/volt/legacy_launcher_icons.py android/libs/branding/src/main/res
Needs Pillow. The generated PNGs are committed; run again only when the symbol changes.
"""

import os
import sys

from PIL import Image, ImageDraw

NIGHT = (0x0B, 0x12, 0x20, 255)
ELECTRIC = (0x00, 0xC8, 0xFF)
ENERGY = (0x53, 0xD8, 0xA1)
SOFT_WHITE = (0xF4, 0xF7, 0xFA, 255)

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
SUPERSAMPLE = 8

# Geometry of ic_volt_launcher_foreground.xml: paths in a 128-unit space, placed in the 108-unit
# adaptive viewport by the group transform below.
SCALE, TX, TY = 0.577, 17.1, 13.9
ARROW = [(64, 14), (104, 108), (64, 89), (24, 108)]
BOLT = [(71, 34), (50, 68), (62, 68), (56, 94), (80, 56), (67, 56)]
BOLT_STROKE = 7
# The legacy icon shows the adaptive viewport's central 72 units, like a launcher mask would.
VISIBLE = (18.0, 90.0)


def to_px(point, size):
    lo, hi = VISIBLE
    k = size / (hi - lo)
    x, y = point
    return ((x * SCALE + TX - lo) * k, (y * SCALE + TY - lo) * k)


def symbol(size):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    arrow = [to_px(p, size) for p in ARROW]

    # Vertical gradient over the arrow's height, as in the vector.
    top, bottom = to_px((0, 14), size)[1], to_px((0, 108), size)[1]
    gradient = Image.new("RGBA", (size, size))
    gdraw = ImageDraw.Draw(gradient)
    for y in range(size):
        t = min(max((y - top) / (bottom - top), 0.0), 1.0)
        colour = tuple(round(a + (b - a) * t) for a, b in zip(ELECTRIC, ENERGY)) + (255,)
        gdraw.line([(0, y), (size, y)], fill=colour)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).polygon(arrow, fill=255)
    layer.paste(gradient, (0, 0), mask)

    draw = ImageDraw.Draw(layer)
    bolt = [to_px(p, size) for p in BOLT]
    stroke = BOLT_STROKE * SCALE * size / (VISIBLE[1] - VISIBLE[0])
    # Round-joined dark outline: the mark's cut-out between the arrow and the bolt.
    draw.polygon(bolt, fill=NIGHT)
    draw.line(bolt + [bolt[0]], fill=NIGHT, width=round(stroke))
    for x, y in bolt:
        r = stroke / 2
        draw.ellipse([x - r, y - r, x + r, y + r], fill=NIGHT)
    draw.polygon(bolt, fill=SOFT_WHITE)
    return layer


def icon(size, round_shape):
    big = size * SUPERSAMPLE
    # Legacy launcher icons keep a small transparent margin around the shape.
    inset = round(big * (0.04 if round_shape else 0.06))
    canvas = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    shape = Image.new("L", (big, big), 0)
    box = [inset, inset, big - inset - 1, big - inset - 1]
    if round_shape:
        ImageDraw.Draw(shape).ellipse(box, fill=255)
    else:
        ImageDraw.Draw(shape).rounded_rectangle(box, radius=round(big * 0.16), fill=255)
    canvas.paste(Image.new("RGBA", (big, big), NIGHT), (0, 0), shape)
    inner = big - 2 * inset
    mark = symbol(inner)
    clipped = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    clipped.paste(mark, (inset, inset), mark)
    canvas.alpha_composite(Image.composite(clipped, Image.new("RGBA", (big, big), (0, 0, 0, 0)), shape))
    return canvas.resize((size, size), Image.LANCZOS)


def main(res_dir):
    for density, size in DENSITIES.items():
        folder = os.path.join(res_dir, "mipmap-" + density)
        os.makedirs(folder, exist_ok=True)
        icon(size, False).save(os.path.join(folder, "ic_launcher.png"), optimize=True)
        icon(size, True).save(os.path.join(folder, "ic_launcher_round.png"), optimize=True)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
