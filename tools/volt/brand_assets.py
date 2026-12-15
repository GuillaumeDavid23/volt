#!/usr/bin/env python3
"""Generate VoltNav's presentation assets (logo, banner, social preview) as SVG.

Text is converted to outlines so the files render the same everywhere, GitHub included:
an SVG shown through <img> cannot load web fonts. Glyphs come from Inter Display
(SIL Open Font License 1.1, https://rsms.me/inter/), which allows this use.

Usage: python3 -I tools/volt/brand_assets.py /path/to/InterDisplay-BoldItalic.otf \
           /path/to/InterDisplay-Medium.otf docs/branding/assets
Needs fontTools (pip install fonttools). The generated SVGs are committed; this script
only needs to run again when the identity changes.
"""

import os
import re
import sys

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

NIGHT = "#0B1220"
NIGHT_2 = "#121C2E"
ELECTRIC = "#00C8FF"
ELECTRIC_INK = (
    "#0079A3"  # Electric blue darkened for text on light backgrounds (4.9:1 on white).
)
ENERGY = "#53D8A1"
SOFT_WHITE = "#F4F7FA"
MUTED = "#8FA3BC"

# Navigation arrow with a lightning bolt cut through it, on a 128 x 128 grid.
ARROW = "M64 14 L104 108 L64 89 L24 108 Z"
BOLT = "M71 34 L50 68 L62 68 L56 94 L80 56 L67 56 Z"


class Font:
    def __init__(self, path):
        self.font = TTFont(path)
        self.glyphs = self.font.getGlyphSet()
        self.cmap = self.font.getBestCmap()
        self.upm = self.font["head"].unitsPerEm
        self.hmtx = self.font["hmtx"]

    def text_path(self, text, x, baseline, size, tracking=0.0):
        """SVG path data for text, left-aligned at x. Returns (path, advance width)."""
        scale = size / self.upm
        parts = []
        cursor = x
        for char in text:
            name = self.cmap[ord(char)]
            pen = SVGPathPen(self.glyphs)
            self.glyphs[name].draw(
                TransformPen(pen, (scale, 0, 0, -scale, cursor, baseline))
            )
            parts.append(pen.getCommands())
            cursor += self.hmtx[name][0] * scale + tracking * size
        path = re.sub(
            r"-?\d+\.\d+",
            lambda m: f"{float(m.group()):.1f}".rstrip("0").rstrip("."),
            " ".join(parts),
        )
        return path, cursor - x - tracking * size


def symbol_defs(prefix):
    return f"""
    <linearGradient id="{prefix}-arrow" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="{ELECTRIC}"/>
      <stop offset="1" stop-color="{ENERGY}"/>
    </linearGradient>
    <mask id="{prefix}-cut">
      <path d="{ARROW}" fill="#fff"/>
      <path d="{BOLT}" fill="#000" stroke="#000" stroke-width="7" stroke-linejoin="round"/>
    </mask>"""


def symbol(prefix, transform="", bolt=SOFT_WHITE):
    # The bolt is cut out of the arrow with a mask, so the symbol works on any background.
    return f"""<g transform="{transform}">
    <path d="{ARROW}" fill="url(#{prefix}-arrow)" mask="url(#{prefix}-cut)" stroke-linejoin="round"/>
    <path d="{BOLT}" fill="{bolt}"/>
  </g>"""


def mark():
    """App-icon style mark: symbol on a night-blue tile."""
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128" width="128" height="128">
  <title>VoltNav</title>
  <defs>{symbol_defs("m")}
    <linearGradient id="m-tile" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="{NIGHT_2}"/>
      <stop offset="1" stop-color="{NIGHT}"/>
    </linearGradient>
    <linearGradient id="m-rim" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="{ELECTRIC}" stop-opacity=".55"/>
      <stop offset="1" stop-color="{ENERGY}" stop-opacity=".15"/>
    </linearGradient>
  </defs>
  <rect x="1" y="1" width="126" height="126" rx="30" fill="url(#m-tile)" stroke="url(#m-rim)" stroke-width="2"/>
  {symbol("m", "translate(16 14) scale(.75)")}
