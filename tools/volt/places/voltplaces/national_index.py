"""National lookup index places-index-<country> (kind places-index, schema 1).

A small SQLite file, independent of the detailed maps and of the per-département packs, that the app reads
first to decide which regions and packs a query concerns: administrative areas with their spelling variants,
postcodes, brands with their aliases, category words and short forms. Every table carries ISO 3166 codes so
that other countries add rows, not columns.

    python3 -m voltplaces.national_index --admin ADE-COG-CARTO.gpkg --postcodes base-officielle-codes-postaux.csv \
        --out places-index-FR.sqlite --source-date 2026-12-20

Sources (both Licence Ouverte 2.0): IGN ADMIN EXPRESS COG CARTO (communes, communes déléguées et associées,
arrondissements municipaux, départements, régions, population, centre), La Poste base officielle des codes postaux
(codes postaux, libellés d'acheminement, lieux-dits « ligne 5 »). Brands and categories: VoltNav's own tables.
"""

import argparse
import csv
import datetime
import json
import os
import re
import sqlite3

import duckdb

from .taxonomy import brand_aliases, brands, categories, category_words
from .text import fold

SCHEMA = 1

# INSEE region code -> ISO 3166-2 (2016 regions; overseas regions share their département code).
REGION_ISO = {"11": "FR-IDF", "24": "FR-CVL", "27": "FR-BFC", "28": "FR-NOR", "32": "FR-HDF", "44": "FR-GES",
              "52": "FR-PDL", "53": "FR-BRE", "75": "FR-NAQ", "76": "FR-OCC", "84": "FR-ARA", "93": "FR-PAC",
              "94": "FR-20R", "01": "FR-971", "02": "FR-972", "03": "FR-973", "04": "FR-974", "06": "FR-976"}

DDL = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
CREATE TABLE area(code TEXT PRIMARY KEY, country TEXT NOT NULL, level TEXT NOT NULL, name TEXT NOT NULL,
                  parent TEXT, region TEXT, dep TEXT, lat REAL, lon REAL, population INTEGER) WITHOUT ROWID;
CREATE TABLE area_name(folded TEXT NOT NULL, code TEXT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL);
CREATE TABLE postcode(postcode TEXT NOT NULL, country TEXT NOT NULL, code TEXT NOT NULL, label TEXT, locality TEXT,
                      lat REAL, lon REAL);
