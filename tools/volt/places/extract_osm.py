#!/usr/bin/env python3
"""Extract named OSM points of interest (nodes and way centroids) from .osm.pbf files into parquet.

Usage: extract_osm.py OUT.parquet IN1.osm.pbf [IN2.osm.pbf ...]
Kept: objects with a name and one of the POI keys below. Relations are skipped (rare for shops).
"""
import sys

import duckdb
import osmium

POI_KEYS = ("amenity", "shop", "tourism", "leisure", "office", "craft", "healthcare", "club", "sport")
SKIP = {
    "amenity": {"parking", "parking_space", "bench", "waste_basket", "bicycle_parking", "recycling", "shelter",
                "drinking_water", "toilets", "grave_yard", "hunting_stand", "waste_disposal", "vending_machine",
                "parking_entrance", "motorcycle_parking", "clock", "telephone", "post_box", "letter_box"},
    "leisure": {"pitch", "playground", "garden", "park", "nature_reserve", "slipway", "picnic_table", "track",
                "swimming_pool", "common", "firepit", "outdoor_seating", "dog_park"},
    "tourism": {"information", "viewpoint", "picnic_site", "artwork", "camp_pitch"},
}
KEEP_TAGS = ("brand", "brand:wikidata", "cuisine", "addr:housenumber", "addr:street", "addr:postcode", "addr:city",
             "phone", "website", "opening_hours", "old_name", "alt_name", "short_name", "official_name",
             "check_date", "survey:date", "disused:shop", "ref:FR:SIRET", "start_date")


def poi_type(tags):
    for k in POI_KEYS:
        v = tags.get(k)
        if v and v not in SKIP.get(k, ()):
            return k, v
    return None


class Handler(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.rows = []

    def _add(self, kind, obj, lon, lat):
        tags = obj.tags
        name = tags.get("name")
        t = poi_type(tags)
        if not name or not t:
            return
        extra = {k: tags.get(k) for k in KEEP_TAGS if k in tags}
        self.rows.append((f"{kind}{obj.id}", name, t[0], t[1], lon, lat, obj.timestamp.isoformat(), obj.version,
                          str(extra)))

    def node(self, n):
        if n.tags and n.location.valid():
            self._add("n", n, n.location.lon, n.location.lat)

    def way(self, w):
        if not w.tags or "name" not in w.tags:
            return
        pts = [(nd.lon, nd.lat) for nd in w.nodes if nd.location.valid()]
        if pts:
            self._add("w", w, sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))


def main():
    out, inputs = sys.argv[1], sys.argv[2:]
    h = Handler()
    for f in inputs:
        h.apply_file(f, locations=True)
    con = duckdb.connect()
    con.execute("CREATE TABLE osm(id VARCHAR, name VARCHAR, key VARCHAR, value VARCHAR, lon DOUBLE, lat DOUBLE,"
                " ts VARCHAR, version INT, extra VARCHAR)")
    con.executemany("INSERT INTO osm VALUES (?,?,?,?,?,?,?,?,?)", h.rows)
    con.execute(f"COPY (SELECT DISTINCT ON (id) * FROM osm) TO '{out}' (FORMAT parquet)")
    print(con.execute(f"SELECT count(*) FROM '{out}'").fetchone()[0], "OSM POIs")


if __name__ == "__main__":
    main()