</svg>
"""


def symbol_only():
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="20 10 88 102" width="88" height="102">
  <title>VoltNav</title>
  <defs>{symbol_defs("s")}</defs>
  {symbol("s")}
</svg>
"""


def logo(bold, on_dark):
    volt_color = SOFT_WHITE if on_dark else NIGHT
    nav_color = ELECTRIC if on_dark else ELECTRIC_INK
    size = 88
    volt, w1 = bold.text_path("Volt", 0, 0, size, -0.01)
    nav, w2 = bold.text_path("Nav", 0, 0, size, -0.01)
    text_x = 100
    baseline = 96
    width = int(text_x + w1 + w2 + 12)
    kind = "dark" if on_dark else "light"
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} 128" width="{width}" height="128">
  <title>VoltNav</title>
  <defs>{symbol_defs(kind)}</defs>
  {symbol(kind, "translate(-14 2) scale(.95)", SOFT_WHITE if on_dark else NIGHT)}
  <path transform="translate({text_x} {baseline})" fill="{volt_color}" d="{volt}"/>
  <path transform="translate({text_x + w1} {baseline})" fill="{nav_color}" d="{nav}"/>
</svg>
"""


def map_backdrop(width, height):
    """Abstract night map: a few roads and one glowing route. No real geography."""
    roads = [
        (
            f"M-20 {height * 0.78} C {width * 0.2} {height * 0.70}, {width * 0.35} {height * 0.95}, "
            f"{width * 0.62} {height * 0.80} S {width * 0.9} {height * 0.55}, {width + 20} {height * 0.62}"
        ),
        f"M{width * 0.55} -20 C {width * 0.60} {height * 0.3}, {width * 0.50} {height * 0.55}, {width * 0.58} {height + 20}",
        f"M{width * 0.80} -20 L{width * 0.74} {height * 0.4} L{width * 0.86} {height + 20}",
        (
            f"M-20 {height * 0.25} C {width * 0.25} {height * 0.32}, {width * 0.45} {height * 0.12}, "
            f"{width * 0.70} {height * 0.22} S {width * 0.95} {height * 0.10}, {width + 20} {height * 0.18}"
        ),
        f"M{width * 0.66} {height * 0.22} L{width * 0.97} {height * 0.92}",
    ]
    road_paths = "\n    ".join(f'<path d="{d}"/>' for d in roads)
    route = (
        f"M{width * 0.47} {height + 20} C {width * 0.52} {height * 0.72}, {width * 0.60} {height * 0.62}, "
        f"{width * 0.70} {height * 0.50} S {width * 0.86} {height * 0.30}, {width + 20} {height * 0.26}"
    )
    return f"""
  <g fill="none" stroke="#1C2A40" stroke-width="3" stroke-linecap="round">
    {road_paths}
  </g>
  <g fill="none" stroke-linecap="round">
    <path d="{route}" stroke="{ELECTRIC}" stroke-opacity=".18" stroke-width="22"/>
    <path d="{route}" stroke="url(#route)" stroke-width="6"/>
  </g>"""


def banner(bold, medium, width, height, tagline_size, sub_size, radius):
    volt, w1 = bold.text_path("Volt", 0, 0, height * 0.24, -0.01)
    nav, _ = bold.text_path("Nav", 0, 0, height * 0.24, -0.01)
    tagline, _ = medium.text_path("Built for electric journeys.", 0, 0, tagline_size)
    sub, _ = medium.text_path(
        "Open-source EV navigation for Android  ·  based on Organic Maps",
        0,
        0,
        sub_size,
        0.01,
    )
    left = width * 0.065
    symbol_h = height * 0.30
    scale = symbol_h / 102
    title_x = left + 100 * scale
    title_base = height * 0.43
    charger_x = width * 0.70
    charger_y = height * 0.50
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" height="{height}">
  <title>VoltNav - Built for electric journeys.</title>
  <defs>{symbol_defs("b")}
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="{NIGHT_2}"/>
      <stop offset=".6" stop-color="{NIGHT}"/>
      <stop offset="1" stop-color="#08101C"/>
    </linearGradient>
    <linearGradient id="route" x1="0" y1="1" x2="1" y2="0">
      <stop offset="0" stop-color="{ELECTRIC}"/>
      <stop offset="1" stop-color="{ENERGY}"/>
    </linearGradient>
    <linearGradient id="fade" x1="0" y1="0" x2="1" y2="0">
      <stop offset=".34" stop-color="{NIGHT}" stop-opacity=".97"/>
      <stop offset=".7" stop-color="{NIGHT}" stop-opacity="0"/>
    </linearGradient>
    <clipPath id="card"><rect width="{width}" height="{height}" rx="{radius}"/></clipPath>
  </defs>
  <g clip-path="url(#card)">
    <rect width="{width}" height="{height}" fill="url(#bg)"/>
    {map_backdrop(width, height)}
    <g transform="translate({charger_x} {charger_y})">
      <circle r="{height * 0.05}" fill="{NIGHT}" stroke="{ENERGY}" stroke-width="3"/>
      <path transform="scale({height * 0.0011})" d="M6 -26 L-12 4 L-1 4 L-6 26 L13 -6 L2 -6 Z" fill="{ENERGY}"/>
    </g>
    <rect width="{width}" height="{height}" fill="url(#fade)"/>
    <rect x="1" y="1" width="{width - 2}" height="{height - 2}" rx="{radius}" fill="none" stroke="{ELECTRIC}" stroke-opacity=".22" stroke-width="2"/>
    {symbol("b", f"translate({left - 20 * scale} {title_base - symbol_h * 0.86 - 10 * scale}) scale({scale})")}
    <path transform="translate({title_x} {title_base})" fill="{SOFT_WHITE}" d="{volt}"/>
    <path transform="translate({title_x + w1} {title_base})" fill="{ELECTRIC}" d="{nav}"/>
    <path transform="translate({left} {height * 0.62})" fill="{SOFT_WHITE}" d="{tagline}"/>
    <path transform="translate({left} {height * 0.62 + sub_size * 2.1})" fill="{MUTED}" d="{sub}"/>
  </g>
</svg>
"""


