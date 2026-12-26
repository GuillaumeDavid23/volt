#!/usr/bin/env python3
"""Tests of field_check.py on a tiny extract, map container and .osm2ft written here."""

import os
import struct
import tempfile
import unittest

import field_check

try:
    import osmium
except ImportError:  # the container image has it (Dockerfile); a desktop may not
    osmium = None


def varuint(v):
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        out.append(b | (0x80 if v else 0))
        if not v:
            return bytes(out)


def zigzag(v):
    return varuint((v << 1) ^ (v >> 63))


def string(s):
    return varuint(len(s.encode())) + s.encode()


def volt_tags(features, nodes):
    """volt_tags version 1 with every value inline."""
    keys = sorted({k for t in features.values() for k in t} | {k for t in nodes.values() for k in t})
    index = {k: i for i, k in enumerate(keys)}
    b = bytearray([1]) + varuint(len(keys))
    for k in keys:
        b += string(k)
    b += varuint(0)

    def tags(t):
        out = bytearray(varuint(len(t)))
        for k, v in t.items():
            out += varuint(index[k]) + varuint(0) + string(v)
        return out

    b += varuint(len(features))
    prev = 0
    for fid in sorted(features):
        b += varuint(fid - prev) + tags(features[fid])
        prev = fid
    b += varuint(len(nodes))
    lat = lon = 0
    for (la, lo) in sorted(nodes):
        b += zigzag(la - lat) + zigzag(lo - lon) + tags(nodes[(la, lo)])
        lat, lon = la, lo
    return bytes(b)


def container(path, sections):
    payload = bytearray()
    table = bytearray(varuint(len(sections)))
    offset = 8
    for tag, data in sections.items():
        table += string(tag) + varuint(offset) + varuint(len(data))
        payload += data
        offset += len(data)
    with open(path, 'wb') as f:
        f.write(struct.pack('<Q', 8 + len(payload)) + payload + table)


def osm2ft(path, pairs):
    """pairs: (type, osm id, fid) written in the old 2-bit encoding the generator uses."""
    b = struct.pack('<IB', field_check.OSM2FT_MAGIC, 1) + varuint(len(pairs))
    for t, i, fid in pairs:
        main = ({'n': 1, 'w': 2, 'r': 3}[t] << 62) | i
        b += struct.pack('<QQII', main, 0, fid, 0)
    with open(path, 'wb') as f:
        f.write(b)


class DecodeTest(unittest.TestCase):
    def test_volt_tags_round_trip(self):
        b = volt_tags({3: {'surface': 'asphalt'}, 10: {'lanes': '2'}}, {(501234567, 21234567): {'highway': 'stop'}})
        features, nodes = field_check.decode_volt_tags(b)
        self.assertEqual(features, {3: {'surface': 'asphalt'}, 10: {'lanes': '2'}})
        self.assertEqual(nodes, {(501234567, 21234567): {'highway': 'stop'}})

    def test_osm_ids_both_encodings(self):
        self.assertEqual(field_check.osm_type_and_id((2 << 62) | 42), ('w', 42))
        self.assertEqual(field_check.osm_type_and_id((0x01 << 56) | 7), ('n', 7))


@unittest.skipIf(osmium is None, 'pyosmium not installed')
class CheckTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        d = self.tmp.name
        self.osm = os.path.join(d, 'region.osm')
        with open(self.osm, 'w') as f:
            f.write('''<?xml version="1.0"?><osm version="0.6">
<node id="1" lat="50.0" lon="2.0" version="1"><tag k="highway" v="stop"/></node>
<node id="2" lat="50.001" lon="2.001" version="1"><tag k="highway" v="traffic_signals"/></node>
<node id="3" lat="50.002" lon="2.002" version="1"><tag k="entrance" v="main"/></node>
<node id="4" lat="50.003" lon="2.003" version="1"><tag k="amenity" v="charging_station"/></node>
<way id="10" version="1"><nd ref="1"/><nd ref="2"/><tag k="highway" v="primary"/><tag k="surface" v="asphalt"/>
<tag k="maxspeed:conditional" v="30 @ (wet)"/></way>
<way id="11" version="1"><nd ref="2"/><nd ref="3"/><tag k="highway" v="residential"/><tag k="surface" v="paved"/></way>
<relation id="20" version="1"><member type="way" ref="10" role="from"/><member type="node" ref="2" role="via"/>
<member type="way" ref="11" role="to"/><tag k="type" v="restriction"/>
<tag k="restriction:conditional" v="no_left_turn @ (weight>12)"/></relation>
</osm>''')
        self.mwm = os.path.join(d, 'region.mwm')
        self.ft = self.mwm + '.osm2ft'
        osm2ft(self.ft, [('w', 10, 0), ('w', 11, 1), ('n', 3, 2), ('n', 4, 3)])

    def tearDown(self):
        self.tmp.cleanup()

    def fields(self, features, nodes):
        container(self.mwm, {'volt_tags': volt_tags(features, nodes)})
        return {f.name: (f.osm, f.kept) for f in field_check.check(self.osm, self.mwm, self.ft)}

    def test_complete_map_keeps_every_field(self):
        f = self.fields({0: {'surface': 'asphalt', 'maxspeed:conditional': '30 @ (wet)',
                             'restriction:r20': 'via=n2;to=w11'},
                         1: {'surface': 'paved'}},
                        {(500000000, 20000000): {'highway': 'stop'},
                         (500010000, 20010000): {'highway': 'traffic_signals'}})
        self.assertEqual(f['surface'], (2, 2))
        self.assertEqual(f['maxspeed:conditional'], (1, 1))
        self.assertEqual(f['restriction:conditional'], (1, 1))
        self.assertEqual(f['node highway=stop'], (1, 1))
        self.assertEqual(f['entrance'], (1, 1))
        self.assertEqual(f['amenity=charging_station'], (1, 1))
        self.assertEqual(f['car road'], (2, 2))

    def test_missing_tags_are_counted(self):
        f = self.fields({1: {'surface': 'paved'}}, {(500000000, 20000000): {'highway': 'give_way'}})
        self.assertEqual(f['surface'], (2, 1))
        self.assertEqual(f['maxspeed:conditional'], (1, 0))
        self.assertEqual(f['restriction:conditional'], (1, 0))
        self.assertEqual(f['node highway=stop'], (1, 0))
        self.assertEqual(f['node highway=traffic_signals'], (1, 0))

    def test_cli_fails_below_limit(self):
        container(self.mwm, {'volt_tags': volt_tags({}, {})})
        out = os.path.join(self.tmp.name, 'report.tsv')
        rc = field_check.main(['--osm', self.osm, '--mwm', self.mwm, '--min', '1', '--tolerance', '0',
                               '--out', out])
        self.assertEqual(rc, 1)
        with open(out) as f:
            self.assertIn('volt_tags\tsurface\t2\t0\t0.000\tFAIL', f.read())


if __name__ == '__main__':
    unittest.main()
