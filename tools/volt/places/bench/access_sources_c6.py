"""Measure candidate car-access sources against corpus 6 verified entrances (study « destinations automobiles »).

python3 access_sources_c6.py --c6 DIR --bnls bnls.csv --irve irve_statique.csv --wfs WFS_DIR --gates gates.tsv

DIR holds corpus6.tsv, corpus6_verified.tsv, corpus6_entrances.tsv (Maps branch, frozen: read only).
WFS_DIR holds one BD TOPO WFS answer per site and layer (fetched with --fetch, IGN Géoplateforme, Licence Ouverte).
Prints coverage / precision per source. Measurement only: nothing here feeds a pack.
"""
from __future__ import annotations

import argparse
import collections
import csv
import json
import math
import os
import time
import urllib.request

WFS = ("https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&TYPENAMES=BDTOPO_V3:{layer}"
       "&BBOX={bbox},urn:ogc:def:crs:EPSG::4326&OUTPUTFORMAT=application/json&COUNT=1000")
CLIENT = ("client", "client?")


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def seg_dist(p, a, b):
    k = math.pi / 180
    c = math.cos(p[0] * k)
    ax, ay = (a[1] - p[1]) * c * k * 6371000, (a[0] - p[0]) * k * 6371000
    bx, by = (b[1] - p[1]) * c * k * 6371000, (b[0] - p[0]) * k * 6371000
    dx, dy = bx - ax, by - ay
    n = dx * dx + dy * dy
    t = 0 if n == 0 else max(0, min(1, -(ax * dx + ay * dy) / n))
    return math.hypot(ax + t * dx, ay + t * dy)


def in_poly(lat, lon, g):
    polys = g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]]
    inside = False
    for poly in polys:
        ring = poly[0]
        j = len(ring) - 1
        for i in range(len(ring)):
            xi, yi, xj, yj = ring[i][0], ring[i][1], ring[j][0], ring[j][1]
            if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi + 1e-15) + xi:
                inside = not inside
            j = i
    return inside


def wilson(k, n, z=1.96):
    if not n:
        return (0.0, 0.0)
    p = k / n
    den = 1 + z * z / n
    mid = (p + z * z / (2 * n)) / den
    half = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / den
    return (round(mid - half, 2), round(mid + half, 2))


def load(c6):
    sites = {r["id"]: r for r in csv.DictReader(open(f"{c6}/corpus6.tsv"), delimiter="\t")}
    ver = {r["id"]: r for r in csv.DictReader(open(f"{c6}/corpus6_verified.tsv"), delimiter="\t")}
    ent = collections.defaultdict(list)
    for r in csv.DictReader(open(f"{c6}/corpus6_entrances.tsv"), delimiter="\t"):
        if r["lat"]:
            ent[r["id"]].append((r["kind"], float(r["lat"]), float(r["lon"])))
    return sites, ver, ent


def fetch(sites, wfs_dir):
    os.makedirs(wfs_dir, exist_ok=True)
    for s in sites.values():
        la, lo = float(s["lat"]), float(s["lon"])
        for layer, m in (("equipement_de_transport", 400), ("troncon_de_route", 300)):
            out = f"{wfs_dir}/{s['id'].replace(':', '_')}.{layer}.json"
            if os.path.exists(out):
                continue
            dl, dn = m / 111320, m / (111320 * math.cos(math.radians(la)))
            url = WFS.format(layer=layer, bbox=f"{la - dl:.6f},{lo - dn:.6f},{la + dl:.6f},{lo + dn:.6f}")
            for t in range(4):
                try:
                    data = urllib.request.urlopen(url, timeout=60).read()
                    json.loads(data)
                    open(out, "wb").write(data)
                    break
                except Exception:  # noqa: BLE001 (network retry)
                    time.sleep(3 * (t + 1))


def bnls(sites, path):
    pts = [(float(r["Ylat"]), float(r["Xlong"])) for r in csv.DictReader(open(path, encoding="utf-8"), delimiter=";")
           if r["Ylat"] and r["Xlong"]]
    near = sum(1 for s in sites.values()
               if min(dist(float(s["lat"]), float(s["lon"]), a, b) for a, b in pts) <= 500)
    print(f"BNLS: {len(pts)} parkings with entrance; corpus 6 sites with one within 500 m: {near}/{len(sites)}")


