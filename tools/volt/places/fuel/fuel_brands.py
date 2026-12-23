"""Brand of each official fuel station from the OpenStreetMap stations (FUEL_DATA.md §3.8).

Writes the ODbL layer fuel-brands-osm-<CC>: kept apart from the Licence Ouverte prices file, and joined in the app
by station id. Order of trust: the OSM ``brand`` tag, then ``operator``, then a brand at the start of ``name``.
A station is matched through ``ref:FR:prix-carburants`` when the OSM station carries it, or else by position.
Levels as measured on 22/12 (FUEL_DATA.md §3.6.1-3): HIGH needs the brand tag and the neighbouring shops to agree.

    python3 fuel_brands.py --country=FR --source-date=2026-12-19 --neighbours=places-brands-FR.sqlite \
        PRICES.tsv.gz osm-fuel-FR.tsv OUT.tsv.gz
"""

from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brand_names  # noqa: E402

SCHEMA = 1
COLUMNS = ["id", "brand", "group", "conf", "src", "supermarket", "osm", "match"]
# Positions to 100 m (3 decimals) or better: the OSM station must be within this distance; coarser ones need
# ref:FR:prix-carburants or a single station within the wider radius.
NEAR_M = 100
COARSE_M = 300
HIGH_M = 50
ATTRIBUTION = "© les contributeurs d'OpenStreetMap (ODbL 1.0), openstreetmap.org/copyright"


def _m(la1, lo1, la2, lo2):
    return math.hypot((lo2 - lo1) * math.cos(math.radians((la1 + la2) / 2)), la2 - la1) * 111_320


def read_prices(path: str) -> list[tuple[str, float, float, int]]:
    out = []
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for ln in f:
            if ln.startswith("#"):
                continue
            c = ln.rstrip("\n").split("\t")
            out.append((c[0], float(c[1]), float(c[2]), int(c[3])))
    return out


def read_osm(path: str) -> list[dict]:
    with open(path, encoding="utf-8") as f:
        rows = list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE, escapechar="\\"))
    for r in rows:
        # Areas extracted without their nodes (osmium -R) have no position: matched by official id only.
        r["lat"], r["lon"] = (float(r["lat"]), float(r["lon"])) if r["lat"] else (None, None)
        r["refs"] = {x.strip() for x in r["ref:FR:prix-carburants"].split(";") if x.strip()}
    return rows


def osm_brand(r: dict) -> tuple[str, str, bool | None, str] | None:
    """(display, group, supermarket, source tag) of an OSM station, or None when no tag names a brand."""
    hit = brand_names.lookup(r["brand"])
    if hit:
        return hit[0], hit[1], hit[2], "osm_brand"
    hit = brand_names.lookup(r["operator"])
    if hit:
        return hit[0], hit[1], hit[2], "osm_operator"
    hit = brand_names.in_name(r["name"])
    if hit:
        return hit[0], hit[1], hit[2], "osm_name"
    if r["brand"].strip():
        b = " ".join(r["brand"].split(";")[0].split())
        return b, brand_names.fold(b), None, "osm_brand_unknown"
    return None


