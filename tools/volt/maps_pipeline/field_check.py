#!/usr/bin/env python3
"""Compare the OSM fields of a region's extract with what its finished map keeps.

Reads the extract with pyosmium, independently of the generator, and checks each field:
- presence: the OSM object (entrance, rest area, parking, charger, speed camera, car road) has a feature
  in the map, through the region's .osm2ft;
- volt_tags: a car road of the map that carries the key in OSM carries it in the volt_tags section;
- road nodes: a signal, stop, crossing... of a car road of the map is in volt_tags, matched by position;
- speedcams: speed cameras are not features but entries of the speedcams section; only cameras with a car road of the
  map within the generator's 10 m search square are expected (it drops the others);
- relations: lane connectivity, destination signs and conditional turn restrictions are kept on their from way.

Usage: field_check.py --osm <region>.pbf --mwm <region>.mwm [--osm2ft <region>.mwm.osm2ft] [--out report.tsv]
The extract is the archived source clipped to the region (osmium extract -s complete_ways -p <region>.poly).
A field fails (exit code 1, FAIL in the report) when it has at least --min objects, keeps less than --limit of
them and misses more than --tolerance: a few objects are dropped on purpose (a camera off any road, an entrance
the classificator does not know).
"""

import argparse
import collections
import math
import struct
import sys

CAR_ROADS = {
    'motorway', 'motorway_link', 'trunk', 'trunk_link', 'primary', 'primary_link', 'secondary', 'secondary_link',
    'tertiary', 'tertiary_link', 'unclassified', 'residential', 'living_street', 'service', 'road', 'track'}

# Keys of car roads that volt_tags must keep (a subset of kWayKeys in generator/volt_tags_builder.cpp).
WAY_KEYS = [
    'lanes', 'turn:lanes', 'destination', 'destination:ref', 'junction:ref', 'placement', 'change:lanes',
    'width', 'maxwidth', 'surface', 'smoothness', 'tracktype', 'incline', 'lit', 'layer',
    'maxheight', 'maxweight', 'maxweightrating', 'maxlength', 'hgv',
    'maxspeed:conditional', 'maxspeed:hgv:conditional', 'zone:maxspeed', 'source:maxspeed',
    'access:conditional', 'motor_vehicle:conditional',
    'bus:lanes', 'psv:lanes', 'lanes:psv', 'lanes:bus', 'busway', 'busway:right', 'busway:left', 'busway:both',
    'bus', 'psv', 'oneway:bus', 'oneway:psv', 'priority', 'overtaking', 'shoulder']

ROAD_NODE_VALUES = {('highway', v) for v in
                    ('stop', 'give_way', 'traffic_signals', 'crossing', 'motorway_junction', 'mini_roundabout')}

# Families checked by presence of a feature for the OSM object.
PRESENCE = [
    ('entrance', lambda t: 'entrance' in t),
    ('highway=services', lambda t: t.get('highway') == 'services'),
    ('highway=rest_area', lambda t: t.get('highway') == 'rest_area'),
    ('amenity=parking', lambda t: t.get('amenity') == 'parking'),
    ('amenity=parking_entrance', lambda t: t.get('amenity') == 'parking_entrance'),
    ('amenity=charging_station', lambda t: t.get('amenity') == 'charging_station'),
]


def varuint(b, i):
    r = s = 0
    while True:
        c = b[i]
        i += 1
        r |= (c & 0x7F) << s
        s += 7
        if c < 0x80:
            return r, i


def varint(b, i):
    u, i = varuint(b, i)
    return (u >> 1) ^ -(u & 1), i


def string(b, i):
    n, i = varuint(b, i)
    return b[i:i + n].decode(), i + n


def mwm_section(path, tag):
    """Bytes of a FilesContainer section, None if the map has none."""
    with open(path, 'rb') as f:
        b = f.read()
    i = struct.unpack('<Q', b[:8])[0]
    n, i = varuint(b, i)
    for _ in range(n):
        t, i = string(b, i)
        off, i = varuint(b, i)
        size, i = varuint(b, i)
        if t == tag:
            return b[off:off + size]
    return None


