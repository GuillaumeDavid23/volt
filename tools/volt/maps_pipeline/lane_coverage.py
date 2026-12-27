#!/usr/bin/env python3
"""Share of road forks whose OpenStreetMap data allows each level of the junction view.

A fork is a node where one oneway road of the selection ends and two or more oneway roads start (an exit or a
split). For the branch that leaves (the link, or the branch that does not keep the road's ref), the levels of
libs/routing/volt_junction_view.cpp and android/libs/ev nav/junction/LaneSplit.kt:
  4 simple       no view: branches more than 55 degrees apart, roundabout, service road;
  3 shape        the view of the roads, no lane;
  2 counted      3, plus lanes on the way just before the fork (2b: also on both branches);
  1 complete     turn:lanes on the way just before the fork passes the LaneSplit rules and agrees with lanes.
Also counted, without inventing anything:
  1 derived      not 1, but lanes before = lanes of the branches (lane drop), or turn:lanes of a way up to
                 1 km before the fork passes LaneSplit;
  shared lane    lanes before + 1 = lanes of the branches: the lane next to the exit would serve both, an
                 assumption the view may not make;
  destination, destination:lanes, placement, change:lanes on the way before or on the branch.

Usage: lane_coverage.py <extract.pbf> --refs "A 1,A 16" [--bbox lon1,lat1,lon2,lat2 --name Lille] [--tsv out]
"""

import argparse
import collections
import math
import sys

import osmium

FAST = {'motorway', 'motorway_link', 'trunk', 'trunk_link'}
URBAN = FAST | {'primary', 'primary_link'}
MAX_ANGLE = 55.0
LEFT_ARROWS = {'slight_left', 'left', 'sharp_left', 'merge_to_right'}
RIGHT_ARROWS = {'slight_right', 'right', 'sharp_right', 'merge_to_left'}


def bearing(a, b):
    lat1, lat2 = math.radians(a[1]), math.radians(b[1])
    dlon = math.radians(b[0] - a[0])
    y = math.sin(dlon) * math.cos(lat2)
    x = math.cos(lat1) * math.sin(lat2) - math.sin(lat1) * math.cos(lat2) * math.cos(dlon)
    return math.degrees(math.atan2(y, x))


def dist(a, b):
    k = math.cos(math.radians((a[1] + b[1]) / 2))
    return 111195 * math.hypot(a[1] - b[1], (a[0] - b[0]) * k)


def point_at(coords, metres):
    """Point metres along coords (or the last one)."""
    done = 0.0
    for a, b in zip(coords, coords[1:]):
        d = dist(a, b)
        if done + d >= metres and d > 0:
            t = (metres - done) / d
            return (a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]))
        done += d
    return coords[-1]


def turn(b1, b2):
    """Signed angle from bearing b1 to b2, in (-180, 180]; positive to the right."""
    return (b2 - b1 + 180) % 360 - 180


def lanes_of(tags):
    try:
        n = int(tags.get('lanes', ''))
    except ValueError:
        return None
    return n if n > 0 else None


def lane_split(turn_lanes, side, branch_arrows):
    """LaneSplit.of on turn:lanes for the branch on side ('left'|'right') whose arrows are branch_arrows.
    Returns (route lanes, other lanes) or None."""
    lanes = [set(a for a in lane.split(';') if a and a != 'none') for lane in turn_lanes.split('|')]
    if not 2 <= len(lanes) <= 8:
        return None
    ordered = lanes if side == 'left' else lanes[::-1]
    taken_flags = [bool(lane & branch_arrows) for lane in ordered]
    k = 0
    while k < len(ordered) and taken_flags[k]:
        k += 1
    if k == 0 or sum(taken_flags) != k:
        return None
    ours = set().union(*ordered[:k]) & branch_arrows
    if any(lane & ours for lane in ordered[k:]):
        return None
    shared = sum(1 for lane in ordered[:k] if len(lane) > 1)
    if shared > 1 or (shared == 1 and len(ordered[k - 1]) == 1):
        return None
    other = len(ordered) - k + shared
    return (k, other) if other else None


