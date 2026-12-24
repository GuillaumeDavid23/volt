#!/usr/bin/env python3
"""Writes the colours of signals.json to the MapCSS styles, or checks them with --check.

The check also fails when the roads of a theme look like a road event: the same colour must not say « motorway » and
« closed road ».
"""
import colorsys
import json
import re
import sys
from pathlib import Path

from palettes import PALETTES

ROOT = Path(__file__).resolve().parents[3]
SIGNALS = json.loads((Path(__file__).parent / 'signals.json').read_text())

# Signal: constants of the engine.
CONSTANTS = {
    'route': ['Route'],
    'route_outline': ['RouteOutline'],
    'route_alternative': ['RouteAlternative'],
    'traffic_blocked': ['TrafficG0', 'RouteTrafficG0'],
    'traffic_slow': ['TrafficG1', 'TrafficG2', 'RouteTrafficG1', 'RouteTrafficG2'],
    'energy_near_reserve': ['RouteEnergyNearReserve'],
    'energy_below_reserve': ['RouteEnergyBelowReserve'],
}
# Degrees on the colour wheel between a road and the red or the violet of the events. Greyish roads are safe.
MIN_HUE_DISTANCE = 25
MIN_SATURATION = .25


def hue_saturation(color):
    h, _, s = colorsys.rgb_to_hls(*(int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)))
    return h * 360, s


def styles(check):
    errors = []
    for night, theme in enumerate(('light', 'dark')):
        for style in ('default', 'vehicle', 'outdoors'):
            path = ROOT / 'data' / 'styles' / style / theme / 'style.mapcss'
            old = new = path.read_text()
            for signal, names in CONSTANTS.items():
                for name in names:
                    new, count = re.subn(rf'(?m)^(\s*{name}-color:\s*)#[0-9A-Fa-f]{{6}}',
                                         lambda m: m.group(1) + SIGNALS[signal][night], new)
                    if count != 1:
                        errors.append(f'{path}: {name} is defined {count} times')
            if new != old:
                if check:
                    errors.append(f'{path}: the signals differ from signals.json')
                else:
                    path.write_text(new)
    return errors


def roads():
    errors = []
    for palette, themes in PALETTES.items():
        for night, theme in enumerate(('light', 'dark')):
            for name, color in themes[theme].items():
                if not name.startswith(('trunk', 'primary', 'secondary', 'tertiary', 'residential')):
                    continue
                hue, saturation = hue_saturation(color)
                if saturation < MIN_SATURATION:
                    continue
                for signal in ('event_confirmed', 'event_planned', 'traffic_blocked'):
                    distance = abs(hue - hue_saturation(SIGNALS[signal][night])[0])
                    if min(distance, 360 - distance) < MIN_HUE_DISTANCE:
                        errors.append(f'{palette}/{theme}: {name} {color} looks like {signal}')
    return errors


if __name__ == '__main__':
    problems = styles('--check' in sys.argv) + roads()
    if problems:
        sys.exit('\n'.join(problems))
    print('The signals are the same everywhere and differ from the roads of all the themes')