def decode_volt_tags(b):
    """({fid: {key: value}}, {(lat_e7, lon_e7): {key: value}}) of a volt_tags section (version 1)."""
    if b[0] != 1:
        raise ValueError(f'volt_tags version {b[0]}')
    i = 1
    n, i = varuint(b, i)
    keys = []
    for _ in range(n):
        k, i = string(b, i)
        keys.append(k)
    n, i = varuint(b, i)
    values = []
    for _ in range(n):
        v, i = string(b, i)
        values.append(v)

    def tags(i):
        n, i = varuint(b, i)
        out = {}
        for _ in range(n):
            k, i = varuint(b, i)
            v, i = varuint(b, i)
            if v == 0:
                val, i = string(b, i)
            else:
                val = values[v - 1]
            out[keys[k]] = val
        return out, i

    features = {}
    n, i = varuint(b, i)
    fid = 0
    for _ in range(n):
        d, i = varuint(b, i)
        fid += d
        features[fid], i = tags(i)
    nodes = {}
    n, i = varuint(b, i)
    lat = lon = 0
    for _ in range(n):
        d, i = varint(b, i)
        lat += d
        d, i = varint(b, i)
        lon += d
        nodes[(lat, lon)], i = tags(i)
    return features, nodes


OSM2FT_MAGIC = 0xFFFFFFFF


def osm_type_and_id(v):
    """('n'|'w'|'r', serial) of a base::GeoObjectId, old (2 high bits) or new (high byte) encoding."""
    top = v >> 56
    if top in (0x01, 0x02, 0x03):
        return 'nwr'[top - 1], v & ((1 << 56) - 1)
    kind = (v >> 62) & 3
    if kind:
        return 'nwr'[kind - 1], v & ((1 << 62) - 1)
    return None, v


def read_osm2ft(path):
    """[(type, osm id, fid)] of a generator .osm2ft file (version 1: magic, version, vector of POD)."""
    with open(path, 'rb') as f:
        b = f.read()
    magic, version = struct.unpack('<IB', b[:5])
    if magic != OSM2FT_MAGIC or version != 1:
        raise ValueError(f'{path}: unsupported osm2ft header {magic:#x} v{version}')
    n, i = varuint(b, 5)
    out = []
    for k in range(n):
        main, _add, fid = struct.unpack_from('<QQI', b, i + 24 * k)
        t, osm = osm_type_and_id(main)
        if t:
            out.append((t, osm, fid))
    return out


class Field:
    def __init__(self, name, kind):
        self.name, self.kind, self.osm, self.kept = name, kind, 0, 0

    def add(self, kept):
        self.osm += 1
        self.kept += bool(kept)

    def ratio(self):
        return self.kept / self.osm if self.osm else 1.0


# The generator keeps a camera when the closest point of a road lies in a square of CAMERA_SEARCH_M around it (CamerasInfoCollector::
# kSearchCameraRadiusMeters, half side; the 20 m of kMaxDistFromCameraToClosestSegmentMeters never binds), so a
# camera whose road does not cross that square is not expected.
CAMERA_SEARCH_M = 10.0


def segment_in_square(lat, lon, a, b, half_m=CAMERA_SEARCH_M):
    """True if the point of segment a-b (lat, lon) closest to the camera lies in the square of half side half_m
    metres around it: FollowedPolyline::UpdateProjection keeps only a projection inside the search rect."""
    kx, ky = math.cos(math.radians(lat)) * 111320.0, 110540.0
    ax, ay = (a[1] - lon) * kx, (a[0] - lat) * ky
    dx, dy = (b[1] - a[1]) * kx, (b[0] - a[0]) * ky
    length = dx * dx + dy * dy
    t = 0.0 if length == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / length))
    return abs(ax + t * dx) <= half_m and abs(ay + t * dy) <= half_m


