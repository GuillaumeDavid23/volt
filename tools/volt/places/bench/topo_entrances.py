"""Prototype: deduce car entrances of a car park from the OSM road topology (study « destinations automobiles »).

For the car parks around a place: take the service ways inside or touching the car park, grow their connected
component through shared nodes (service ways only, at most MAX_M from the car park), and return every node where
that component meets a public road (not service). One entrance per junction, with the direction allowed by
oneway tags (in / out / both) and the access tags met on the way. Several legitimate entrances are kept.
OSM-derived: anything produced from this belongs to the ODbL layer. Measurement only, nothing is written to a pack.
"""
from __future__ import annotations

import math
from collections import defaultdict

from voltplaces import access as A

BAD_ACCESS = {"no", "private", "delivery", "agricultural", "forestry", "emergency"}
BAD_SERVICE = {"emergency_access", "drive-through"}
MAX_M = 250


def _key(pt):
    return (round(pt[0], 7), round(pt[1], 7))


class Topo:
    def __init__(self, idx: A.Index, roads: list[dict]):
        # All roads, parking aisles and private ways included (the access Index keeps public roads only).
        self.idx = idx
        self.roads = roads
        self.node_ways = defaultdict(list)
        self.seg = defaultdict(list)
        for ri, r in enumerate(roads):
            pts = r["pts"]
            for k, pt in enumerate(pts):
                self.node_ways[_key(pt)].append((ri, k))
            for k in range(len(pts) - 1):
                (la1, lo1), (la2, lo2) = pts[k], pts[k + 1]
                for cy in range(int(min(la1, la2) / A.CELL), int(max(la1, la2) / A.CELL) + 1):
                    for cx in range(int(min(lo1, lo2) / A.CELL), int(max(lo1, lo2) / A.CELL) + 1):
                        self.seg[(cy, cx)].append((ri, k))

    def _service_ok(self, r):
        return r["hw"] == "service" and (r.get("service") or "") not in BAD_SERVICE

    def entrances(self, pk_index: int) -> list[dict]:
        idx = self.idx
        pk = idx.parkings[pk_index]
        poly = idx.poly(pk_index)
        lat0 = pk["lat"]
        c0 = A._xy(lat0, pk["lat"], pk["lon"])
        seeds = set()
        cells = {(int(a / A.CELL), int(b / A.CELL)) for a, b in pk["pts"]}
        for (cy, cx) in list(cells):
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    for ri, k in self.seg.get((cy + dy, cx + dx), []):
                        r = self.roads[ri]
                        if not self._service_ok(r):
                            continue
                        p = A._xy(lat0, *r["pts"][k])
                        q = A._xy(lat0, *r["pts"][k + 1])
                        inside = len(poly) >= 4 and (A._inside(p, poly) or A._inside(q, poly))
                        near = len(poly) > 1 and min(A._proj(p, poly[j], poly[j + 1])[0]
                                                     for j in range(len(poly) - 1)) < 8
                        if inside or near:
                            seeds.add(ri)
        comp, todo = set(seeds), list(seeds)
        out = {}
        while todo:
            ri = todo.pop()
            r = self.roads[ri]
            restricted = (r.get("access") or "") in BAD_ACCESS or (r.get("motor") or "") == "no"
            for k, pt in enumerate(r["pts"]):
                xy = A._xy(lat0, *pt)
                if math.hypot(xy[0] - c0[0], xy[1] - c0[1]) > MAX_M:
                    continue
                for rj, kj in self.node_ways[_key(pt)]:
                    if rj == ri:
                        continue
                    o = self.roads[rj]
                    if self._service_ok(o):
                        if rj not in comp:
                            comp.add(rj)
                            todo.append(rj)
                    elif idx._public(o):
                        ow = r.get("oneway") or ""
                        if ow in ("yes", "1"):
                            dirn = "sortie" if k == len(r["pts"]) - 1 else "entree" if k == 0 else "les_deux"
                        elif ow == "-1":
                            dirn = "entree" if k == len(r["pts"]) - 1 else "sortie" if k == 0 else "les_deux"
                        else:
                            dirn = "les_deux"
                        key = _key(pt)
                        prev = out.get(key)
                        if prev is None or (prev["restricted"] and not restricted):
                            out[key] = dict(lat=pt[0], lon=pt[1], dir=dirn, restricted=restricted,
                                            public_hw=o["hw"], service=r.get("service") or "", way=f"w{r['id']}",
                                            lot=f"w{pk['id']}")
        return list(out.values())
