#!/usr/bin/env python3
"""Builds a VoltNav address pack (schema 1, docs/volt/ADDRESS_PACK_FORMAT.md) from the official Base Adresse
Nationale file of one or more departments (https://adresse.data.gouv.fr/data/ban/adresses/latest/csv/,
Licence Ouverte 2.0).

One row per street or lieu-dit of a commune (`street`), its house numbers packed in one blob per street
([NUMBER] records, coordinates as integer micro-degrees), and a content-less FTS5 index on street names, localities
and postcodes. No OpenStreetMap data.

Usage: build_ban_pack.py --region FR-80-62 --out addresses-FR-80-62.sqlite adresses-80.csv.gz adresses-62.csv.gz

The pack is written to <out>.tmp and renamed only once complete and checked: an interrupted or failed import keeps
the previous pack.
"""
import argparse
import csv
import datetime
import gzip
import io
import json
import os
import re
import sqlite3
import struct
import sys
import unicodedata

SCHEMA = 1

# Street type abbreviations of French addresses: the index holds the full word, queries are expanded the same way.
ABBREV = {
    "r": "rue", "av": "avenue", "ave": "avenue", "bd": "boulevard", "bld": "boulevard", "pl": "place",
    "ch": "chemin", "che": "chemin", "chem": "chemin", "imp": "impasse", "rte": "route", "all": "allee",
    "fg": "faubourg", "fbg": "faubourg", "sq": "square", "crs": "cours", "qu": "quai", "res": "residence",
    "lot": "lotissement", "ham": "hameau", "sent": "sentier", "pass": "passage", "prom": "promenade",
    "st": "saint", "ste": "sainte", "mal": "marechal", "gal": "general", "pdt": "president",
}

# BAN position types, by preference for driving: entrance first, then the building, then less precise ones.
POSITION = {"entrée": 1, "délivrance postale": 2, "bâtiment": 3, "cage d'escalier": 4, "logement": 5, "parcelle": 6,
            "segment": 7, "service technique": 8}


# One house number: number, index in the `rep` table (0 = none), position type, lat and lon in micro-degrees.
NUMBER = struct.Struct("<IHBii")

# Letters without a decomposition, as NormalizeAndSimplifyString writes them on the phone.
LETTERS = str.maketrans({"œ": "oe", "æ": "ae", "ß": "ss", "ø": "o", "ł": "l", "đ": "d", "ı": "i"})


def fold(s: str) -> str:
    """Same folding as the Places packs (tools/volt/places/build_pack.py), plus street type abbreviations."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.translate(LETTERS)
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    return " ".join(ABBREV.get(t, t) for t in s.split())


def read_rows(paths):
    for p in paths:
        with gzip.open(p, "rt", encoding="utf-8", newline="") as f:
            yield from csv.DictReader(f, delimiter=";")


def build(paths, region, out, source_date=None):
    tmp = out + ".tmp"
    if os.path.exists(tmp):
        os.remove(tmp)
    db = sqlite3.connect(tmp)
    db.executescript("""
      PRAGMA page_size = 4096; PRAGMA journal_mode = OFF; PRAGMA synchronous = OFF;
      CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
      CREATE TABLE street(id INTEGER PRIMARY KEY, voie TEXT NOT NULL, name TEXT NOT NULL, lieu_dit TEXT,
        city TEXT NOT NULL, old_city TEXT, insee TEXT NOT NULL, postcode TEXT, lat INTEGER, lon INTEGER,
        numbers INTEGER NOT NULL, nums BLOB NOT NULL);
      CREATE TABLE rep(id INTEGER PRIMARY KEY, rep TEXT NOT NULL UNIQUE);
      CREATE VIRTUAL TABLE fts USING fts5(names, city, content='', prefix='2 3',
        tokenize='unicode61 remove_diacritics 2');
    """)
    streets = {}
    nums = {}
    reps = {}
    rows = 0
    for r in read_rows(paths):
        rows += 1
        key = (r["code_insee"], r["id_fantoir"] or r["nom_voie"], r["code_insee_ancienne_commune"])
        s = streets.get(key)
        if s is None:
            s = streets[key] = {
                "id": len(streets) + 1, "voie": r["id_fantoir"] or "", "name": r["nom_voie"],
                "ld": set(), "alias": set(), "city": r["nom_commune"], "old": r["nom_ancienne_commune"] or None,
                "insee": r["code_insee"], "cp": set(), "lat": 0.0, "lon": 0.0, "n": 0,
            }
        if r["nom_ld"]:
            s["ld"].add(r["nom_ld"])
        if r["alias"]:
            s["alias"].add(r["alias"])
        if r["code_postal"]:
            s["cp"].add(r["code_postal"])
        lat, lon = float(r["lat"]), float(r["lon"])
        s["lat"] += lat
        s["lon"] += lon
        s["n"] += 1
        rep_id = reps.setdefault(r["rep"], len(reps) + 1) if r["rep"] else 0
        nums.setdefault(s["id"], []).append((int(r["numero"]), rep_id, POSITION.get(r["type_position"], 9),
                                             round(lat * 1e6), round(lon * 1e6)))
    for s in streets.values():
        lieu_dit = " / ".join(sorted(s["ld"])) or None
        blob = b"".join(NUMBER.pack(*n) for n in sorted(nums[s["id"]]))
        db.execute("INSERT INTO street VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", (
            s["id"], s["voie"], s["name"], lieu_dit, s["city"], s["old"], s["insee"],
            " ".join(sorted(s["cp"])) or None, round(s["lat"] / s["n"] * 1e6), round(s["lon"] / s["n"] * 1e6), s["n"],
            blob))
        names = " ".join(fold(x) for x in [s["name"], *sorted(s["alias"]), *sorted(s["ld"])])
        city = " ".join(fold(x) for x in [s["city"], s["old"] or "", *sorted(s["cp"])])
        db.execute("INSERT INTO fts(rowid, names, city) VALUES (?,?,?)", (s["id"], names, city))
    db.executemany("INSERT INTO rep VALUES (?,?)", [(i, r) for r, i in reps.items()])
    meta = {
        "schema": SCHEMA, "region": region, "kind": "addresses",
        "generated": datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat(),
        # Date of the BAN batch (Last-Modified of the files), not the date of this build.
        "source_date": source_date,
        "addresses": rows, "streets": len(streets),
        "sources": [{"name": "Base Adresse Nationale", "files": [os.path.basename(p) for p in paths],
                     "license": "Licence Ouverte 2.0", "url": "https://adresse.data.gouv.fr"}],
        "license": "Licence Ouverte 2.0",
        "attribution": "Base Adresse Nationale",
        "label": "Adresse",
    }
    db.executemany("INSERT INTO meta VALUES (?,?)", [(k, json.dumps(v, ensure_ascii=False)) for k, v in meta.items()])
    db.commit()
    # Checks before replacing the previous pack: every row imported, index consistent.
    n_num = db.execute("SELECT sum(length(nums)) FROM street").fetchone()[0] // NUMBER.size
    if n_num != rows or rows == 0:
        sys.exit(f"incomplete import: {n_num} numbers for {rows} rows, previous pack kept")
    db.execute("INSERT INTO fts(fts) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    os.replace(tmp, out)
    return meta


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--region", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--source-date", required=True, help="BAN batch date (Last-Modified), YYYY-MM-DD")
    ap.add_argument("files", nargs="+")
    a = ap.parse_args()
    meta = build(a.files, a.region, a.out, a.source_date)
    print(json.dumps(meta, ensure_ascii=False))


if __name__ == "__main__":
    main()
