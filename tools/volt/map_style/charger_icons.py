#!/usr/bin/env python3
"""Draws the icons of the chargers that the app puts on the map (libs/map/volt_charger_mark.*), then run
tools/unix/generate_symbols.sh.

The hexagon of the charger symbol of the vehicle style, by power: fast (50 kW and more) is a filled hexagon and the
largest, medium (22 kW and more) the outlined one, slow a smaller grey one, unknown a pale outline. One to confirm has a
dashed outline, whatever its colour.
"""
from pathlib import Path

STYLES = Path(__file__).resolve().parents[3] / 'data' / 'styles' / 'default'
HEXAGON = 'M17 1.5 31.5 9.8v16.4L17 34.5 2.5 26.2V9.8z'
BOLT = 'm17.99 9.62-6.8 9.23h4.54l-.65 6.97 6.96-9.4h-4.62z'
# fill, outline, bolt, width, height (the view box is 34 x 36).
KINDS = {
    'fast': ('#22D3FF', '#0B1220', '#0B1220', 19, 20),
    'medium': ('#0B1220', '#22D3FF', '#22D3FF', 17, 18),
    'slow': ('#1E2633', '#8A94A6', '#AEB6C4', 14, 15),
    'unknown': ('#0B1220', '#7FA7B8', '#7FA7B8', 15, 16),
}


def svg(fill, outline, bolt, width, height, doubt):
    dash = ' stroke-dasharray="4.2 3"' if doubt else ''
    opacity = ' fill-opacity=".8"' if doubt else ''
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 34 36">'
            f'<path d="{HEXAGON}" fill="{fill}"{opacity} stroke="{outline}" stroke-width="2.4" '
            f'stroke-linejoin="round"{dash}/><path d="{BOLT}" fill="{bolt}"/></svg>\n')


def main():
    for theme in ('light', 'dark'):
        for kind, (fill, outline, bolt, width, height) in KINDS.items():
            for doubt in (False, True):
                name = f'volt-charger-{kind}' + ('-doubt' if doubt else '') + '.svg'
                (STYLES / theme / 'symbols' / name).write_text(svg(fill, outline, bolt, width, height, doubt))


if __name__ == '__main__':
    main()
