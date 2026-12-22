#!/usr/bin/env python3
"""Corpus of motorway service areas to label BEFORE any deduplication rule for them is switched on.

Anchors: fuel-registry stations flagged motorway (prix-carburants pop = A), grouped into areas when closer than
1.5 km (an area often has one station per direction). For each area, every entity of CATS within 500 m of an anchor:
places of the core packs, OSM-only places of the ODbL layer, IRVE stations. Nothing is merged or judged here:
the label columns are left empty for the people and threads who verify them (Maps: carriageway and access from
the road graph; Places: orthophotography and source identifiers).

Usage: make_motorway_corpus.py PACKS_DIR FUEL_OBS.parquet IRVE.parquet OUT.tsv [--exclude-deps 80,62]
       [--osm osm.pkl]   (optional geometric hint of the side: nearest motorway carriageway, an estimate only)
"""
import argparse
import glob
import json
import math
import os
import sqlite3
from collections import defaultdict

import duckdb

AREA_M = 1500
NEAR_M = 500
# What a motorway area holds that a duplicate rule could touch: fuel, charging, the area itself, food and shop.
CATS = {"mobility.fuel", "mobility.charging", "mobility.ev_charging", "mobility.service_area", "food.restaurant",
        "food.fast_food", "food.cafe", "food.convenience", "food.bakery"}
COLUMNS = ["area", "dep", "kind", "id", "name", "brand", "cat", "lat", "lon", "anchor", "dist_anchor_m", "fuel_id",
           "siret", "sources", "irve_operator", "irve_pdc", "irve_max_kw", "side_hint", "way_hint",
           # to fill by verification, never by this script:
           "physical_group", "side_verified", "access_verified", "status_verified", "note"]


def dist_m(a, b, c, d):
    dy = (c - a) * 111320
    dx = (d - b) * 111320 * math.cos(math.radians(a))
    return math.hypot(dx, dy)