class Matcher:
    def __init__(self, osm: list[dict], neighbours=None):
        self.neighbours = neighbours
        self.by_ref: dict[str, dict] = {}
        self.grid: dict[tuple[int, int], list[dict]] = {}
        for r in osm:
            for ref in r["refs"]:
                self.by_ref[ref] = r
            if r["lat"] is not None:
                self.grid.setdefault((int(r["lat"] * 200), int(r["lon"] * 200)), []).append(r)

    def near(self, lat, lon, radius_m):
        out = []
        cy, cx = int(lat * 200), int(lon * 200)
        for dy in range(-2, 3):
            for dx in range(-2, 3):
                for r in self.grid.get((cy + dy, cx + dx), []):
                    d = _m(lat, lon, r["lat"], r["lon"])
                    if d <= radius_m:
                        out.append((d, r))
        return sorted(out, key=lambda x: x[0])

    def brand(self, sid: str, lat: float, lon: float, pos_m: int) -> dict | None:
        num = sid.split(":", 1)[1]
        r = self.by_ref.get(num)
        if r is not None:
            b = osm_brand(r)
            if not b:
                return None
            d = _m(lat, lon, r["lat"], r["lon"]) if r["lat"] is not None else 0.0
            return self._row(sid, b, r, "ref", d, exact=True, agrees=self._agrees(b, lat, lon))
        radius = NEAR_M if pos_m <= 100 else COARSE_M
        cand = [(d, c) for d, c in self.near(lat, lon, radius) if not c["refs"] or num in c["refs"]]
        if not cand:
            return None
        d, r = cand[0]
        b = osm_brand(r)
        if not b:
            return None
        others = {(osm_brand(c) or ("", "?", None, ""))[1] for _, c in cand[1:]}
        unambiguous = not others or others == {b[1]}
        if pos_m > 100 and len(cand) > 1:
            unambiguous = False
        if not unambiguous:
            return None
        return self._row(sid, b, r, "position", d, exact=False, agrees=self._agrees(b, lat, lon))

    def _agrees(self, b, lat, lon) -> bool:
        if self.neighbours is None:
            return False
        n = self.neighbours.of(lat, lon)
        hit = brand_names.lookup(n[0]) if n else None
        return hit is not None and hit[1] == b[1]

    @staticmethod
    def _row(sid, b, r, how, d, exact, agrees):
        display, group, supermarket, src = b
        if src == "osm_brand_unknown":
            # 0 right of 5 in the national check (§3.6.1): no brand rather than a wrong one.
            return None
        if src == "osm_brand" and (exact or d <= HIGH_M) and agrees:
            conf = "HIGH"
        else:
            conf = "MEDIUM"
        return {"id": sid, "brand": display, "group": group, "conf": conf, "src": src,
                "supermarket": "" if supermarket is None else ("1" if supermarket else "0"), "osm": r["osm"],
                "match": how if how == "ref" else f"{how}:{round(d)}"}


def build(prices_path: str, osm_path: str, country: str, source_date: str, neighbours=None) -> tuple[bytes, dict]:
    m = Matcher(read_osm(osm_path), neighbours)
    rows = [x for x in (m.brand(*s) for s in read_prices(prices_path)) if x]
    info = {"kind": "fuel-brands", "schema": SCHEMA, "country": country, "source_date": source_date,
            "stations": len(rows), "license": "ODbL-1.0"}
    head = "# " + "\t".join(f"{k}={v}" for k, v in info.items()) + "\n"
    head += f"# attribution={ATTRIBUTION}\n# " + "\t".join(COLUMNS) + "\n"
    body = head + "".join("\t".join(r[c] for c in COLUMNS) + "\n" for r in rows)
    return gzip.compress(body.encode("utf-8"), mtime=0), info


def main(argv: list[str]) -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--country", required=True)
    p.add_argument("--source-date", required=True, help="date of the OSM extract, YYYY-MM-DD")
    p.add_argument("--neighbours", help="places-brands-<CC>.sqlite: HIGH needs its brand to agree (brands.py)")
    p.add_argument("prices")
    p.add_argument("osm")
    p.add_argument("out")
    a = p.parse_args(argv)
    neighbours = None
    if a.neighbours:
        from brands import Brands
        neighbours = Brands(a.neighbours)
    data, info = build(a.prices, a.osm, a.country.upper(), a.source_date, neighbours)
    tmp = a.out + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, a.out)
    # Index next to the file, written last, as for the prices (FUEL_DATA.md §3.1).
    index = dict(info, file=os.path.basename(a.out), size=len(data), sha256=hashlib.sha256(data).hexdigest(),
                 attribution=ATTRIBUTION)
    ipath = os.path.join(os.path.dirname(os.path.abspath(a.out)), f"fuel-brands-osm-{info['country']}.json")
    with open(ipath + ".tmp", "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, indent=1)
    os.replace(ipath + ".tmp", ipath)
    print(info, file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
