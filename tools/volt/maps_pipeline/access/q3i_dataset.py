#!/usr/bin/env python3
"""q3i development dataset: one row per entrance deduced from the OSM road topology, with explainable features and
the surveyed truth (diagnostic, development corpora only; never run on a decision corpus before it is closed).

  q3i_dataset.py --set c6:VALIDATION/access_corpus6/corpus6:pins_pin.tsv:ctx.pkl [--set ...] --out q3i_dev.tsv

Each --set gives label:corpus prefix (expects <prefix>.tsv, <prefix>_entrances.tsv, <prefix>_verified.tsv):pins
(TSV id, lat, lon; empty = the corpus positions):OSM context (osm_context.py). Distances use a frame local to each
0.5 degree latitude band (campaign2.BandedChecker).

Truth (`ok`): the entrance lies within 30 m of a surveyed customer access (client or client?) of a valid site.
Only sites whose survey found a customer or street access are kept; `site` lets models group the entrances of one
site (they are not independent observations).

Features (all from OSM, so the model belongs to the places-osm layer, ODbL):
  dir_in        the entrance can be entered from the street (dir both or in);
  dir_out       exit only;
  restricted    barrier, private or delivery road within 25 m on the internal road (an open gate does not count);
  delivery      delivery or private access on the internal road;
  pin_m         straight-line distance from the pin;
  rank, n_ent   rank by distance and number of entrances of the place;
  n_parkings    customer parkings within 60 m of the pin;
  pin_in_parking  the pin lies inside one of these parkings;
  park_area     largest of these parkings (m2);
  street        class of the street met (residential, service, unclassified, tertiary, secondary, primary, other);
  cross_roads   public car roads crossed by the straight line pin-entrance (another block or a street to cross);
  cross_dual    one of them is a one-way major road (dual carriageway side);
  cross_linear  fences, walls, railways crossed by that line."""

import argparse
import csv
import os
import pickle
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import campaign2 as C  # noqa: E402
import topo_entrances as T  # noqa: E402

MAJOR = {"primary", "secondary", "tertiary", "primary_link", "secondary_link", "trunk", "trunk_link"}
STREETS = ("residential", "service", "unclassified", "tertiary", "secondary", "primary")


def read(p):
    return list(csv.DictReader(open(p), delimiter="\t"))


def area(ring):
    return abs(sum(ring[k][0] * ring[k + 1][1] - ring[k + 1][0] * ring[k][1] for k in range(len(ring) - 1))) / 2


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--set", action="append", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    cols = ["corpus", "site", "dept", "category", "stratum", "lat", "lon", "ok", "dir_in", "dir_out", "restricted",
            "delivery", "pin_m", "rank", "n_ent", "n_parkings", "pin_in_parking", "park_area", "street",
            "cross_roads", "cross_dual", "cross_linear"]
    out = open(a.out, "w")
    out.write("\t".join(cols) + "\n")
    for spec in a.set:
        label, prefix, pins_path, ctx = spec.split(":")
        corpus = {r["id"]: r for r in read(prefix + ".tsv")}
        pins = {r["id"]: (float(r["lat"]), float(r["lon"])) for r in (read(pins_path) if pins_path else corpus.values())}
        client = {}
        for r in read(prefix + "_entrances.tsv"):
            if r["lat"] and r["kind"] in ("client", "client?"):
                client.setdefault(r["id"], []).append((float(r["lat"]), float(r["lon"])))
        valid = {r["id"] for r in read(prefix + "_verified.tsv") if ":" in r["entrances"]
                 and any(x.split(":")[0] in ("client", "client?", "urbain") for x in r["entrances"].split(";"))}
        banded = C.BandedChecker(pickle.load(open(ctx, "rb")))
        n = 0
        for sid in sorted(valid & set(pins)):
            pin = pins[sid]
            chk = banded.for_lat(pin[0])
            P = C.xy(*pin)
            parks = chk.place(pin)["parkings"]
            E = T.entrances(chk, pin)
            rings = [pk["xy"] if pk["xy"][0] == pk["xy"][-1] else pk["xy"] + [pk["xy"][0]] for pk in parks]
            pin_in = any(len(r) > 3 and C.inside(r, P) for r in rings)
            parea = max((area(r) for r in rings if len(r) > 3), default=0)
            c = corpus.get(sid, {})
            for k, e in enumerate(E):
                ll = (e["xy"][1] / 111320.0, e["xy"][0] / C.KX)
                ok = min((C.dist_local(ll, p) for p in client.get(sid, [])), default=1e9) <= 30
                restr = {x for x in e["restriction"].split(",") if x and x != "open_gate"}
                _, st, _ = chk.roads.closest(e["xy"], 3, lambda r: r["tags"].get("highway") not in T.INTERNAL
                                             and T.car_road(r["tags"]))
                street = st["tags"].get("highway") if st else "other"
                crossed = [r for r in chk.roads.crossing(P, e["xy"]) if r["tags"].get("highway") not in T.INTERNAL
                           and T.car_road(r["tags"])]
                dual = any(r["tags"].get("oneway") in ("yes", "1", "-1") and r["tags"].get("highway") in MAJOR
                           for r in crossed)
                lin = [x for x in chk.linear.crossing(P, e["xy"]) if x.get("kind") in ("railway",)
                       or x["tags"].get("barrier") in C.BLOCKING_LINEAR]
                row = [label, sid, c.get("dept", sid[6:8]), c.get("category", ""), c.get("stratum", c.get("group", "")),
                       f"{ll[0]:.7f}", f"{ll[1]:.7f}", int(ok), int(e["dir"] in ("both", "in")),
                       int(e["dir"] == "out"), int(bool(restr)),
                       int(any(x in ("private", "delivery", "no", "no_access") for x in restr)),
                       f"{e['pin_m']:.0f}", k + 1, len(E), len(parks), int(pin_in), f"{parea:.0f}",
                       street if street in STREETS else "other", len(crossed), int(dual), len(lin)]
                out.write("\t".join(str(x) for x in row) + "\n")
                n += 1
        print(f"{label}: {len(valid & set(pins))} valid sites, {n} entrances", file=sys.stderr)


if __name__ == "__main__":
    main()