def side_hint(roads, lat, lon):
    """Nearest motorway carriageway (OSM ways are one per direction) and the side of the point relative to its
    drawing direction: 'droite' means reachable from that carriageway if nothing else says otherwise. Estimate."""
    best = None
    for r in roads:
        pts = r["pts"]
        for k in range(len(pts) - 1):
            (a1, o1), (a2, o2) = pts[k], pts[k + 1]
            kx = math.cos(math.radians(lat)) * 111320
            ax, ay, bx, by = o1 * kx, a1 * 111320, o2 * kx, a2 * 111320
            px, py = lon * kx, lat * 111320
            vx, vy = bx - ax, by - ay
            L = vx * vx + vy * vy
            t = 0 if L == 0 else max(0, min(1, ((px - ax) * vx + (py - ay) * vy) / L))
            d = math.hypot(ax + t * vx - px, ay + t * vy - py)
            if best is None or d < best[0]:
                cross = vx * (py - ay) - vy * (px - ax)
                best = (d, "gauche" if cross > 0 else "droite", r.get("ref") or r.get("name") or "", r.get("id"))
    if best is None or best[0] > 400:
        return "", ""
    return best[1], f"{best[2]} {best[3] or ''} {best[0]:.0f}m".strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("fuel")
    ap.add_argument("irve")
    ap.add_argument("out")
    ap.add_argument("--exclude-deps", default="")
    ap.add_argument("--osm")
    a = ap.parse_args()
    excl = set(x for x in a.exclude_deps.split(",") if x)
    con = duckdb.connect()
    fuel = [r for r in con.execute(f"SELECT src_id, lat, lon, postcode, attrs FROM '{a.fuel}'").fetchall()
            if json.loads(r[4] or "{}").get("highway") and (r[3] or "")[:2] not in excl]
    # Areas: anchors closer than AREA_M (single linkage).
    parent = list(range(len(fuel)))

    def find(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i
    for i in range(len(fuel)):
        for j in range(i + 1, len(fuel)):
            if dist_m(fuel[i][1], fuel[i][2], fuel[j][1], fuel[j][2]) < AREA_M:
                parent[find(i)] = find(j)
    areas = defaultdict(list)
    for i in range(len(fuel)):
        areas[find(i)].append(fuel[i])
    roads = []
    if a.osm:
        import pickle
        osm = pickle.load(open(a.osm, "rb"))
        roads = [r for r in osm["roads"] if r["hw"] == "motorway"]
        del osm
    irve = con.execute(f"SELECT station, name, operator, lat, lon, pdc, max_kw FROM '{a.irve}'").fetchall()
    packs = [(f, "osm" if "places-osm-" in f else "core")
             for f in sorted(glob.glob(os.path.join(a.packs, "places-*FR-*.sqlite")))]
    dbs = [(sqlite3.connect(f"file:{f}?mode=ro", uri=True), k) for f, k in packs]
    rows = []
    for n, (_, anchors) in enumerate(sorted(areas.items(), key=lambda t: t[1][0][0])):
        area = f"A{n + 1:03d}"
        dep = (anchors[0][3] or "")[:2]
        la = [x[1] for x in anchors]
        lo = [x[2] for x in anchors]
        box = (min(la) - 0.006, max(la) + 0.006, min(lo) - 0.009, max(lo) + 0.009)

        def near(lat, lon):
            d = [(dist_m(x[1], x[2], lat, lon), x[0]) for x in anchors]
            return min(d)
        for db, kind in dbs:
            q = """SELECT p.id, p.sid, p.name, p.brand, p.cat, p.lat, p.lon, p.sources FROM place p
                   WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ?"""
            for pid, sid, name, brand, cat, lat, lon, srcs in db.execute(q, box):
                if cat not in CATS:
                    continue
                d, anc = near(lat, lon)
                if d > NEAR_M:
                    continue
                refs = defaultdict(list)
                try:
                    for ns, rid in db.execute("SELECT ns, id FROM ref WHERE place = ?", (pid,)):
                        refs[ns].append(rid)
                except sqlite3.OperationalError:
                    pass
                sh, wh = side_hint(roads, lat, lon) if roads else ("", "")
                rows.append(dict(area=area, dep=dep, kind=f"place_{kind}", id=sid, name=name, brand=brand or "",
                                 cat=cat, lat=f"{lat:.6f}", lon=f"{lon:.6f}", anchor=anc, dist_anchor_m=f"{d:.0f}",
                                 fuel_id=",".join(refs.get("fuel", [])), siret=",".join(refs.get("siret", [])),
                                 sources=srcs or "", side_hint=sh, way_hint=wh))
        for st, name, op, lat, lon, pdc, kw in irve:
            if not (box[0] <= lat <= box[1] and box[2] <= lon <= box[3]):
                continue
            d, anc = near(lat, lon)
            if d > NEAR_M:
                continue
            sh, wh = side_hint(roads, lat, lon) if roads else ("", "")
            rows.append(dict(area=area, dep=dep, kind="irve", id=st, name=name or "", cat="mobility.charging",
                             lat=f"{lat:.6f}", lon=f"{lon:.6f}", anchor=anc, dist_anchor_m=f"{d:.0f}",
                             irve_operator=op or "", irve_pdc=str(pdc or ""), irve_max_kw=str(kw or ""),
                             side_hint=sh, way_hint=wh))
    with open(a.out, "w", encoding="utf-8") as f:
        f.write("# Corpus inédit des aires d'autoroute (make_motorway_corpus.py). Colonnes physical_group à note : à\n"
                "# remplir par vérification (fil Maps : sens et accès par le graphe routier ; Places : orthophoto,\n"
                "# identifiants). side_hint/way_hint : estimation géométrique OSM, pas une vérification.\n")
        f.write("\t".join(COLUMNS) + "\n")
        for r in rows:
            f.write("\t".join(str(r.get(c, "")).replace("\t", " ") for c in COLUMNS) + "\n")
    print(json.dumps({"areas": len(areas), "anchors": len(fuel), "rows": len(rows)}))


if __name__ == "__main__":
    main()
