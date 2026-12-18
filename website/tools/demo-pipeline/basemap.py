#!/usr/bin/env python3
"""Builds the light context basemaps of the website demo (website/src/data/demo/basemap-<id>.json).

Inputs:
  - raw GeoJSON dumped from the Organic Maps 261110 maps by volt_routing_bench --basemap_rect (OpenStreetMap data);
  - Natural Earth 10m coastline and rivers (public domain), for the France-scale map only;
  - the router's exports of the routes without stops (<work>/routes/<id>-<variant>.json), to keep what is near them.
Processing: lines of the same kind and name joined end to end, Douglas-Peucker (original vertices only), coordinates
rounded to 5 decimals; places filtered by kind, distance to the route and population rank. Nothing is invented.

Usage: python3 -I basemap.py <work dir> <raw dir> <natural earth dir> <out dir>
"""
import json
import math
import sys

import shapefile  # pyshp

SPECS = {
    "hesdin": {
        "bbox": [1.85, 50.20, 2.20, 50.43],
        "lines": {"highway-trunk": "trunk", "highway-primary": "primary", "highway-secondary": "secondary",
                  "highway-tertiary": "tertiary", "railway-rail": "rail", "waterway-river": "river"},
        "tol": 12.0,
        "min_len": 150.0,
        "places": {"place-town": ("town", 99), "place-village": ("village", 99)},
        "place_route_km": 99,
        "corridor_km": None,
        "natural_earth": False,
    },
    "amiens": {
        "bbox": [1.80, 49.82, 2.50, 50.32],
        "lines": {"highway-motorway": "motorway", "highway-trunk": "trunk", "highway-primary": "primary",
                  "highway-secondary": "secondary", "railway-rail": "rail", "waterway-river": "river"},
        "tol": 40.0,
        "min_len": 600.0,
        "places": {"place-city": ("city", 99), "place-town": ("town", 99), "place-village": ("village", 3.0)},
        "place_route_km": 99,
        "corridor_km": None,
        "natural_earth": False,
    },
    "royan": {
        "bbox": [-1.60, 45.30, 2.50, 50.45],
        "lines": {"highway-motorway": "motorway", "highway-trunk": "trunk"},
        "tol": 350.0,
        "min_len": 4000.0,
        "places": {"place-city": ("city", 99), "place-town": ("town", 12.0)},
        "place_route_km": 99,
        "corridor_km": 70.0,
        "natural_earth": True,
    },
}


def xy(lon, lat):
    k = math.pi / 180 * 6371000
    return lon * k * math.cos(math.radians(47.5)), lat * k


def dist_m(a, b):
    ax, ay = xy(*a)
    bx, by = xy(*b)
    return math.hypot(ax - bx, ay - by)


def dp(coords, tol):
    pts = [xy(*c) for c in coords]
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        ax, ay = pts[a]
        bx, by = pts[b]
        dx, dy = bx - ax, by - ay
        n = math.hypot(dx, dy)
        best, bi = -1.0, -1
        for i in range(a + 1, b):
            px, py = pts[i]
            d = math.hypot(px - ax, py - ay) if n == 0 else abs(dy * px - dx * py + bx * ay - by * ax) / n
            if d > best:
                best, bi = d, i
        if bi >= 0 and best > tol:
            keep[bi] = True
            stack += [(a, bi), (bi, b)]
    return [c for c, k in zip(coords, keep) if k]


def length(coords):
    return sum(dist_m(coords[i], coords[i + 1]) for i in range(len(coords) - 1))


def merge(lines):
    """Joins lines sharing an end point (same key), greedily."""
    def key(p):
        return (round(p[0], 6), round(p[1], 6))
    lines = [list(l) for l in lines if len(l) >= 2]
    changed = True
    while changed:
        changed = False
        ends = {}
        for i, l in enumerate(lines):
            for p in (key(l[0]), key(l[-1])):
                ends.setdefault(p, []).append(i)
        used = set()
        out = []
        for i, l in enumerate(lines):
            if i in used:
                continue
            used.add(i)
            cur = l
            grown = True
            while grown:
                grown = False
                for end_is_last in (True, False):
                    p = key(cur[-1] if end_is_last else cur[0])
                    for j in ends.get(p, []):
                        if j in used:
                            continue
                        o = lines[j]
                        if key(o[0]) == p:
                            seg = o
                        elif key(o[-1]) == p:
                            seg = o[::-1]
                        else:
                            continue
                        cur = cur + seg[1:] if end_is_last else seg[::-1][:-1] + cur
                        used.add(j)
                        grown = changed = True
                        break
            out.append(cur)
        lines = out
    return lines


