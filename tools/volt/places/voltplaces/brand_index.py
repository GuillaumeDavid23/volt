"""National brand and landmark index (prototype, docs/volt/places/NATIONAL_COVERAGE.md §4).

Finds "leclerc caen" or "gare angers" when the packs of that region are not installed: one row per establishment
of a known brand (brands.tsv) and per landmark category (stations, airports, hospitals, motorway service areas,
malls), anywhere in France. Only open-data sources without share-alike (SIRENE, Overture): it can ship in the APK
or next to places-index-FR. No OSM.

  python3 -m voltplaces.brand_index --obs WORK/obs_sirene.parquet,WORK/obs_overture.parquet --out OUT.sqlite \
      --source-date AAAA-MM-JJ

Rows of one brand closer than MERGE_M are one establishment (the SIRENE position wins: it carries the commune
code). Positions are stored as integers of 1e-5 degree (about 1 m).
"""
from __future__ import annotations

import argparse
import json
import sqlite3
import time
from collections import defaultdict

import duckdb

from .match import CHAIN_DIST_M, dist_m
from .taxonomy import brands, detect_brand

LANDMARKS = ("mobility.train_station", "mobility.airport", "services.hospital", "mobility.service_area", "shop.mall")
MERGE_M = 150.0
SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
CREATE TABLE brand_place(brand TEXT NOT NULL, code TEXT, lat INTEGER NOT NULL, lon INTEGER NOT NULL, name TEXT);
CREATE TABLE landmark(cat TEXT NOT NULL, name TEXT NOT NULL, folded TEXT NOT NULL, code TEXT,
                      lat INTEGER NOT NULL, lon INTEGER NOT NULL);