class Roads(osmium.SimpleHandler):
    def __init__(self, classes):
        super().__init__()
        self.classes = classes
        self.ways = {}

    def way(self, w):
        h = w.tags.get('highway')
        if h not in self.classes:
            return
        oneway = w.tags.get('oneway')
        implied = h in ('motorway', 'motorway_link') or w.tags.get('junction') in ('roundabout', 'circular')
        if oneway == '-1' or (oneway != 'yes' and not implied):
            return  # forks of two-way roads have no lanes to split
        try:
            coords = [(n.lon, n.lat) for n in w.nodes]
            ids = [n.ref for n in w.nodes]
        except osmium.InvalidLocationError:
            return
        self.ways[w.id] = dict(tags=dict(w.tags), coords=coords, nodes=ids)


def refs_of(tags):
    return {r.strip() for r in tags.get('ref', '').split(';') if r.strip()}


def upstream_turn_lanes(roads, ending_at, way_id, limit=1000.0):
    """turn:lanes of the way way_id or of its single predecessors up to limit metres before the fork."""
    seen = 0.0
    wid = way_id
    for _ in range(10):
        w = roads.ways[wid]
        if 'turn:lanes' in w['tags']:
            return w['tags']['turn:lanes'], wid != way_id
        seen += sum(dist(a, b) for a, b in zip(w['coords'], w['coords'][1:]))
        prev = ending_at.get(w['nodes'][0], [])
        if seen > limit or len(prev) != 1:
            return None, False
        wid = prev[0]
    return None, False


def classify(roads, refs, bbox):
    starting, ending = collections.defaultdict(list), collections.defaultdict(list)
    for wid, w in roads.ways.items():
        starting[w['nodes'][0]].append(wid)
        ending[w['nodes'][-1]].append(wid)
    rows = []
    for node, ins in ending.items():
        outs = starting.get(node, [])
        if len(ins) != 1 or len(outs) < 2:
            continue
        inc = roads.ways[ins[0]]
        it = inc['tags']
        if refs and not (refs_of(it) & refs):
            continue
        p = inc['coords'][-1]
        if bbox and not (bbox[0] <= p[0] <= bbox[2] and bbox[1] <= p[1] <= bbox[3]):
            continue
        # The branch that leaves: a link, or the one that does not keep the road's ref.
        keep = [o for o in outs if refs_of(roads.ways[o]['tags']) & refs_of(it)
                and not roads.ways[o]['tags']['highway'].endswith('_link')]
        leaving = [o for o in outs if o not in keep] or outs[1:]
        exit_id = leaving[0]
        other_ids = [o for o in outs if o != exit_id]
        back = point_at(inc['coords'][::-1], 60)
        b_in = bearing(back, p)
        ang = {o: turn(b_in, bearing(p, point_at(roads.ways[o]["coords"], 60))) for o in outs}
        spread = max(ang.values()) - min(ang.values())
        side = 'right' if ang[exit_id] >= max(ang[o] for o in other_ids) else 'left'
        row = dict(node=node, lon=p[0], lat=p[1], ref=it.get('ref', ''), branches=len(outs),
                   exit_ref=roads.ways[exit_id]['tags'].get('ref', ''), side=side, spread=round(spread))
        simple = (spread > MAX_ANGLE or len(outs) > 2 or it.get('junction') in ('roundabout', 'circular')
                  or any(roads.ways[o]['tags'].get('highway') == 'service' for o in outs))
        n_in = lanes_of(it)
        n_out = [lanes_of(roads.ways[o]['tags']) for o in outs]
        level = '4' if simple else '3'
        if level == '3' and n_in:
            level = '2b' if all(n_out) else '2'
        tl = it.get('turn:lanes')
        arrows = RIGHT_ARROWS if side == 'right' else LEFT_ARROWS
        split = lane_split(tl, side, arrows) if tl else None
        if level in ('2', '2b', '3') and split and (n_in is None or n_in == len(tl.split('|'))):
            level = '1'
        derived = False
        if level in ('2', '2b'):
            # Lanes of the branches account for the lanes before: the split is the map's, not a guess.
            n_exit = lanes_of(roads.ways[exit_id]['tags'])
            n_other = sum(n_out) - n_exit if all(n_out) else None
            up, far = upstream_turn_lanes(roads, ending, ins[0])
            if n_exit and n_other and n_exit + n_other == n_in:
                derived = 'lane drop'  # the exit lanes end the road: nothing assumed
            elif up and far and lane_split(up, side, arrows):
                derived = 'turn:lanes upstream'
            elif n_exit and n_other and n_exit + n_other == n_in + 1:
                derived = 'shared lane'  # assumes the lane next to the exit serves both
        row.update(level=level, derived=derived,
                   destination=any(k.startswith('destination') and 'lanes' not in k
                                   for k in list(it) + list(roads.ways[exit_id]['tags'])),
                   destination_lanes=any('destination' in k and 'lanes' in k for k in it),
                   placement=any(k.startswith('placement') for k in list(it) + list(roads.ways[exit_id]['tags'])),
                   change_lanes=any(k.startswith('change:lanes') for k in it))
        rows.append(row)
    return rows