def palette(medium):
    swatches = [
        ("Electric blue", ELECTRIC),
        ("Night blue", NIGHT),
        ("Energy green", ENERGY),
        ("Soft white", SOFT_WHITE),
        ("Electric ink", ELECTRIC_INK),
        ("Muted steel", MUTED),
        ("Night surface", NIGHT_2),
    ]
    label_color = (
        "#71849C"  # Readable on both GitHub themes (3.8:1 on white, 4.9:1 on #0D1117).
    )
    cell = 168
    width = cell * len(swatches)
    parts = []
    for i, (name, color) in enumerate(swatches):
        x = i * cell
        label, _ = medium.text_path(name, 0, 0, 15)
        code, _ = medium.text_path(color, 0, 0, 13)
        parts.append(
            f'<rect x="{x + 8}" y="8" width="{cell - 16}" height="96" rx="14" fill="{color}" stroke="#8FA3BC" stroke-opacity=".35"/>'
            f'<path transform="translate({x + 10} 128)" fill="{label_color}" d="{label}"/>'
            f'<path transform="translate({x + 10} 148)" fill="{label_color}" d="{code}"/>'
        )
    body = "\n  ".join(parts)
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} 160" width="{width}" height="160">
  <title>VoltNav palette</title>
  {body}
</svg>
"""


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    bold = Font(sys.argv[1])
    medium = Font(sys.argv[2])
    out = sys.argv[3]
    os.makedirs(out, exist_ok=True)
    files = {
        "voltnav-mark.svg": mark(),
        "voltnav-symbol.svg": symbol_only(),
        "voltnav-logo-dark.svg": logo(bold, on_dark=True),
        "voltnav-logo-light.svg": logo(bold, on_dark=False),
        "voltnav-banner.svg": banner(bold, medium, 1280, 400, 34, 19, 24),
        "voltnav-social-preview.svg": banner(bold, medium, 1280, 640, 46, 24, 0),
        "voltnav-palette.svg": palette(medium),
    }
    for name, svg in files.items():
        with open(os.path.join(out, name), "w", encoding="utf-8") as f:
            f.write(svg)
        print(name)


if __name__ == "__main__":
    main()
