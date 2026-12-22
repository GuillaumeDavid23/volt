#!/usr/bin/env python3
"""Applies one of the Alpha 6 map palettes to the MapCSS colours.

Usage: palettes.py <atelier|horizon|relief> [styles directory]

Only the colours change. Run tools/unix/generate_drules.sh afterwards. The outdoors style takes its labels and roads from the default one.
"""
import re
import sys
from pathlib import Path

# Names used by both themes; the vehicle style spells a few of them differently (see ALIASES).
KEYS_GREEN = ('green0', 'green1', 'green1b', 'green2', 'green3', 'green4', 'green5', 'forest', 'green6')


def greens(*colors):
    return dict(zip(KEYS_GREEN, colors))


PALETTES = {
    # Warm paper, amber roads: the blue route is the only blue line of the map.
    'atelier': {
        'light': {
            'background': '#F6F2EA', 'water': '#8FCDEB', 'water_bad': '#A9CBD6', 'water_intermittent': '#C5E2EF',
            'river': '#5FB5DD', 'wetland': '#CFE3DA', 'beach': '#F3DFAE', 'barerock': '#DEDAD2',
            **greens('#E4EDD3', '#D9E8C4', '#D5E6BE', '#CEE3B4', '#C4DDA7', '#BBD89C', '#A9CD94', '#B7D696', '#7FA56E'),
            'leisure': '#E3EBD6', 'industrial': '#EAE5DF', 'sport': '#CFE6BC', 'parking': '#ECE7DE',
            'parking_l': '#EFEBE3', 'farmland': '#EFE9CE', 'farmyard': '#EFE5D0',
            'building0': '#E6DACA', 'building1': '#E0D2BF', 'building_border0': '#CDBBA3',
            'building_border1': '#C6B399',
            'trunk0': '#EFA550', 'trunk1': '#F1AE60', 'primary0': '#F7C868', 'primary1': '#F8CE77',
            'primary2': '#F9D486', 'secondary0': '#FADE9B', 'secondary1': '#FBE3AA', 'tertiary': '#FFFDF7',
            'residential': '#FFFFFF', 'unclassified': '#FFFFFF', 'casing_road': '#CDB995',
            'bridge_background': '#EFE9DD', 'bridge_casing': '#A8967A',
            'trunk_tunnel': '#F6D9AF', 'primary_tunnel': '#FAE6BF', 'secondary_tunnel': '#FBF3DC',
            'label_dark': '#2B2620', 'label_medium': '#3D362D', 'label_light': '#544B3F',
            'label_halo_medium': '#FBF8F2', 'label_halo_light': '#FFFFFF', 'city_label': '#2E2820',
            'poi_label': '#5A5044', 'water_label': '#2F86AE', 'park_label': '#3F7A2C',
        },
        'dark': {
            'background': '#171A21', 'water': '#123A54', 'water_bad': '#15323F', 'water_intermittent': '#173040',
            'river': '#2F7FA8', 'wetland': '#152A2A', 'beach': '#2B2820', 'barerock': '#22242A',
            **greens('#1A231E', '#1B2720', '#1B2821', '#1C2B21', '#1D2F23', '#1E3224', '#1B3526', '#203926', '#3A5C3E'),
            'leisure': '#1B2420', 'industrial': '#1E2128', 'sport': '#1C2C22', 'parking': '#20242C',
            'parking_l': '#232730', 'farmland': '#1D1F1E', 'farmyard': '#22211E',
            'building0': '#2A2E38', 'building1': '#2F343F', 'building_border0': '#3B414E',
            'building_border1': '#424957',
            'trunk0': '#B98A4C', 'trunk1': '#AF834A', 'primary0': '#8F7650', 'primary1': '#89724F',
            'primary2': '#836E4E', 'secondary0': '#6A655C', 'secondary1': '#66625A', 'tertiary': '#575963',
            'residential': '#4C505B', 'unclassified': '#494D58', 'casing_road': '#0F1116',
            'bridge_background': '#171A21', 'bridge_casing': '#5B5648',
            'trunk_tunnel': '#5C4A33', 'primary_tunnel': '#4B4234', 'secondary_tunnel': '#3A3A3B',
            'label_dark': '#F3EFE8', 'label_medium': '#E2DDD4', 'label_light': '#BDB8AF',
            'label_halo_medium': '#111318', 'label_halo_light': '#111318', 'city_label': '#F3EFE8',
            'poi_label': '#B7B2A9', 'water_label': '#7DB9DA', 'park_label': '#8FBF8B',
        },
    },
    # Close to Alpha 5: cool grey, slate roads, livelier green and water.
    'horizon': {
        'light': {
            'background': '#EFF2F7', 'water': '#94CBF2', 'water_intermittent': '#C6E3F7', 'river': '#58ABDF',
            **greens('#DDEEDD', '#D0E9D0', '#CBE6CB', '#C2E2C3', '#B7DCB9', '#ADD6B0', '#9CCBA3', '#A8D4A8', '#6FA37B'),
            'farmland': '#EBF0E4', 'building0': '#DADFEA', 'building1': '#D3D9E6', 'building_border0': '#BCC5D6',
            'building_border1': '#B5BFD1',
            'trunk0': '#A9B0D6', 'trunk1': '#B1B8DB', 'primary0': '#C4CAE4', 'primary1': '#CACFE7',
            'primary2': '#D0D5EA', 'secondary0': '#E3E6F3', 'secondary1': '#E7EAF5', 'casing_road': '#A3ABC9',
        },
        'dark': {
            'background': '#111A2B', 'water': '#143F66', 'river': '#3B8AC2',
            **greens('#14261F', '#152A21', '#162C22', '#172F24', '#183326', '#193728', '#173C2C', '#1B402D', '#33634A'),
            'building0': '#1F2B42', 'building1': '#24314A', 'building_border0': '#31415F',
        },
    },
    # Topographic: strong forests, hay fields, coral motorways.
    'relief': {
        'light': {
            'background': '#F1F1E7', 'water': '#74C2E3', 'water_intermittent': '#BBE0EE', 'river': '#3FA3CF',
            **greens('#DCEBC4', '#CDE4AE', '#C8E1A8', '#BEDC9A', '#B0D48A', '#A3CC7D', '#83BB78', '#97C872', '#5E9150'),
            'farmland': '#EEEAC6', 'farmyard': '#EADDBB', 'beach': '#F2DB9C', 'industrial': '#E5E1DA',
            'building0': '#E2D5C3', 'building1': '#DBCCB7', 'building_border0': '#C1AE95',
            'building_border1': '#B9A58B',
            'trunk0': '#EC9468', 'trunk1': '#EE9F77', 'primary0': '#F6C46F', 'primary1': '#F7CB7E',
            'primary2': '#F8D28D', 'secondary0': '#FBEDB2', 'secondary1': '#FCF0BD', 'casing_road': '#BFA987',
            'label_dark': '#262A1E', 'label_medium': '#373C2D', 'label_light': '#4E5442', 'poi_label': '#525744',
            'city_label': '#262A1E', 'park_label': '#2F6B22', 'water_label': '#1F7298',
        },
        'dark': {
            'background': '#161C1C', 'water': '#0F3D50', 'river': '#2C84A3',
            **greens('#1A281E', '#1B2D1F', '#1C2F20', '#1D3321', '#1E3823', '#1F3C24', '#1B4429', '#224626', '#40683B'),
            'farmland': '#1F231B', 'building0': '#2B302F', 'building1': '#313736', 'building_border0': '#404847',
            'trunk0': '#B5714E', 'trunk1': '#AB6D4D', 'primary0': '#8E7546', 'primary1': '#887046',
            'primary2': '#816C46', 'secondary0': '#66664F', 'secondary1': '#62624E', 'tertiary': '#53595A',
            'residential': '#494F50', 'unclassified': '#464C4D', 'casing_road': '#0E1212',
        },
    },
}

ALIASES = {
    'sport0': 'sport', 'sport1': 'sport', 'sport2': 'sport', 'park': 'green3', 'natpark': 'green2',
    'flowers': 'green3', 'building_label': 'poi_label',
}


def apply(palette, styles):
    for theme, colors in PALETTES[palette].items():
        for style in ('default', 'vehicle'):
            path = styles / style / theme / 'colors.mapcss'

            def recolor(match):
                name = match.group(2)
                color = colors.get(name) or colors.get(ALIASES.get(name))
                return f'{match.group(1)}{color}' if color else match.group(0)

            path.write_text(re.sub(r'(?m)^(@(\w+):\s*)#[0-9A-Fa-f]{6}', recolor, path.read_text()))


if __name__ == '__main__':
    if len(sys.argv) < 2 or sys.argv[1] not in PALETTES:
        sys.exit(__doc__)
    root = Path(__file__).resolve().parents[3] / 'data' / 'styles'
    apply(sys.argv[1], Path(sys.argv[2]) if len(sys.argv) > 2 else root)