def summary(name, rows):
    n = len(rows)
    c = collections.Counter(r['level'] for r in rows)
    pct = lambda k: 100.0 * k / n if n else 0.0  # noqa: E731
    l1 = c['1']
    l2 = c['2'] + c['2b'] + l1
    l3 = c['3'] + l2
    der = sum(1 for r in rows if r['derived'] in ('lane drop', 'turn:lanes upstream'))
    shared = sum(1 for r in rows if r['derived'] == 'shared lane')
    return (f"{name}\t{n}\t{pct(l1):.0f}\t{pct(l1 + der):.0f}\t{pct(l1 + der + shared):.0f}\t{pct(l2):.0f}\t{pct(c['2b']):.0f}\t{pct(l3):.0f}\t"
            f"{pct(c['4']):.0f}\t{pct(sum(r['destination'] for r in rows)):.0f}\t"
            f"{pct(sum(r['destination_lanes'] for r in rows)):.0f}\t{pct(sum(r['placement'] for r in rows)):.0f}\t"
            f"{pct(sum(r['change_lanes'] for r in rows)):.0f}")


HEADER = ("zone\tforks\tlevel 1 %\tlevel 1 or derived %\t+ shared lane assumed %\tlevel 2 or better %\tlanes on both branches (2b) %\t"
          "level 3 or better %\tlevel 4 %\tdestination %\tdestination:lanes %\tplacement %\tchange:lanes %")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('extract')
    ap.add_argument('--zone', action='append', default=[],
                    help='name:refs (A 1;A 16) or name:@lon1,lat1,lon2,lat2 for every fast road in a box')
    ap.add_argument('--tsv', help='every fork, one per line')
    a = ap.parse_args(argv)
    roads = Roads(URBAN)
    roads.apply_file(a.extract, locations=True, idx='flex_mem')
    print(HEADER)
    all_rows = []
    for z in a.zone:
        name, spec = z.split(':', 1)
        if spec.startswith('@'):
            bbox = [float(v) for v in spec[1:].split(',')]
            rows = classify(roads, set(), bbox)
        else:
            rows = classify(roads, {r.strip() for r in spec.split(';')}, None)
        print(summary(name, rows))
        all_rows += [dict(r, zone=name) for r in rows]
    if a.tsv:
        keys = ['zone', 'node', 'lon', 'lat', 'ref', 'exit_ref', 'branches', 'side', 'spread', 'level', 'derived',
                'destination', 'destination_lanes', 'placement', 'change_lanes']
        with open(a.tsv, 'w') as f:
            f.write('\t'.join(keys) + '\n')
            for r in all_rows:
                f.write('\t'.join(str(r[k]) for k in keys) + '\n')
    return 0


if __name__ == '__main__':
    sys.exit(main())