CREATE TABLE brand(key TEXT PRIMARY KEY, display TEXT NOT NULL, cat TEXT) WITHOUT ROWID;
CREATE TABLE brand_alias(folded TEXT NOT NULL, brand TEXT NOT NULL);
CREATE TABLE category(id TEXT PRIMARY KEY, grp TEXT, labels TEXT, flags TEXT) WITHOUT ROWID;
CREATE TABLE catword(word TEXT NOT NULL, cat TEXT NOT NULL);
"""

INDEXES = """
CREATE INDEX area_name_folded ON area_name(folded);
CREATE INDEX area_name_code ON area_name(code);
CREATE INDEX postcode_pc ON postcode(postcode);
CREATE INDEX postcode_code ON postcode(code);
CREATE INDEX brand_alias_folded ON brand_alias(folded);
CREATE INDEX catword_word ON catword(word);
"""

_SAINT = [(re.compile(r"\bsaint\b"), "st"), (re.compile(r"\bsainte\b"), "ste"),
          (re.compile(r"\bst\b"), "saint"), (re.compile(r"\bste\b"), "sainte")]


def name_variants(name: str) -> set[str]:
    """Folded spellings people type: as written, Saint/St both ways, without the leading article."""
    f = fold(name)
    out = {f}
    for rx, rep in _SAINT:
        for v in list(out):
            out.add(rx.sub(rep, v))
    for v in list(out):
        m = re.match(r"^(le|la|les|l) (.+)$", v)
        if m:
            out.add(m.group(2))
    return {v for v in out if v}


def dep_iso(dep: str) -> str:
    return f"FR-{dep}"


def build(admin_gpkg: str, postcodes_csv: str, out: str, source_date: str) -> dict:
    con = duckdb.connect()
    con.execute("LOAD spatial")

    def layer(name, cols):
        return con.execute(f"SELECT {cols} FROM st_read('{admin_gpkg}', layer='{name}')").fetchall()

    if os.path.exists(out):
        os.remove(out)
    db = sqlite3.connect(out)
    db.executescript(DDL)
    stats = {}
    areas, names = [], []

    def add(code, level, name, parent, region, dep, lat, lon, pop, extra=()):
        areas.append((code, "FR", level, name, parent, region, dep, lat, lon, pop))
        seen = set()
        for kind, n in [("official", name), *extra]:
            if not n:
                continue
            for v in name_variants(n):
                if (v, kind) not in seen and v not in {s for s, _ in seen}:
                    names.append((v, code, n, kind))
                    seen.add((v, kind))

    centre = "ST_Y(ST_PointOnSurface(geometrie)), ST_X(ST_PointOnSurface(geometrie))"
    for code, name, lat, lon in layer("region", f"code_insee, nom_officiel, {centre}"):
        if REGION_ISO[code].startswith("FR-97"):
            continue  # overseas: region and département are one area with one ISO code, added as a département
        add(REGION_ISO[code], "region", name, "FR", REGION_ISO[code], None, lat, lon, None)
    stats["regions"] = len(areas)
    for code, name, reg, lat, lon in layer("departement", f"code_insee, nom_officiel, code_insee_de_la_region, {centre}"):
        parent = "FR" if REGION_ISO[reg] == dep_iso(code) else REGION_ISO[reg]
        add(dep_iso(code), "departement", name, parent, REGION_ISO[reg], code, lat, lon, None,
            extra=[("code", code)])
    stats["departements"] = len(areas) - stats["regions"]
    communes = {}
    for code, name, upper, dep, reg, pop, lat, lon in layer(
            "commune", f"code_insee, nom_officiel, nom_officiel_en_majuscules, code_insee_du_departement, "
                       f"code_insee_de_la_region, population, {centre}"):
        if reg not in REGION_ISO:
            # Saint-Pierre-et-Miquelon (collectivité, ISO 3166-1 PM) has no region nor département in the COG.
            dep, region, parent = code[:3], None, "FR"
        else:
            region, parent = REGION_ISO[reg], dep_iso(dep)
        communes[code] = (dep, region)
        add(code, "commune", name, parent, region, dep, lat, lon, pop)
    for code, name, parent, nature, pop, lat, lon in layer(
            "commune_associee_ou_deleguee", f"code_insee, nom_officiel, code_insee_de_la_commune_de_rattach, nature, "
                                            f"population, {centre}"):
        dep, reg = communes[parent]
        # A delegated commune may keep the code of its parent: key it by parent and name to stay unique.
        key = f"{code}~{fold(name).replace(' ', '-')}"
        add(key, "commune_deleguee" if nature == "COMD" else "commune_associee", name, parent, reg,
            dep, lat, lon, pop)
    for code, name, parent, pop, lat, lon in layer(
            "arrondissement_municipal", f"code_insee, nom_officiel, code_insee_de_la_commune_de_rattach, population, "
                                        f"{centre}"):
        dep, reg = communes[parent]
        add(code, "arrondissement_municipal", name, parent, reg, dep, lat, lon, pop)
    stats["communes"] = len(communes)
    stats["sub_communes"] = len(areas) - stats["regions"] - stats["departements"] - len(communes)

    # Postcodes, with La Poste's own spellings (upper case, no accents) and localities as extra names.
    pcs, extra_names = [], []
    known = {a[0] for a in areas}
    with open(postcodes_csv, encoding="utf-8") as f:
        for r in csv.DictReader(f):
            code = r["code_commune_insee"]
            if code not in known:
                continue  # former communes kept by La Poste after a merger: the current commune has them too
            lat = float(r["latitude"]) if r.get("latitude") else None
            lon = float(r["longitude"]) if r.get("longitude") else None
            loc = (r.get("ligne_5") or "").strip() or None
            pcs.append((r["code_postal"], "FR", code, r["libelle_d_acheminement"], loc, lat, lon))
            for kind, n in (("laposte", r["nom_de_la_commune"]), ("acheminement", r["libelle_d_acheminement"]),
                            ("locality", loc)):
                if n:
                    for v in name_variants(n):
                        extra_names.append((v, code, n.title() if n.isupper() else n, kind))
    pcs = sorted(set(pcs), key=lambda p: tuple("" if v is None else str(v) for v in p))
    have = {(n[0], n[1]) for n in names}
    for n in extra_names:
        if (n[0], n[1]) not in have:
            names.append(n)
            have.add((n[0], n[1]))
    stats["postcodes"] = len({p[0] for p in pcs})
    stats["postcode_rows"] = len(pcs)
    stats["area_names"] = len(names)

    db.executemany(f"INSERT INTO area VALUES ({','.join('?' * 10)})", areas)
    db.executemany("INSERT INTO area_name VALUES (?,?,?,?)", names)
    db.executemany("INSERT INTO postcode VALUES (?,?,?,?,?,?,?)", pcs)
    db.executemany("INSERT INTO brand VALUES (?,?,?)", [(b.key, b.display, b.category) for b in brands().values()])
    db.executemany("INSERT INTO brand_alias VALUES (?,?)", sorted(brand_aliases().items()))
    db.executemany("INSERT INTO category VALUES (?,?,?,?)",
                   [(c.id, c.group, json.dumps(c.labels, ensure_ascii=False), c.flags) for c in categories().values()])
    db.executemany("INSERT INTO catword VALUES (?,?)", [(w, c) for w, cs in category_words().items() for c in cs])
    stats["brands"] = len(brands())
    stats["brand_aliases"] = len(brand_aliases())
    stats["catwords"] = db.execute("SELECT count(*) FROM catword").fetchone()[0]
    db.executescript(INDEXES)
    meta = {
        "kind": "places-index", "schema": str(SCHEMA), "country": "FR", "source_date": source_date,
        "generated": datetime.date.today().isoformat(),
        "license": "etalab-2.0 AND Apache-2.0",
        "attribution": "Communes, départements, régions : IGN ADMIN EXPRESS (Licence Ouverte 2.0). "
                       "Codes postaux : La Poste, base officielle des codes postaux (Licence Ouverte 2.0).",
        "sources": json.dumps([
            {"name": "IGN ADMIN EXPRESS COG CARTO", "license": "etalab-2.0", "file": os.path.basename(admin_gpkg)},
            {"name": "La Poste, base officielle des codes postaux", "license": "etalab-2.0",
             "file": os.path.basename(postcodes_csv)},
            {"name": "VoltNav brands and categories", "license": "Apache-2.0"}], ensure_ascii=False),
    }
    db.executemany("INSERT INTO meta VALUES (?,?)", sorted(meta.items()))
    db.commit()
    db.execute("VACUUM")
    db.close()
    stats["bytes"] = os.path.getsize(out)
    return stats


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--admin", required=True, help="ADMIN EXPRESS COG CARTO GeoPackage (WGS84)")
    ap.add_argument("--postcodes", required=True, help="La Poste base officielle des codes postaux, CSV (UTF-8)")
    ap.add_argument("--out", required=True)
    ap.add_argument("--source-date", required=True)
    a = ap.parse_args()
    print(json.dumps(build(a.admin, a.postcodes, a.out, a.source_date), indent=1))


if __name__ == "__main__":
    main()
