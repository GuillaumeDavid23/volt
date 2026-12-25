#!/usr/bin/env python3
"""The packs, their builders, the engine and the app agree: schemas, tables and search folding.

A pack stays on the phones for months. data/test_data/volt/*-6.1.sqlite are packs of the 6.1 formats, written by their
real builders and read by the volt_*_tests.cpp of the engine: never write them again once 6.1 is delivered. When a
format changes, keep them, raise the schema and add a file (addresses: `pack_contract_test.py write <file>`).
"""
import csv
import gzip
import pathlib
import re
import sqlite3
import sys
import tempfile
import types
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
sys.path[:0] = [str(ROOT / "tools/volt/addresses"), str(ROOT / "tools/volt/places")]
sys.modules.setdefault("duckdb", types.ModuleType("duckdb"))  # only reads the sources of a real pack

import build_ban_pack  # noqa: E402
import build_pack  # noqa: E402

FROZEN = ROOT / "data/test_data/volt/addresses-6.1.sqlite"
VOLT = ROOT / "libs/search/volt"
TESTS = ROOT / "libs/search/search_tests"
KOTLIN = ROOT / "android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackManifest.kt"

# Invented streets: number, repetition, street, commune, postcode, commune code, position type, latitude, longitude.
ROWS = [
    (1, "", "Rue de l'Église", "Essai-sur-Mer", "99001", "99001", "entrée", 50.100001, 1.500001),
    (1, "bis", "Rue de l'Église", "Essai-sur-Mer", "99001", "99001", "segment", 50.1002, 1.5002),
    (12, "", "Rue de l'Église", "Essai-sur-Mer", "99001", "99001", "entrée", 50.1010, 1.5010),
    (7, "", "Av du Général Œuvrard", "Essai-sur-Mer", "99001", "99001", "entrée", 50.1100, 1.5100),
    (3, "", "Hauptstraße", "Ste-Preuve", "99002", "99002", "parcelle", 50.2000, 1.6000),
]


def write_pack(out):
    fields = ["numero", "rep", "nom_voie", "nom_commune", "code_postal", "code_insee", "type_position", "lat", "lon"]
    empty = {"id_fantoir": "", "code_insee_ancienne_commune": "", "nom_ancienne_commune": "", "nom_ld": "", "alias": ""}
    with tempfile.TemporaryDirectory() as tmp:
        source = pathlib.Path(tmp) / "adresses-99.csv.gz"
        with gzip.open(source, "wt", encoding="utf-8", newline="") as f:
            w = csv.DictWriter(f, [*fields, *empty], delimiter=";")
            w.writeheader()
            w.writerows({**empty, **dict(zip(fields, r))} for r in ROWS)
        build_ban_pack.build([str(source)], "FR-99", str(out), "2026-12-01")


def content(path):
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        tables = [n for n, in db.execute(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'fts_%' ORDER BY name")]
        found = {t: db.execute(f"SELECT * FROM {t} ORDER BY 1").fetchall() for t in tables if t != "fts"}
        found["meta"] = [r for r in found["meta"] if r[0] != "generated"]
        # The folded words are not kept in the file: ask for each of them.
        for w in ("rue", "eglise", "avenue", "oeuvrard", "hauptstrasse", "sainte", "99002"):
            found[w] = db.execute("SELECT rowid FROM fts WHERE fts MATCH ? ORDER BY rowid", (w,)).fetchall()
        return found
    finally:
        db.close()


def columns(sql):
    """Table -> column names, from the statements that create them."""
    found = {}
    for table, body in re.findall(r"CREATE TABLE (\w+)\((.*?)\)(?: WITHOUT ROWID)?;", sql, re.S):
        found[table] = [c.split()[0] for c in body.split(",")]
    for table, body in re.findall(r"CREATE VIRTUAL TABLE (\w+) USING fts5\((.*?)\);", sql, re.S):
        body = re.sub(r"\s+", " ", body)
        found[table] = sorted(p.strip() for p in re.split(r", ?(?=\w)", body))
    return found


def number(path, name):
    return int(re.search(rf"{name} = (\d+);", (VOLT / path).read_text())[1])


class PackContractTest(unittest.TestCase):
    def test_the_app_the_engine_and_the_builders_name_the_same_schemas(self):
        kinds = {k: {int(n) for n in re.findall(r"(\d+)L", v)} for k, v in
                 re.findall(r'^    \w+\("([\w-]+)", (?:setOf\((.*?)\)|emptySet\(\))\)', KOTLIN.read_text(), re.M)}
        self.assertEqual({number("addresses.hpp", "kSchemaVersion")}, kinds["addresses"])
        places = range(number("places.hpp", "kMinSchemaVersion"), number("places.hpp", "kSchemaVersion") + 1)
        self.assertEqual(set(places), kinds["places"])
        self.assertLessEqual(kinds["places-osm"], set(places))
        self.assertIn(build_ban_pack.SCHEMA, kinds["addresses"])
        self.assertIn(build_pack.SCHEMA_VERSION, kinds["places"])
        manifest = re.search(r"const val SCHEMA = (\d+)L", KOTLIN.read_text())[1]
        for tool in ("make_manifest.py", "make_catalog.py"):
            written = re.findall(r'"schema": (\d+)', (ROOT / "tools/volt/packs" / tool).read_text())
            self.assertEqual({manifest}, set(written), tool)

    def test_the_builders_fold_the_names_as_the_phone_does(self):
        cases = re.findall(r'FoldForSearch\("(.*?)"\), "(.*?)"', (TESTS / "volt_places_tests.cpp").read_text())
        self.assertGreater(len(cases), 10)
        for text, folded in cases:
            self.assertEqual(folded, build_pack.fold(text))
            self.assertEqual(folded, build_ban_pack.fold(text))

    def test_the_engine_is_tested_on_the_tables_that_the_builders_write(self):
        for builder, test in ((build_ban_pack, "volt_addresses_tests.cpp"), (build_pack, "volt_places_tests.cpp")):
            written = columns(pathlib.Path(builder.__file__).read_text())
            tested = columns((TESTS / test).read_text().split("R\"(", 1)[1].split(")\"", 1)[0])
            self.assertGreaterEqual(len(written), 4)
            for table in written.keys() & tested.keys():
                self.assertEqual(written[table], tested[table], f"{test}: {table}")
            self.assertLessEqual(written.keys() - {"source"}, tested.keys())

    def test_the_builder_still_writes_the_format_of_the_packs_on_the_phones(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = pathlib.Path(tmp) / "pack.sqlite"
            write_pack(out)
            self.assertEqual(content(FROZEN), content(out))


if __name__ == "__main__":
    if sys.argv[1:2] == ["write"]:
        write_pack(sys.argv[2])
    else:
        unittest.main()