def irve(sites, ent, path):
    """Exact match by id_station_itinerance first (corpus ids are irve:<id>), then nearest station within 150 m."""
    st = {}
    for r in csv.DictReader(open(path, encoding="utf-8")):
        try:
            st.setdefault(r["id_station_itinerance"], (float(r["consolidated_latitude"]),
                                                       float(r["consolidated_longitude"]), r["implantation_station"]))
        except ValueError:
            continue
    match = collections.Counter()
    imp = collections.Counter()
    d_ent = []
    for sid, s in sites.items():
        if s["stratum"] != "borne_privee":
            continue
        la, lo = float(s["lat"]), float(s["lon"])
        hit = st.get(sid.split(":", 1)[1]) if sid.startswith("irve:") else None
        if hit:
            how = "exacte"
        else:
            best = min(st.values(), key=lambda v: dist(la, lo, v[0], v[1]))
            hit, how = (best, "approchee_150m") if dist(la, lo, best[0], best[1]) <= 150 else (None, "absente")
        match[how] += 1
        if not hit:
            continue
        imp[(how, hit[2])] += 1
        cl = [e for e in ent[sid] if e[0] in CLIENT]
        if cl:
            d_ent.append(min(dist(hit[0], hit[1], e[1], e[2]) for e in cl))
    d_ent.sort()
    print("IRVE match (borne_privee):", dict(match))
    print("IRVE implantation by match:", {f"{k[0]}/{k[1]}": v for k, v in imp.items()},
          "(the stratum was drawn from IRVE: not an independent check of the classifier)")
    print("IRVE station -> verified client entrance, m:", [round(x) for x in d_ent],
          "within 30 m:", sum(x <= 30 for x in d_ent), "/", len(d_ent))


def bdtopo(sites, ent, wfs_dir):
    c = collections.Counter()
    attrs = collections.Counter()
    for sid, s in sites.items():
        cl = [e for e in ent[sid] if e[0] in CLIENT]
        if not cl:
            continue
        f = sid.replace(":", "_")
        eq = json.load(open(f"{wfs_dir}/{f}.equipement_de_transport.json"))["features"]
        tr = json.load(open(f"{wfs_dir}/{f}.troncon_de_route.json"))["features"]
        parks = [x for x in eq if x["properties"].get("nature") == "Parking" and x["geometry"]
                 and x["geometry"]["type"].endswith("Polygon")]
        c["sites"] += 1
        c["parking_within_400m"] += bool(parks)
        c["entrance_in_parking"] += any(in_poly(e[1], e[2], x["geometry"]) for x in parks for e in cl)
        best = None
        for e in cl:
            for x in tr:
                g = x["geometry"]
                for ln in ([g["coordinates"]] if g["type"] == "LineString" else g["coordinates"]):
                    for a, b in zip(ln, ln[1:]):
                        dd = seg_dist((e[1], e[2]), (a[1], a[0]), (b[1], b[0]))
                        if best is None or dd < best[0]:
                            best = (dd, x["properties"])
        if best:
            c["road_within_15m"] += best[0] <= 15
            attrs[best[1].get("acces_vehicule_leger")] += 1
    print("BD TOPO:", dict(c), "access attribute of the road nearest a verified client entrance:", dict(attrs))


def gates(ent, path):
    k = n = fp = 0
    for g in csv.DictReader(open(path), delimiter="\t"):
        cl = [e for e in ent[g["id"]] if e[0] in CLIENT]
        if not cl:
            fp += 1
            continue
        n += 1
        k += min(dist(float(g["lat"]), float(g["lon"]), e[1], e[2]) for e in cl) <= 30
    print(f"OSM parking gates: {k}/{n} within 30 m of a verified client entrance, Wilson 95 % {wilson(k, n)}; "
          f"{fp} gates on sites without client entrance (street shops, not client)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--c6", required=True)
    ap.add_argument("--bnls")
    ap.add_argument("--irve")
    ap.add_argument("--wfs")
    ap.add_argument("--fetch", action="store_true")
    ap.add_argument("--gates")
    a = ap.parse_args()
    sites, _, ent = load(a.c6)
    if a.bnls:
        bnls(sites, a.bnls)
    if a.irve:
        irve(sites, ent, a.irve)
    if a.wfs:
        if a.fetch:
            fetch(sites, a.wfs)
        bdtopo(sites, ent, a.wfs)
    if a.gates:
        gates(ent, a.gates)


if __name__ == "__main__":
    main()
