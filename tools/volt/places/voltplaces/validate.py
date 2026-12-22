"""Refuse a faulty generation before it can replace a published one.

python3 -m voltplaces.validate NEW_DIR [--previous PUBLISHED_DIR] [--corpus CORPUS.tsv] [--accept-change]

Exit code 0 only when every pack of NEW_DIR passes. The publication chain must not publish on a non-zero code.
"""
from __future__ import annotations

import argparse
import glob
import json
import os
import sqlite3
import sys

REQUIRED_META = ("kind", "schema", "region", "mwm", "version", "source_date", "places", "license", "attribution")
REQUIRED_TABLES = ("meta", "place", "source", "name", "synonym", "fts", "tri", "ref", "attr", "category", "alias", "geo")
MAX_CHANGE = 0.15


def _meta(db) -> dict:
    return {k: json.loads(v) for k, v in db.execute("SELECT key, value FROM meta")}


def check_pack(path: str, previous: str | None, accept_change: bool) -> list[str]:
    errors = []
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            return [f"{path}: integrity_check failed"]
        tables = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type IN ('table')")}
        errors += [f"{path}: missing table {t}" for t in REQUIRED_TABLES if t not in tables]
        meta = _meta(db)
        errors += [f"{path}: missing meta {k}" for k in REQUIRED_META if meta.get(k) in (None, "")]
        if meta.get("schema") != 2:
            errors.append(f"{path}: schema {meta.get('schema')} != 2")
        n = db.execute("SELECT count(*) FROM place").fetchone()[0]
        if n != meta.get("places"):
            errors.append(f"{path}: meta.places {meta.get('places')} != {n} rows")
        if n == 0:
            errors.append(f"{path}: empty pack")
        dup = db.execute("SELECT count(*) - count(DISTINCT sid) FROM place").fetchone()[0]
        if dup:
            errors.append(f"{path}: {dup} duplicated stable ids")
        bad = db.execute("SELECT count(*) FROM place WHERE lat IS NULL OR lon IS NULL OR lat NOT BETWEEN -90 AND 90 "
                         "OR lon NOT BETWEEN -180 AND 180 OR name = ''").fetchone()[0]
        if bad:
            errors.append(f"{path}: {bad} places without valid name or position")
        if meta.get("kind") == "places":
            osm = db.execute("SELECT count(*) FROM ref WHERE ns = 'osm'").fetchone()[0]
            if osm:
                errors.append(f"{path}: {osm} OpenStreetMap references in the non-ODbL core file")
        if previous and os.path.exists(previous):
            old = sqlite3.connect(f"file:{previous}?mode=ro", uri=True)
            m = old.execute("SELECT count(*) FROM place").fetchone()[0]
            old_ids = {r[0] for r in old.execute("SELECT sid FROM place")}
            old.close()
            if m and abs(n - m) / m > MAX_CHANGE and not accept_change:
                errors.append(f"{path}: {n} places vs {m} published ({(n - m) / m:+.0%}), limit ±{MAX_CHANGE:.0%}")
            new_ids = {r[0] for r in db.execute("SELECT sid FROM place")}
            aliased = {r[0] for r in db.execute("SELECT old FROM alias")}
            lost = old_ids - new_ids - aliased
            # A place may leave the pack (closed for good, or moved to another zone) but not massively.
            if old_ids and len(lost) / len(old_ids) > MAX_CHANGE and not accept_change:
                errors.append(f"{path}: {len(lost)} published ids disappear without alias")
    finally:
        db.close()
    return errors


def check_pairs(packs: list[str]) -> list[str]:
    """The ODbL layer of a zone must come from the same generation as its core (same meta.build)."""
    errors = []
    by_name = {os.path.basename(p): p for p in packs}
    for name, path in by_name.items():
        if not name.startswith("places-osm-"):
            continue
        core = by_name.get(name.replace("places-osm-", "places-", 1))
        if core is None:
            errors.append(f"{path}: ODbL layer without its core pack")
            continue
        builds = []
        for p in (core, path):
            db = sqlite3.connect(f"file:{p}?mode=ro", uri=True)
            try:
                builds.append(_meta(db).get("build"))
            finally:
                db.close()
        # Packs before q3h carry no build id: nothing to compare, accepted as before.
        if builds[0] != builds[1]:
            errors.append(f"{path}: build {builds[1]} != core build {builds[0]}")
    return errors


def check_corpus(packs_dir: str, corpus: str, min_top5: float = 0.8) -> list[str]:
    from .corpus import hit, load  # noqa: PLC0415
    from .search import Engine  # noqa: PLC0415
    eng = Engine.from_dir(packs_dir)
    rows = load(corpus)
    ok = sum(any(hit(r, s) for r in eng.search(s["q"], s["ulat"], s["ulon"], limit=5)) for s in rows)
    if rows and ok / len(rows) < min_top5:
        return [f"corpus {corpus}: top5 {ok}/{len(rows)} below {min_top5:.0%}"]
    return []


def main(argv=None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("new_dir")
    ap.add_argument("--previous")
    ap.add_argument("--corpus")
    ap.add_argument("--accept-change", action="store_true")
    a = ap.parse_args(argv)
    errors = []
    packs = sorted(glob.glob(os.path.join(a.new_dir, "places-*.sqlite")))
    if not packs:
        errors.append(f"no pack in {a.new_dir}")
    for p in packs:
        prev = os.path.join(a.previous, os.path.basename(p)) if a.previous else None
        errors += check_pack(p, prev, a.accept_change)
    errors += check_pairs(packs)
    if a.corpus and not errors:
        errors += check_corpus(a.new_dir, a.corpus)
    for e in errors:
        print("REFUSED", e)
    print("OK" if not errors else f"{len(errors)} error(s)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
