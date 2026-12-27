#!/usr/bin/env python3
"""Builds paired --reach inputs: the same sites and the same four starts for two destinations.

  paired_inputs.py --corpus corpus.tsv --entrances corpus_entrances.tsv --packs <places q3f dir> \
      --osm_targets osm_targets.tsv --out_dir pair/

Destinations: `pin` = position of the place in the Places packs given (`--packs`, the
reference, q3f), falling back to the corpus pin when the id is absent; `osm` = the OSM
object Organic Maps would route to (osm_poi_match.py output). Both inputs carry the same
start centre in columns 9-10 (volt_routing_bench --reach_compass_m): the first surveyed
customer entrance (client, then urbain), else the corpus pin. Starts therefore do not
depend on the destination being compared.

Writes in_pin.tsv, in_osm.tsv, pins_pin.tsv, pins_osm.tsv (campaign2.py --pins) and
sites.tsv (one line per site: q3f presence, pin shift from the corpus, OSM match)."""

import argparse
import csv
import glob
import math
import os
import sqlite3


def dist_m(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * k)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", required=True)
    ap.add_argument("--entrances", required=True)
    ap.add_argument("--packs", required=True)
    ap.add_argument("--osm_targets", required=True)
    ap.add_argument("--out_dir", required=True)
    a = ap.parse_args()
    os.makedirs(a.out_dir, exist_ok=True)

    sites = list(csv.DictReader(open(a.corpus), delimiter="\t"))
    ids = {s["id"] for s in sites}
    ref = {}
    for pack in sorted(glob.glob(f"{a.packs}/places-FR-*.sqlite")):
        db = sqlite3.connect(pack)
        for sid, lat, lon in db.execute("SELECT sid, lat, lon FROM place"):
            if sid in ids:
                ref[sid] = (lat, lon)
    centre = {}
    for e in csv.DictReader(open(a.entrances), delimiter="\t"):
        if not e["lat"]:
            continue  # status line (pin_faux, non_identifie, pas_client)
        p = (float(e["lat"]), float(e["lon"]))
        have = centre.get(e["id"], ("", None))[0]
        if (e["kind"] == "client" and have != "client") or (e["kind"] == "urbain" and not have):
            centre[e["id"]] = (e["kind"], p)
    osm = {r["id"]: r for r in csv.DictReader(open(a.osm_targets), delimiter="\t")}

    head = "id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\tstart_lat\tstart_lon\n"
    files = {k: open(os.path.join(a.out_dir, f), "w") for k, f in
             (("in_pin", "in_pin.tsv"), ("in_osm", "in_osm.tsv"), ("pins_pin", "pins_pin.tsv"),
              ("pins_osm", "pins_osm.tsv"), ("sites", "sites.tsv"))}
    files["in_pin"].write(head)
    files["in_osm"].write(head)
    files["pins_pin"].write("id\told_ids\tname\tlat\tlon\n")
    files["pins_osm"].write("id\told_ids\tname\tlat\tlon\n")
    files["sites"].write("id\tname\tcategory\tin_reference\tpin_shift_m\tosm_id\tosm_to_pin_m\tstart_from\n")
    for s in sites:
        corpus_pin = (float(s["lat"]), float(s["lon"]))
        pin = ref.get(s["id"], corpus_pin)
        start_kind, start = centre.get(s["id"], ("pin", corpus_pin))
        tail = f"\t{start[0]:.7f}\t{start[1]:.7f}\n"
        files["in_pin"].write(f"{s['id']}\t{s['category']}\t{s['dept']}\tpin\t0\t1\t{pin[0]:.7f}\t{pin[1]:.7f}{tail}")
        files["pins_pin"].write(f"{s['id']}\t{s['id']}\t{s['name']}\t{pin[0]:.7f}\t{pin[1]:.7f}\n")
        o = osm.get(s["id"])
        if o:
            op = (float(o["lat"]), float(o["lon"]))
            files["in_osm"].write(f"{s['id']}\t{s['category']}\t{s['dept']}\tpin\t0\t1\t{op[0]:.7f}\t{op[1]:.7f}{tail}")
            files["pins_osm"].write(f"{s['id']}\t{s['id']}\t{s['name']}\t{op[0]:.7f}\t{op[1]:.7f}\n")
        files["sites"].write(
            f"{s['id']}\t{s['name']}\t{s['category']}\t{int(s['id'] in ref)}\t{dist_m(pin, corpus_pin):.0f}\t"
            f"{o['osm_id'] if o else ''}\t{dist_m(pin, (float(o['lat']), float(o['lon']))):.0f}\t{start_kind}\n"
            if o else
            f"{s['id']}\t{s['name']}\t{s['category']}\t{int(s['id'] in ref)}\t{dist_m(pin, corpus_pin):.0f}\t\t\t"
            f"{start_kind}\n")
    for f in files.values():
        f.close()


if __name__ == "__main__":
    main()
