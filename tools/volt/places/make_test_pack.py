#!/usr/bin/env python3
"""Writes the small places pack of libs/search/search_tests/volt_places_tests.cpp to a file.

The iOS workflow puts it in the app of the simulator, to check that the SQLite built into the app reads the pack
schema (FTS5, contentless_delete, trigram). Usage: make_test_pack.py <out.sqlite>. Needs SQLite 3.43 or later.
"""
import pathlib
import re
import sqlite3
import sys

TEST = pathlib.Path(__file__).resolve().parents[3] / "libs/search/search_tests/volt_places_tests.cpp"

if __name__ == "__main__":
    out = pathlib.Path(sys.argv[1])
    if sqlite3.sqlite_version_info < (3, 43):
        sys.exit(f"SQLite {sqlite3.sqlite_version} cannot write contentless_delete tables")
    make_pack = TEST.read_text(encoding="utf-8").split("std::string MakePack(", 1)[1]
    schema = re.search(r'R"\((.*?)\)"', make_pack, re.S).group(1)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.unlink(missing_ok=True)
    db = sqlite3.connect(out)
    db.executescript(schema)
    db.executemany("INSERT INTO meta VALUES (?, ?)", [("region", '"FR-80"'), ("schema", "1")])
    db.commit()
    db.close()
