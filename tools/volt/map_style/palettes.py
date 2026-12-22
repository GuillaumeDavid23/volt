#!/usr/bin/env python3
"""Applies one of the Alpha 6 map palettes to the MapCSS colours.

Usage: palettes.py <clarte|graphite|nature> [styles directory]

Only the colours change. Run tools/unix/generate_drules.sh afterwards. The outdoors style imports the default colours, so
it changes too.
"""
import re
import sys
from pathlib import Path

# Names used by both themes; the vehicle style spells a few of them differently (see ALIASES).
KEYS_GREEN = ('green0', 'green1', 'green1b', 'green2', 'green3', 'green4', 'green5', 'forest', 'green6')


def greens(*colors):
    return dict(zip(KEYS_GREEN, colors))


PALETTES = {
    # Balanced: neutral paper, white streets, apricot main roads. Night: midnight blue and slate roads.
    'clarte': {
        'light': {
            'background': '#ECEDEE', 'water': '#8CCBEF', 'water_bad': '#A8CAD8', 'water_intermittent': '#C3E1F2',
            'river': '#58B0E2', 'wetland': '#CDE5DE', 'beach': '#F3E6C4', 'barerock': '#DCDCDB',
            **greens('#E3F0DC', '#D5EACB', '#D0E7C6', '#C7E3BC', '#BADCAF', '#B0D6A6', '#99C894', '#ABD3A0', '#6FA36B'),
            'leisure': '#E2EFDB', 'industrial': '#E8E8EA', 'sport': '#C9E6BF', 'parking': '#E9EAEC',
            'parking_l': '#EDEEEF', 'farmland': '#E7EEE0', 'farmyard': '#ECE9DD',
            'building0': '#DDDCDB', 'building1': '#D5D4D4', 'building_border0': '#C2C1C2',
            'building_border1': '#BAB9BB',
            'trunk0': '#F2A65E', 'trunk1': '#F4B072', 'primary0': '#F8CF8B', 'primary1': '#F9D597',
            'primary2': '#FADBA5', 'secondary0': '#FCEBC6', 'secondary1': '#FDEFD0', 'tertiary': '#FFFFFF',
            'residential': '#FFFFFF', 'unclassified': '#FFFFFF', 'casing_road': '#BDBDC2',
            'bridge_background': '#ECECEC', 'bridge_casing': '#97989F',
            'trunk_tunnel': '#F7D7B6', 'primary_tunnel': '#FAE5C2', 'secondary_tunnel': '#FBF3E3',
            'label_dark': '#22252B', 'label_medium': '#343840', 'label_light': '#4C515B',
            'label_halo_medium': '#FBFBFA', 'label_halo_light': '#FFFFFF', 'city_label': '#22252B',
            'poi_label': '#4F545E', 'water_label': '#1F7DB0', 'park_label': '#2F7434',
        },
        'dark': {
            'background': '#152136', 'water': '#0D3F68', 'water_bad': '#17384F', 'water_intermittent': '#173650',
            'river': '#2E83BC', 'wetland': '#16323C', 'beach': '#2C3140', 'barerock': '#232E42',
            **greens('#17303A', '#17333A', '#17343A', '#18373B', '#183A3C', '#193D3D', '#194240', '#1B443E', '#3A7363'),
            'leisure': '#17303B', 'industrial': '#1B2740', 'sport': '#19393F', 'parking': '#1E2B45',
            'parking_l': '#223049', 'farmland': '#17263A', 'farmyard': '#1C2940',
            'building0': '#283855', 'building1': '#2E3F5E', 'building_border0': '#3C4F72',
            'building_border1': '#43577B',
            'trunk0': '#C79559', 'trunk1': '#BC8D57', 'primary0': '#A08A6A', 'primary1': '#988468',
            'primary2': '#907E66', 'secondary0': '#7787A6', 'secondary1': '#72829F', 'tertiary': '#647492',
            'residential': '#53637F', 'unclassified': '#53637F', 'casing_road': '#0C1526',
            'bridge_background': '#152136', 'bridge_casing': '#6C7FA3',
            'trunk_tunnel': '#66543F', 'primary_tunnel': '#554E47', 'secondary_tunnel': '#3B4963',
            'label_dark': '#F1F5FC', 'label_medium': '#DDE5F2', 'label_light': '#B7C3D8',
            'label_halo_medium': '#0E1729', 'label_halo_light': '#0E1729', 'city_label': '#F1F5FC',
            'poi_label': '#B4C0D6', 'water_label': '#7CC0EE', 'park_label': '#86CDB1',
        },
    },
    # Inverted hierarchy: the bigger the road, the darker its slate, and the route is the only bright colour.
    'graphite': {
        'light': {
            'background': '#E9ECF0', 'water': '#A9C6DC', 'water_bad': '#B5C6D2', 'water_intermittent': '#CBDCE8',
            'river': '#7FA9C8', 'wetland': '#D3DFDF', 'beach': '#E6E3DA', 'barerock': '#D9DBDF',
            **greens('#E0E7E0', '#D6E0D7', '#D2DDD3', '#CBD8CD', '#C2D2C5', '#BACCBE', '#A8BFAE', '#B4C8B9', '#7C9A86'),
            'leisure': '#DFE6E0', 'industrial': '#E3E5EA', 'sport': '#CDDACF', 'parking': '#E3E6EB',
            'parking_l': '#E8EAEE', 'farmland': '#E8EBE6', 'farmyard': '#E5E6E4',
            'building0': '#D3D8E1', 'building1': '#CAD0DB', 'building_border0': '#B3BBC9',
            'building_border1': '#AAB3C2',
            'trunk0': '#66748C', 'trunk1': '#6E7C94', 'primary0': '#8D9AB0', 'primary1': '#95A1B6',
            'primary2': '#9DA9BC', 'secondary0': '#BAC3D1', 'secondary1': '#C0C8D5', 'tertiary': '#FFFFFF',
            'residential': '#FFFFFF', 'unclassified': '#FFFFFF', 'casing_road': '#D3D8E0',
            'bridge_background': '#E3E6EB', 'bridge_casing': '#7B8698',
            'trunk_tunnel': '#A9B2C1', 'primary_tunnel': '#BEC6D2', 'secondary_tunnel': '#D9DEE6',
            'label_dark': '#1B2230', 'label_medium': '#2E3747', 'label_light': '#475164',
            'label_halo_medium': '#F7F8FA', 'label_halo_light': '#FFFFFF', 'city_label': '#1B2230',
            'poi_label': '#4A5468', 'water_label': '#33668C', 'park_label': '#43664F',
        },
        'dark': {
            'background': '#1C2430', 'water': '#24405A', 'water_bad': '#283C4D', 'water_intermittent': '#27394A',
            'river': '#4A7FA8', 'wetland': '#22323A', 'beach': '#2D3440', 'barerock': '#29323F',
            **greens('#202D34', '#212F35', '#213036', '#223237', '#233538', '#243739', '#263C3C', '#283E3D', '#4B6E67'),
            'leisure': '#202D35', 'industrial': '#222B39', 'sport': '#243539', 'parking': '#252F3E',
            'parking_l': '#293343', 'farmland': '#1E2832', 'farmyard': '#232C39',
            'building0': '#303B4D', 'building1': '#364255', 'building_border0': '#465369',
            'building_border1': '#4D5B72',
            'trunk0': '#C3CFE2', 'trunk1': '#B9C5D9', 'primary0': '#A1AEC5', 'primary1': '#9AA7BE',
            'primary2': '#93A0B7', 'secondary0': '#7E8BA2', 'secondary1': '#79869D', 'tertiary': '#69768C',
            'residential': '#58657A', 'unclassified': '#58657A', 'casing_road': '#121923',
            'bridge_background': '#1C2430', 'bridge_casing': '#7788A3',
            'trunk_tunnel': '#5F6C82', 'primary_tunnel': '#505C70', 'secondary_tunnel': '#424E61',
            'label_dark': '#F4F7FB', 'label_medium': '#E0E6EF', 'label_light': '#BBC5D4',
            'label_halo_medium': '#131A24', 'label_halo_light': '#131A24', 'city_label': '#F4F7FB',
            'poi_label': '#B3BECF', 'water_label': '#93BFE0', 'park_label': '#94BFAE',
        },
    },
    # Lively: green countryside around pearl towns, coral motorways and yellow roads. Night: indigo and teal.
    'nature': {
        'light': {
            'background': '#E9EDEF', 'water': '#5FC0EA', 'water_bad': '#92C6D9', 'water_intermittent': '#AFDDF0',
            'river': '#2FA2DB', 'wetland': '#B9E2D6', 'beach': '#FBE3A6', 'barerock': '#D8DCDD',
            **greens('#D6F0CC', '#C2E8B5', '#BBE5AE', '#AEDFA1', '#9BD68F', '#8CCD83', '#6DBB73', '#80C77C', '#439A53'),
            'leisure': '#D3EECB', 'industrial': '#E6E4EE', 'sport': '#AEE3A6', 'parking': '#E4E8EC',
            'parking_l': '#E9ECEF', 'farmland': '#DAEECB', 'farmyard': '#EDE9CF',
            'building0': '#E9D3CB', 'building1': '#E2C8BF', 'building_border0': '#CDADA3',
            'building_border1': '#C4A297',
            'trunk0': '#EE7B62', 'trunk1': '#F08A73', 'primary0': '#FFC83D', 'primary1': '#FFCF55',
            'primary2': '#FFD66E', 'secondary0': '#FFE99F', 'secondary1': '#FFEDAF', 'tertiary': '#FFFFFF',
            'residential': '#FFFFFF', 'unclassified': '#FFFFFF', 'casing_road': '#A9B4BE',
            'bridge_background': '#EBEEF0', 'bridge_casing': '#83909C',
            'trunk_tunnel': '#F8C4B9', 'primary_tunnel': '#FFE5A6', 'secondary_tunnel': '#FFF5D3',
            'label_dark': '#14232B', 'label_medium': '#28383F', 'label_light': '#42535B',
            'label_halo_medium': '#FAFCFC', 'label_halo_light': '#FFFFFF', 'city_label': '#14232B',
            'poi_label': '#455660', 'water_label': '#0B6FA4', 'park_label': '#1A7236',
        },
        'dark': {
            'background': '#1A1D3A', 'water': '#0B4A78', 'water_bad': '#163F5C', 'water_intermittent': '#183C5C',
            'river': '#1F93D1', 'wetland': '#143A48', 'beach': '#38344A', 'barerock': '#282B48',
            **greens('#163740', '#153B42', '#153D42', '#154143', '#144544', '#144945', '#135148', '#165247', '#2F8C72'),
            'leisure': '#173841', 'industrial': '#22254A', 'sport': '#154545', 'parking': '#252950',
            'parking_l': '#292D55', 'farmland': '#1A2A3E', 'farmyard': '#242642',
            'building0': '#343763', 'building1': '#3B3F6E', 'building_border0': '#4C5186',
            'building_border1': '#545A90',
            'trunk0': '#E0796A', 'trunk1': '#D27264', 'primary0': '#C6A04C', 'primary1': '#BC994B',
            'primary2': '#B2924C', 'secondary0': '#8D8CB8', 'secondary1': '#8786B0', 'tertiary': '#7374A3',
            'residential': '#5F618F', 'unclassified': '#5F618F', 'casing_road': '#0F1128',
            'bridge_background': '#1A1D3A', 'bridge_casing': '#7F82B8',
            'trunk_tunnel': '#75474F', 'primary_tunnel': '#645640', 'secondary_tunnel': '#45476E',
            'label_dark': '#F4F4FF', 'label_medium': '#E2E3F6', 'label_light': '#BFC1DE',
            'label_halo_medium': '#111330', 'label_halo_light': '#111330', 'city_label': '#F4F4FF',
            'poi_label': '#BBBDDB', 'water_label': '#6CC6F5', 'park_label': '#74D6AE',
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
