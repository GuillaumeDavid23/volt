#!/usr/bin/env python3
"""Gives the VoltNav shape and colours to the round place icons of Organic Maps, then run
tools/unix/generate_symbols.sh.

The glyphs are kept. Their disc becomes a rounded tile, or the hexagon of the VoltNav chargers for the energy of a
vehicle, and its colour is the one of a family of places. No family has the red, the violet or the grey of the road
events (see traffic_icons.py). Icons that already have the shape are left alone, so it can run again after new icons
come from upstream.
"""
import re
from pathlib import Path

STYLES = Path(__file__).resolve().parents[3] / 'data' / 'styles' / 'default'

# Disc colour of Organic Maps: (day, night).
FAMILIES = {
    '#8c5f93': ('#4A63C8', '#6F88E6'),  # Shops: indigo.
    '#717065': ('#566A85', '#7C90AE'),  # Services: slate.
    '#7f5933': ('#8A5A2B', '#B08152'),  # Culture, leisure and worship: bronze.
    '#c15746': ('#0C8577', '#27A898'),  # Health: green blue.
    '#664e42': ('#1C74A8', '#4A9CCB'),  # Lodging: blue.
    '#bb9342': ('#BC6A12', '#D98B36'),  # Food: orange.
}
ENERGY = {'fuel-m', 'fuel-s'}
ENERGY_FILL = ('#0B1220', '#0B1220')
ENERGY_STROKE = ('#5C6F8F', '#9FB2D2')

DISC = re.compile(r'<circle\b(?P<attrs>[^>]*?)/>')


def number(attrs, name):
    return float(re.search(rf'\b{name}="([\d.]+)"', attrs).group(1))


def tile(cx, cy, r, attributes):
    # A square of the same area as the disc looks as big as it.
    a = r * .93
    return (f'<rect x="{cx - a:.4g}" y="{cy - a:.4g}" width="{2 * a:.4g}" height="{2 * a:.4g}" rx="{a * .62:.3g}" '
            f'{attributes}/>')


def hexagon(cx, cy, r, attributes):
    points = ((0, -1), (.88, -.5), (.88, .5), (0, 1), (-.88, .5), (-.88, -.5))
    return (f'<path d="M{"L".join(f"{cx + r * x:.4g} {cy + r * y:.4g}" for x, y in points)}z" {attributes} '
            'stroke-linejoin="round"/>')


def restyle(name, svg, night):
    discs = list(DISC.finditer(svg))[:2]
    if len(discs) < 2 or 'opacity=".6"' not in discs[0].group('attrs'):
        return svg
    color = re.search(r'fill="(#[0-9a-fA-F]{6})"', discs[1].group('attrs'))
    if not color or color.group(1).lower() not in FAMILIES:
        return svg

    halo, disc = (d.group('attrs') for d in discs)
    cx, cy, r = (number(disc, n) for n in ('cx', 'cy', 'r'))
    outer = number(halo, 'r')
    halo_fill = '#000' if night else '#fff'
    if name in ENERGY:
        shapes = (hexagon(cx, cy, outer * .93,
                          f'fill="{ENERGY_FILL[night]}" stroke="{ENERGY_STROKE[night]}" stroke-width="{r * .13:.3g}"'),)
    else:
        shapes = (tile(cx, cy, outer, f'fill="{halo_fill}" opacity=".6"'),
                  tile(cx, cy, r, f'fill="{FAMILIES[color.group(1).lower()][night]}"'))
    glyph = svg[discs[1].end():]
    if name in ENERGY and night:
        # The night glyphs are black, for the lighter tiles.
        glyph = re.sub(r'(fill[=:]"?)#000(?:000)?\b', r'\1#fff', glyph)
    # Details cut in the glyph.
    glyph = re.sub(color.group(1), FAMILIES[color.group(1).lower()][night], glyph, flags=re.I)
    return svg[:discs[0].start()] + ''.join(shapes) + glyph


# The bolt of the charger marks of the app (volt-charging-hex-m).
CHARGER = ('<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 34 36">'
           '<path d="M17 1.5 31.5 9.8v16.4L17 34.5 2.5 26.2V9.8z" fill="#0B1220" stroke="{ring}" stroke-width="2.4" '
           'stroke-linejoin="round"/>'
           '<path d="m17.99 9.62-6.8 9.23h4.54l-.65 6.97 6.96-9.4h-4.62z" fill="#22D3FF"/></svg>\n')

if __name__ == '__main__':
    for night, theme in enumerate(('light', 'dark')):
        symbols = STYLES / theme / 'symbols'
        for path in symbols.glob('*.svg'):
            old = path.read_text()
            new = restyle(path.stem, old, night)
            if new != old:
                path.write_text(new)
        for name, w, h in (('charging-station-m', 17, 18), ('charging-station-s', 11.3, 12)):
            ring = '#22D3FF' if night else '#0B8FC4'
            (symbols / f'{name}.svg').write_text(CHARGER.format(w=w, h=h, ring=ring))
