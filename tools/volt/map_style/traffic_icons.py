#!/usr/bin/env python3
"""Draws the icons of the road events for the map, then run tools/unix/generate_symbols.sh.

The state is visible without its colour: confirmed is a full disc, unconfirmed is a ring, planned is a ring
with a clock, outdated is a smaller grey disc. The red is kept out of the map palettes (see signals.py).
"""
import json
from pathlib import Path

STYLES = Path(__file__).resolve().parents[3] / 'data' / 'styles' / 'default'

# In a 20 x 20 box, drawn with the current ink colour.
GLYPHS = {
    'closure': '<rect x="3.5" y="7.6" width="13" height="4.8" rx="1.2" fill="{ink}"/>',
    'accident': '<path d="M10 2.2l1.9 4.1 4.3-1.5-1.5 4.3 4.1 1.9-4.1 1.9 1.5 4.3-4.3-1.5L10 19.8l-1.9-4.1'
                '-4.3 1.5 1.5-4.3-4.1-1.9 4.1-1.9-1.5-4.3 4.3 1.5z" fill="{ink}"/>',
    'congestion': ''.join(f'<rect x="6" y="{y}" width="8" height="4" rx="1.4" fill="{{ink}}"/>' for y in (2.6, 8, 13.4)),
    'roadworks': '<path d="M8.7 3h2.6l4.2 12h-11z" fill="{ink}"/><path d="M7.3 8.6h5.4M6 12.2h8" '
                 'stroke="{paper}" stroke-width="1.5"/><rect x="2.8" y="15" width="14.4" height="2" rx="1" '
                 'fill="{ink}"/>',
    'lanes': '<path d="M6 17V3M14 17v-4.5c0-2-3-2.6-3-5V3" fill="none" stroke="{ink}" stroke-width="2.6" '
             'stroke-linecap="round" stroke-linejoin="round"/>',
    'hazard': '<path d="M10 3.5v8" stroke="{ink}" stroke-width="3" stroke-linecap="round"/>'
              '<circle cx="10" cy="16" r="1.8" fill="{ink}"/>',
}

SIGNALS = json.loads((Path(__file__).parent / 'signals.json').read_text())
THEMES = {
    theme: {'red': SIGNALS['event_confirmed'][night], 'planned': SIGNALS['event_planned'][night],
            'grey': SIGNALS['event_outdated'][night], 'paper': '#FFFFFF'}
    for night, theme in enumerate(('light', 'dark'))
}
THEMES['dark']['night'] = '#141B2B'


def icon(kind, state, theme):
    glyph = GLYPHS[kind]
    if state == 'outdated':
        size, body = 22, (f'<circle cx="11" cy="11" r="9" fill="{theme["grey"]}" stroke="{theme["paper"]}" '
                          f'stroke-width="1.5"/><g transform="translate(5.5 5.5) scale(.55)">'
                          + glyph.format(ink=theme['paper'], paper=theme['grey']) + '</g>')
    elif state == 'unconfirmed':
        paper = theme.get('night', theme['paper'])
        size, body = 30, (f'<circle cx="15" cy="15" r="12" fill="{paper}" stroke="{theme["red"]}" stroke-width="2.5"/>'
                          '<g transform="translate(7.5 7.5) scale(.75)">'
                          + glyph.format(ink=theme['red'], paper=paper) + '</g>')
    elif state == 'planned':
        paper = theme.get('night', theme['paper'])
        size, body = 30, (f'<circle cx="14" cy="16" r="11" fill="{paper}" stroke="{theme["planned"]}" '
                          f'stroke-width="2.5"/><g transform="translate(7 9) scale(.7)">'
                          + glyph.format(ink=theme['planned'], paper=paper) + '</g>'
                          f'<circle cx="24" cy="6" r="5" fill="{theme["planned"]}" stroke="{paper}" stroke-width="1"/>'
                          f'<path d="M24 3.3V6l1.9 1.2" fill="none" stroke="{paper}" stroke-width="1.2" '
                          'stroke-linecap="round"/>')
    else:
        size, body = 30, (f'<circle cx="15" cy="15" r="13" fill="{theme["red"]}" stroke="{theme["paper"]}" '
                          f'stroke-width="2"/><g transform="translate(6.5 6.5) scale(.85)">'
                          + glyph.format(ink=theme['paper'], paper=theme['red']) + '</g>')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 {size} {size}">'
            f'{body}</svg>\n')


if __name__ == '__main__':
    for name, theme in THEMES.items():
        for kind in GLYPHS:
            for state in ('', 'unconfirmed', 'planned', 'outdated'):
                file = '-'.join(filter(None, ('volt-traffic', kind, state)))
                (STYLES / name / 'symbols' / f'{file}.svg').write_text(icon(kind, state, theme))