"""


HOSPITAL_WORDS = ("hopital", "hospitalier", "chu", "chr", "clinique", "polyclinique")
HOSPITAL_NOT = ("hopital de jour", "medico", "cmp", "ssr", "long sejour", "ehpad")


def _landmark_ok(cat: str, name: str) -> bool:
    """Hospitals: SIRENE codes every day unit and psychiatric centre as a hospital; keep the ones a driver looks for."""
    from .text import fold

    if cat != "services.hospital":
        return True
    f = f" {fold(name)} "
    return any(f" {w} " in f for w in HOSPITAL_WORDS) and not any(f" {w} " in f for w in HOSPITAL_NOT)


def _rows(con, obs: list[str], communes: str):
    """Open records of a known brand or a landmark category, each with its commune (INSEE code). Overture has no
    commune code: it is found by point in polygon (ADMIN EXPRESS); a record outside every French commune
    (neighbouring countries in the extract's rectangle) is dropped."""
    con.execute("INSTALL spatial; LOAD spatial;")
    known = tuple(brands())
    union = " UNION ALL ".join(
        f"SELECT src, name, brand, cat, lat, lon, citycode FROM read_parquet('{p}') WHERE coalesce(status,'open')='open'"
        f" AND lat IS NOT NULL AND (brand IN {known} OR cat IN {LANDMARKS})" for p in obs)
    con.execute(f"CREATE TEMP TABLE r AS {union}")
    con.execute(f"CREATE TEMP TABLE c AS SELECT code_insee, ST_GeomFromWKB(wkb) g FROM read_parquet('{communes}')")
    con.execute("""CREATE TEMP TABLE located AS SELECT r.rowid AS k, any_value(c.code_insee) AS code FROM r
                   JOIN c ON ST_Contains(c.g, ST_Point(r.lon, r.lat)) WHERE r.citycode IS NULL GROUP BY 1""")
    sql = """SELECT src, name, brand, cat, lat, lon, coalesce(citycode, l.code) FROM r LEFT JOIN located l ON l.k = r.rowid
             WHERE citycode IS NOT NULL OR l.code IS NOT NULL"""
    for src, name, brand, cat, lat, lon, code in con.execute(sql).fetchall():
        if cat in LANDMARKS and not _landmark_ok(cat, name or ""):
            cat = None
        yield src, name, brand, cat, lat, lon, code


def _merge(items, plain=lambda name: False):
    """items: (src, name, lat, lon, code). Greedy, SIRENE first (it carries the commune code): a record joins a
    kept one within MERGE_M, or within CHAIN_DIST_M when both are named by the brand alone (providers disagree on
    a chain store's position by a few hundred metres, as in the packs: match.CHAIN_DIST_M). A drive or a fuel
    station of the brand ("Leclerc Drive") stays apart."""
    kept, grid = [], defaultdict(list)
    for src, name, lat, lon, code in sorted(items, key=lambda r: r[0] != "sirene"):
        key = (int(lat / 0.005), int(lon / 0.007))
        near = [k for dy in (-1, 0, 1) for dx in (-1, 0, 1) for k in grid[(key[0] + dy, key[1] + dx)]
                if (d := dist_m(lat, lon, kept[k][2], kept[k][3])) <= MERGE_M
                or (d <= CHAIN_DIST_M and plain(name) and plain(kept[k][1]))]
        if near:
            if kept[near[0]][4] is None and code:
                kept[near[0]] = (*kept[near[0]][:4], code)
            continue
        grid[key].append(len(kept))
        kept.append((src, name, lat, lon, code))
    return kept


def build(obs: list[str], communes: str, out: str, source_date: str) -> dict:
    from .text import fold

    t = time.time()
    con = duckdb.connect()
    by_brand, by_landmark = defaultdict(list), defaultdict(list)
    for src, name, brand, cat, lat, lon, code in _rows(con, obs, communes):
        if brand:
            by_brand[brand].append((src, name, lat, lon, code))
        if cat in LANDMARKS:
            # A landmark is named by its own name; group by folded name so two sources of one station merge.
            by_landmark[(cat, fold(name))].append((src, name, lat, lon, code))
    db = sqlite3.connect(out)
    db.executescript(SCHEMA)
    n_brand = n_land = 0
    display = {k: fold(v.display) for k, v in brands().items()}
    for b, items in by_brand.items():
        for src, name, lat, lon, code in _merge(items, lambda n, b=b: fold(n) == display[b]):
            # The name is kept only when it names the brand and says more ("E.Leclerc Drive", "Lidl Hesdin"),
            # not for a company name ("Ifs Distribution").
            db.execute("INSERT INTO brand_place VALUES (?,?,?,?,?)",
                       (b, code, round(lat * 1e5), round(lon * 1e5), name if fold(name) != display[b] and detect_brand(name) == b else None))
            n_brand += 1
    for (cat, folded), items in by_landmark.items():
        for src, name, lat, lon, code in _merge(items):
            db.execute("INSERT INTO landmark VALUES (?,?,?,?,?,?)",
                       (cat, name, folded, code, round(lat * 1e5), round(lon * 1e5)))
            n_land += 1
    db.execute("CREATE INDEX brand_place_brand ON brand_place(brand, code)")
    db.execute("CREATE INDEX landmark_folded ON landmark(folded)")
    meta = {"kind": "places-brands", "schema": "1", "country": "FR", "source_date": source_date,
            "license": "etalab-2.0 AND CDLA-Permissive-2.0 AND Apache-2.0",
            "attribution": "INSEE SIRENE (Licence Ouverte 2.0) ; Overture Maps Foundation (CDLA Permissive 2.0, "
                           "Apache 2.0)"}
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    return {"brand_places": n_brand, "brands": len(by_brand), "landmarks": n_land, "seconds": round(time.time() - t, 1)}


def main(argv=None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--obs", required=True, help="comma-separated obs_*.parquet")
    ap.add_argument("--communes", required=True, help="communes.parquet of prepare.py admin")
    ap.add_argument("--out", required=True)
    ap.add_argument("--source-date", required=True)
    a = ap.parse_args(argv)
    print(json.dumps(build(a.obs.split(","), a.communes, a.out, a.source_date)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
