#!/usr/bin/env python3
"""Car entrances of a place deduced from the OSM road topology (derived from OSM: places-osm layer, ODbL).

  topo_entrances.py --places places.tsv --context ctx.pkl --out topo.tsv
  topo_entrances.py ... --entrances corpus_entrances.tsv   (also scores against a survey)

For each place (id, lat, lon):
  1. customer parkings: every amenity=parking open to the public within 60 m of the pin (a parking may serve
     several places, a place may have several parkings);
  2. internal network: the service roads (parking aisles, driveways, plain service roads) with a segment inside one
     of these parkings, extended along connected service roads up to 200 m from the pin;
  3. entrances: every node where the internal network meets a street (any other car highway open to the public,
     motorways and trunks excluded), with the direction allowed from the street (in, out, both) from oneway tags,
     and the restrictions met on the internal road within 25 m of that node (barrier, private or delivery access).
Several legitimate entrances are kept. Places without a customer parking get none (street-front: the pin).

Output, one line per entrance: id, lat, lon, dir, restriction, parking ids, internal road ids, distance to pin."""

import argparse
import collections
import csv
import math
import os
import pickle
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import FAST, GATE_BARRIERS, WEAK_ROADS, Checker, dist, inside, no_access, xy  # noqa: E402

KX = xy(0, 1)[0]
INTERNAL = {"service"}
REACH_M = 200.0
RESTRICT_M = 25.0


def to_ll(p):
    return p[1] / 111320.0, p[0] / KX


def car_road(t):
    return t.get("highway") not in FAST and t.get("highway") not in WEAK_ROADS and t.get("highway") is not None


def entrances(chk, pin):
    P = xy(*pin)
    parks = chk.place(pin)["parkings"]
    if not parks:
        return []
    rings = [pk["xy"] if pk["xy"][0] == pk["xy"][-1] else pk["xy"] + [pk["xy"][0]] for pk in parks]
    near = {}
    for i, _ in chk.roads.around(P, REACH_M + 50):
        near[i] = chk.roads.items[i]
    by_node = collections.defaultdict(list)
    for i, r in near.items():
        for k, n in enumerate(r.get("nodes") or ()):
            by_node[n].append((i, k))

    def internal(r):
        return r["tags"].get("highway") in INTERNAL

    seeds = set()
    for i, r in near.items():
        if not internal(r):
            continue
        for k in range(len(r["xy"]) - 1):
            m = ((r["xy"][k][0] + r["xy"][k + 1][0]) / 2, (r["xy"][k][1] + r["xy"][k + 1][1]) / 2)
            if any(len(rg) > 3 and inside(rg, m) for rg in rings):
                seeds.add(i)
                break
    comp, todo = set(seeds), list(seeds)
    while todo:
        i = todo.pop()
        r = near[i]
        for k, n in enumerate(r.get("nodes") or ()):
            if math.hypot(r["xy"][k][0] - P[0], r["xy"][k][1] - P[1]) > REACH_M:
                continue
            for j, _ in by_node[n]:
                if j not in comp and internal(near[j]):
                    comp.add(j)
                    todo.append(j)
    out = {}
    for i in comp:
        r = near[i]
        for k, n in enumerate(r.get("nodes") or ()):
            streets = [near[j] for j, _ in by_node[n] if j not in comp and not internal(near[j])
                       and car_road(near[j]["tags"]) and not no_access(near[j]["tags"])]
            if not streets or n in out:
                continue
            node = r["xy"][k]
            # Direction allowed from the street: along the internal way away from this node.
            ow = r["tags"].get("oneway")
            nk = len(r["nodes"]) - 1
            if ow in ("yes", "1", "-1"):
                forward_in = (k == 0) == (ow != "-1")
                d = "in" if forward_in else "out"
                if 0 < k < nk:
                    d = "both"  # node inside the way: one side enters, the other leaves
            else:
                d = "both"
            restr = set()
            if no_access(r["tags"]):
                restr.add(r["tags"].get("access") or r["tags"].get("motor_vehicle") or "no_access")
            for b in chk.barriers_near(node, RESTRICT_M):
                if b["tags"].get("barrier") in GATE_BARRIERS and \
                        math.hypot(b["xy"][0] - node[0], b["xy"][1] - node[1]) <= RESTRICT_M:
                    open_ = b["tags"].get("access") in ("yes", "customers", "permissive", "destination")
                    restr.add("open_gate" if open_ else "barrier_" + b["tags"]["barrier"])
            out[n] = {"xy": node, "dir": d, "restriction": ",".join(sorted(restr)),
                      "parkings": ",".join(f"w{pk['id']}" for pk in parks),
                      "roads": ",".join(sorted({f"w{r['id']}"} | {f"w{s['id']}" for s in streets})),
                      "pin_m": math.hypot(node[0] - P[0], node[1] - P[1])}
    return sorted(out.values(), key=lambda e: e["pin_m"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--places", required=True, help="TSV id, lat, lon")
    ap.add_argument("--context", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--entrances", help="surveyed entrances: precision and recall at 30 m")
    a = ap.parse_args()
    chk = Checker(pickle.load(open(a.context, "rb")))
    res = {}
    with open(a.out, "w") as f:
        f.write("id\trank\tlat\tlon\tdir\trestriction\tparkings\troads\tpin_m\n")
        for r in csv.DictReader(open(a.places), delimiter="\t"):
            E = entrances(chk, (float(r["lat"]), float(r["lon"])))
            res[r["id"]] = E
            for k, e in enumerate(E):
                lat, lon = to_ll(e["xy"])
                f.write(f"{r['id']}\t{k + 1}\t{lat:.7f}\t{lon:.7f}\t{e['dir']}\t{e['restriction']}\t{e['parkings']}\t"
                        f"{e['roads']}\t{e['pin_m']:.0f}\n")
    print(sum(bool(E) for E in res.values()), "of", len(res), "places with entrances,",
          sum(len(E) for E in res.values()), "entrances")
    if not a.entrances:
        return
    sv = collections.defaultdict(list)
    for r in csv.DictReader(open(a.entrances), delimiter="\t"):
        if r["lat"]:
            sv[r["id"]].append((r["kind"], (float(r["lat"]), float(r["lon"]))))
    c = collections.Counter()
    for sid, E in res.items():
        cl = [p for k, p in sv.get(sid, []) if k in ("client", "client?")]
        if not cl:
            c["sites_without_client_access"] += 1
            c["entrances_on_sites_without_client_access"] += len(E)
            continue
        c["sites_client"] += 1
        c["sites_client_with_entrance"] += bool(E)
        for e in E:
            ll = to_ll(e["xy"])
            hit = min(dist(ll, p) for p in cl) <= 30
            ok = not e["restriction"] or e["restriction"] == "open_gate"
            c["entrances"] += 1
            c["entrances_hit"] += hit
            c["entrances_unrestricted"] += ok
            c["entrances_unrestricted_hit"] += ok and hit
        c["client_accesses"] += len(cl)
        c["client_accesses_found"] += sum(any(dist(to_ll(e["xy"]), p) <= 30 for e in E) for p in cl)
    print(dict(c))


if __name__ == "__main__":
    main()
