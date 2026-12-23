"""Fuel stations of an OpenStreetMap extract, as a TSV for fuel_brands.py (FUEL_DATA.md §3.8).

Output is ODbL (© OpenStreetMap contributors): it never goes into the Licence Ouverte prices file.

    osmium tags-filter -R -o fuel.osm.pbf france-latest.osm.pbf nwr/amenity=fuel   # about 40 MB of memory
    python3 osm_stations.py fuel.osm.pbf osm-fuel-FR.tsv

With -R (no referenced nodes, which needs gigabytes for the node id set), stations mapped as areas come without
coordinates: they are written with empty lat/lon and matched only by ref:FR:prix-carburants.
"""

from __future__ import annotations

import csv
import sys

import osmium

TAGS = ("brand", "brand:wikidata", "operator", "name", "ref:FR:prix-carburants", "shop", "opening_hours")


class _Stations(osmium.SimpleHandler):
    def __init__(self, out):
        super().__init__()
        self.out = out
        self.count = 0

    def _write(self, kind, oid, lat, lon, tags):
        pos = [f"{lat:.6f}", f"{lon:.6f}"] if lat is not None else ["", ""]
        self.out.writerow([f"{kind}{oid}"] + pos + [tags.get(k, "").replace("\t", " ") for k in TAGS])
        self.count += 1

    def node(self, n):
        if n.tags.get("amenity") == "fuel" and n.location.valid():
            self._write("n", n.id, n.location.lat, n.location.lon, n.tags)

    def way(self, w):
        if w.tags.get("amenity") != "fuel":
            return
        pts = [(nd.lat, nd.lon) for nd in w.nodes if nd.location.valid()]
        if pts:
            self._write("w", w.id, sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts), w.tags)
        else:
            self._write("w", w.id, None, None, w.tags)


def main(argv: list[str]) -> int:
    src, dst = argv
    with open(dst, "w", newline="", encoding="utf-8") as f:
        out = csv.writer(f, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_NONE, escapechar="\\")
        out.writerow(["osm", "lat", "lon"] + list(TAGS))
        h = _Stations(out)
        h.apply_file(src, locations=True, idx="flex_mem")
    print(f"{h.count} stations", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