def check(osm_path, mwm_path, osm2ft_path):
    import osmium

    ids = read_osm2ft(osm2ft_path)
    present = {(t, i) for t, i, _ in ids}
    fid_to_way = {}
    for t, i, fid in ids:
        if t == 'w':
            fid_to_way[fid] = i
    b = mwm_section(mwm_path, 'volt_tags')
    features, nodes = decode_volt_tags(b) if b else ({}, {})
    way_keys = collections.defaultdict(set)
    for fid, tags in features.items():
        way = fid_to_way.get(fid)
        if way is not None:
            way_keys[way].update(tags)

    fields = {}
    cams = mwm_section(mwm_path, 'speedcams')
    cams_amount = struct.unpack('<II', cams[:8])[1] if cams and len(cams) >= 8 else 0
    cam_count = [0]

    def field(name, kind):
        if name not in fields:
            fields[name] = Field(name, kind)
        return fields[name]

    # Pass 1: the nodes of the map's car roads (nodes come before ways in the extract, hence two passes), and how far
    # whether each camera can find one of them (see CAMERA_SEARCH_M).
    road_nodes = set()
    cameras = {}

    class Cameras(osmium.SimpleHandler):
        def node(self, n):
            if n.tags.get('highway') == 'speed_camera':
                cameras[n.id] = [n.location.lat, n.location.lon, False]

    Cameras().apply_file(osm_path)
    grid = collections.defaultdict(list)
    for c in cameras.values():
        grid[(int(c[0] * 100), int(c[1] * 100))].append(c)

    class Ways(osmium.SimpleHandler):
        def way(self, w):
            if w.tags.get('highway') not in CAR_ROADS or ('w', w.id) not in present:
                return
            road_nodes.update(n.ref for n in w.nodes)
            if not cameras:
                return
            # A camera that is a node of the road is placed on it without the search (FindClosestSegmentInInnerWays).
            for n in w.nodes:
                if n.ref in cameras:
                    cameras[n.ref][2] = True
            pts = [(n.lat, n.lon) for n in w.nodes if n.location.valid()]
            for a, b in zip(pts, pts[1:]):
                for gx in {int(a[0] * 100), int(b[0] * 100)}:
                    for gy in {int(a[1] * 100), int(b[1] * 100)}:
                        for dx in (-1, 0, 1):
                            for dy in (-1, 0, 1):
                                for c in grid.get((gx + dx, gy + dy), ()):
                                    c[2] = c[2] or segment_in_square(c[0], c[1], a, b)

    Ways().apply_file(osm_path, locations=bool(cameras))

    class Fields(osmium.SimpleHandler):
        def presence(self, kind, obj):
            for name, match in PRESENCE:
                if match(obj.tags):
                    field(name, 'presence').add((kind, obj.id) in present)

        def node(self, n):
            self.presence('n', n)
            if n.tags.get('highway') == 'speed_camera' and cameras[n.id][2]:
                cam_count[0] += 1
            if n.id in road_nodes:
                for k, v in n.tags:
                    if (k, v) in ROAD_NODE_VALUES or (k == 'railway' and v == 'level_crossing'):
                        kept = nodes.get((n.location.y, n.location.x), {})
                        field(f'node {k}={v}', 'road node').add(kept.get(k) == v)

        def way(self, w):
            self.presence('w', w)
            highway = w.tags.get('highway')
            if highway in CAR_ROADS:
                field('car road', 'presence').add(('w', w.id) in present)
            if not highway or ('w', w.id) not in present:
                return
            kept = way_keys.get(w.id, set())
            for k in WAY_KEYS:
                if k in w.tags:
                    field(k, 'volt_tags').add(k in kept)

        def relation(self, r):
            self.presence('r', r)
            t = r.tags.get('type')
            conditional = t == 'restriction' and any(
                k.startswith('restriction:') and not k.startswith(('restriction:bicycle', 'restriction:foot'))
                for k, _ in r.tags)
            if t not in ('connectivity', 'destination_sign') and not conditional:
                return
            key = f'{t}:r{r.id}'
            froms = [m.ref for m in r.members if m.role == 'from' and m.type == 'w' and ('w', m.ref) in present]
            if froms:
                name = 'restriction:conditional' if conditional else t
                field(name, 'relation').add(any(key in way_keys.get(w, ()) for w in froms))

    Fields().apply_file(osm_path, locations=False)
    if cam_count[0]:
        f = field('highway=speed_camera', 'speedcams')
        f.osm, f.kept = cam_count[0], min(cams_amount, cam_count[0])
    return sorted(fields.values(), key=lambda f: (f.kind, f.name))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--osm', required=True, help='region extract (pbf, o5m)')
    ap.add_argument('--mwm', required=True)
    ap.add_argument('--osm2ft', help='default: <mwm>.osm2ft')
    ap.add_argument('--min', type=int, default=20, help='fields with fewer OSM objects are reported, not judged')
    ap.add_argument('--limit', type=float, default=0.95, help='least share of OSM objects a field must keep')
    ap.add_argument('--tolerance', type=int, default=2, help='missing objects always accepted')
    ap.add_argument('--out', help='write the report as TSV')
    a = ap.parse_args(argv)
    fields = check(a.osm, a.mwm, a.osm2ft or a.mwm + '.osm2ft')
    failed = [f for f in fields if f.osm >= a.min and f.ratio() < a.limit and f.osm - f.kept > a.tolerance]
    lines = ['kind\tfield\tosm\tkept\tratio\tstatus']
    lines += [f'{f.kind}\t{f.name}\t{f.osm}\t{f.kept}\t{f.ratio():.3f}\t{"FAIL" if f in failed else "ok"}'
              for f in fields]
    report = '\n'.join(lines) + '\n'
    if a.out:
        with open(a.out, 'w') as f:
            f.write(report)
    sys.stdout.write(report)
    for f in failed:
        print(f'ERROR {f.name}: {f.kept}/{f.osm} kept ({f.ratio():.1%} < {a.limit:.0%})', file=sys.stderr)
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