class RouteIndex:
    """Route vertices on a coarse grid, for distance-to-route checks."""

    def __init__(self, routes, cell_deg=0.05):
        self.cell = cell_deg
        self.grid = {}
        for r in routes:
            for p in r[::5]:
                self.grid.setdefault((int(p[0] // cell_deg), int(p[1] // cell_deg)), []).append(p)

    def km(self, p, limit_km):
        r = int(limit_km / 111 / self.cell / math.cos(math.radians(p[1])) + 2)
        cx, cy = int(p[0] // self.cell), int(p[1] // self.cell)
        best = float("inf")
        for i in range(cx - r, cx + r + 1):
            for j in range(cy - r, cy + r + 1):
                for q in self.grid.get((i, j), ()):
                    best = min(best, dist_m(p, q))
        return best / 1000


def in_bbox(p, b):
    return b[0] <= p[0] <= b[2] and b[1] <= p[1] <= b[3]


def split_inside(coords, inside):
    parts, cur = [], []
    for c in coords:
        if inside(c):
            cur.append(c)
        else:
            if len(cur) >= 2:
                parts.append(cur)
            cur = []
    if len(cur) >= 2:
        parts.append(cur)
    return parts


def r5(c):
    return [round(c[0], 5), round(c[1], 5)]


def natural_earth_lines(ne_dir, layer, bbox, name_field="name", min_rank=None):
    sf = shapefile.Reader(f"{ne_dir}/{layer}/{layer}")
    fields = [f[0] for f in sf.fields[1:]]
    out = []
    for sr in sf.iterShapeRecords():
        rec = dict(zip(fields, sr.record))
        if min_rank is not None and rec.get("scalerank", 0) > min_rank:
            continue
        pts = sr.shape.points
        parts = list(sr.shape.parts) + [len(pts)]
        for a, b in zip(parts[:-1], parts[1:]):
            line = [list(p) for p in pts[a:b]]
            for part in split_inside(line, lambda c: in_bbox(c, bbox)):
                out.append((rec.get(name_field) or "", part))
    return out


def build(sc, spec, work, raw_dir, ne_dir):
    bbox = spec["bbox"]
    routes = []
    for v in ("motorway", "noMotorway"):
        r = json.load(open(f"{work}/routes/{sc}-{v}.json"))
        routes.append([[p[1], p[0]] for p in r["profile"]])
    index = RouteIndex(routes)
    raw = json.load(open(f"{raw_dir}/{sc}.geojson"))
    corridor = spec["corridor_km"]

    def inside(c):
        return in_bbox(c, bbox) and (corridor is None or index.km(c, corridor) <= corridor)

    groups = {}
    places = []
    for f in raw["features"]:
        kind = f["properties"]["kind"]
        g = f["geometry"]
        if g["type"] == "Point":
            if kind in spec["places"] and f["properties"]["name"]:
                places.append(f)
            continue
        if kind not in spec["lines"]:
            continue
        name = f["properties"]["name"] if kind == "waterway-river" else ""
        if kind == "waterway-river" and not name:
            continue
        for part in split_inside(g["coordinates"], inside):
            groups.setdefault((spec["lines"][kind], name), []).append(part)
    if spec["natural_earth"]:
        for layer in ("ne_10m_coastline",):
            for name, part in natural_earth_lines(ne_dir, layer, bbox):
                groups.setdefault(("coastline", ""), []).append(part)
        for layer in ("ne_10m_rivers_lake_centerlines", "ne_10m_rivers_europe"):
            for name, part in natural_earth_lines(ne_dir, layer, bbox):
                if name:
                    groups.setdefault(("river", name), []).append(part)

    features = []
    tol = spec["tol"]
    for (kind, name), lines in sorted(groups.items()):
        ktol = tol * (1.0 if kind not in ("coastline", "river") else 1.5)
        for line in merge(lines):
            if length(line) < spec["min_len"]:
                continue
            simple = dp(line, ktol)
            coords = []
            for c in simple:
                c = r5(c)
                if not coords or coords[-1] != c:
                    coords.append(c)
            if len(coords) < 2:
                continue
            props = {"kind": kind}
            if name:
                props["name"] = name
            features.append({"type": "Feature", "properties": props,
                             "geometry": {"type": "LineString", "coordinates": coords}})

    kept_places = []
    seen = set()
    for f in sorted(places, key=lambda f: -f["properties"]["population"]):
        kind, max_km = spec["places"][f["properties"]["kind"]]
        c = f["geometry"]["coordinates"]
        name = f["properties"]["name"]
        if not in_bbox(c, bbox) or name in seen:
            continue
        if max_km < 99 and index.km(c, max_km) > max_km:
            continue
        if corridor is not None and index.km(c, corridor) > corridor:
            continue
        seen.add(name)
        kept_places.append({"type": "Feature", "properties": {"kind": kind, "name": name},
                            "geometry": {"type": "Point", "coordinates": r5(c)}})

    sources = ["Routes, voies ferrées, cours d'eau et localités : © les contributeurs d'OpenStreetMap, ODbL 1.0, "
               "extraits des cartes Organic Maps 261110 (outil volt_routing_bench --basemap_rect)"]
    if spec["natural_earth"]:
        sources.append("Trait de côte et grands cours d'eau : Natural Earth 1:10m (domaine public), naturalearthdata.com")
    return {
        "type": "FeatureCollection",
        "name": f"basemap-{sc}",
        "bbox": bbox,
        "source": sources,
        "license": "ODbL 1.0 (données OpenStreetMap)" + (" ; domaine public (Natural Earth)" if spec["natural_earth"]
                                                        else ""),
        "attribution": "© les contributeurs d'OpenStreetMap",
        "processing": f"géométrie simplifiée (Douglas-Peucker {tol:.0f} m sur les sommets d'origine), "
                      "coordonnées [lon, lat] arrondies à 5 décimales"
                      + (f", limité à {corridor:.0f} km des itinéraires" if corridor else ""),
        "features": features + kept_places,
    }


def main():
    work, raw_dir, ne_dir, out_dir = sys.argv[1:5]
    for sc, spec in SPECS.items():
        data = build(sc, spec, work, raw_dir, ne_dir)
        text = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
        with open(f"{out_dir}/basemap-{sc}.json", "w", encoding="utf-8") as f:
            f.write(text + "\n")
        print(sc, len(data["features"]), "features", len(text.encode()) // 1024, "KiB")


if __name__ == "__main__":
    main()
