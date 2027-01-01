#!/usr/bin/env python3
"""Build prototype VoltNav Places packs (one SQLite file per département) from the benchmark tables.

Usage: build_pack.py OUT_DIR/bench.duckdb PACK_DIR [DEP ...]

The pack contains NO OpenStreetMap data (ODbL separation): only Overture Places (CDLA-Permissive-2.0 /
Apache-2.0 / CC0 per source) and SIRENE (Licence Ouverte 2.0). Duplicates between OSM and the pack are removed on
the device, at query time, and no OSM-derived field is stored. flags: 2 = confirmed by an active SIRENE
establishment, 4 = Overture confidence < 0.5 (kept only thanks to SIRENE), 8 = SIRENE only. Schema: see docs/volt/reviews/GLOBAL_REVIEW_PLACES.md §6.
"""
import json
import os
import re
import sqlite3
import sys
import time
import unicodedata

import duckdb

SCHEMA_VERSION = 1
SMALL = {"de", "du", "des", "la", "le", "les", "et", "a", "au", "aux", "en", "l", "d", "sur", "sous"}
LEGAL = re.compile(r"\b(SARL|SAS|SASU|EURL|SA|SNC|SELARL|SCI|SCM|EARL|ETS)\b\.?", re.I)

# Letters without a decomposition, as NormalizeAndSimplifyString writes them on the phone.
LETTERS = str.maketrans({"œ": "oe", "æ": "ae", "ß": "ss", "ø": "o", "ł": "l", "đ": "d", "ı": "i"})


def fold(s: str) -> str:
    """Search folding: lower case, no diacritics, punctuation to spaces. Same function on device (Kotlin)."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.translate(LETTERS)
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    return " ".join({"st": "saint", "ste": "sainte"}.get(t, t) for t in s.split())


def nice(s: str) -> str:
    """Title-case an upper-case SIRENE name for display; legal forms dropped."""
    s = LEGAL.sub(" ", s or "").strip(" -")
    if s != s.upper():
        return re.sub(r"\s+", " ", s)
    words = re.split(r"(\s+|-|')", s.lower())
    out = [w if (w in SMALL and i) else w[:1].upper() + w[1:] for i, w in enumerate(words)]
    return re.sub(r"\s+", " ", "".join(out)).strip()


def build(con, dep, path, sources_meta):
    if os.path.exists(path):
        os.remove(path)
    db = sqlite3.connect(path)
    db.executescript("""
      PRAGMA page_size = 4096; PRAGMA journal_mode = OFF;
      CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
      CREATE TABLE place(id INTEGER PRIMARY KEY, sid TEXT NOT NULL, name TEXT NOT NULL, grp TEXT, cat TEXT,
                         label TEXT, lat REAL, lon REAL, cell INTEGER, address TEXT, city TEXT, sources TEXT,
                         conf REAL, flags INTEGER, updated INTEGER);
      CREATE TABLE synonym(variant TEXT PRIMARY KEY, canonical TEXT NOT NULL) WITHOUT ROWID;
      CREATE TABLE source(place INTEGER, src TEXT, src_id TEXT, license TEXT, updated INTEGER);
      CREATE TABLE name(place INTEGER, kind TEXT, name TEXT);
      CREATE VIRTUAL TABLE fts USING fts5(names, city, cat, content='', contentless_delete=1,
                                          tokenize='unicode61 remove_diacritics 2', prefix='2 3');
      CREATE VIRTUAL TABLE tri USING fts5(names, content='', contentless_delete=1, tokenize='trigram');
    """)
    # Overture v2 records of this département, with their best SIRENE match, then unmatched SIRENE records.
    ov = con.execute(f"""
      SELECT o.id, o.name, o.grp, o.cat, o.lat, o.lon, o.conf, o.in_osm, o.in_sirene, o.datasets, o.updated,
             o.commune_nom, o.addresses[1].freeform, o.names.common,
             s.id, s.name, s.enseigne, s.denom_ul, s.street, s.updated
      FROM overture_v2 o LEFT JOIN m_overture_sirene m ON m.a_id = o.id LEFT JOIN sirene s ON s.id = m.b_id
      WHERE o.dep = '{dep}'""").fetchall()
    used_sirene = set()
    seen = {}  # (folded name, cell) -> place id, collapses duplicates inside Overture
    pid = 0
    t0 = time.time()

    def cell_of(lat, lon):
        return int((lat + 90) * 200) * 100000 + int((lon + 180) * 200)  # ~0.005 degree cells (~550 x 360 m)

    for (oid, name, grp, cat, lat, lon, conf, in_osm, in_sir, datasets, upd, city, addr, common,
         sid, sname, ens, denom, street, supd) in ov:
        key = (fold(name), round(lat, 3), round(lon, 3))
        if key in seen:
            db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (seen[key], "overture", oid, "see meta",
                                                                  int(upd.timestamp()) if upd else None))
            continue
        pid += 1
        seen[key] = pid
        # No OSM-derived information goes into the pack (in_osm is never stored).
        flags = (2 if in_sir else 0) | (4 if conf is not None and conf < 0.5 else 0)
        db.execute("INSERT INTO place VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                   (pid, f"ov:{oid}", name, grp, cat, label_of(cat), lat, lon, cell_of(lat, lon), addr or street,
                    city, "Overture + Sirene" if sid else "Overture", conf, flags,
                    int(upd.timestamp()) if upd else None))
        lic = "+".join(datasets)
        db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (pid, "overture", oid, lic,
                                                              int(upd.timestamp()) if upd else None))
        names = [("primary", name)]
        for alt in (common or {}).values():
            names.append(("alt", alt))
        if sid:
            used_sirene.add(sid)
            db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (pid, "sirene", sid, "Licence Ouverte 2.0",
                                                                  int(supd.timestamp()) if supd else None))
            for n in {sname, ens, denom} - {None}:
                names.append(("legal", nice(n)))
        index(db, pid, names, city, cat)

    sir = con.execute(f"""SELECT id, name, grp, cat, lat, lon, street, commune_nom, updated, enseigne, denom_ul
                         FROM sirene WHERE dep = '{dep}'""").fetchall()
    for sid, sname, grp, cat, lat, lon, street, city, supd, ens, denom in sir:
        if sid in used_sirene:
            continue
        pid += 1
        db.execute("INSERT INTO place VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                   (pid, f"sirene:{sid}", nice(sname), grp, cat, label_of(cat), lat, lon, cell_of(lat, lon), street,
                    city, "Sirene", None, 8, int(supd.timestamp()) if supd else None))
        db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (pid, "sirene", sid, "Licence Ouverte 2.0",
                                                              int(supd.timestamp()) if supd else None))
        names = [("primary", nice(sname))] + [("legal", nice(n)) for n in {ens, denom} - {None, sname}]
        index(db, pid, names, city, cat)

    db.execute("CREATE INDEX place_cell ON place(cell)")
    db.execute("CREATE INDEX source_place ON source(place)")
    db.execute("CREATE INDEX name_place ON name(place)")
    db.executemany("INSERT OR IGNORE INTO synonym VALUES (?,?)", synonyms())
    meta = {"schema": SCHEMA_VERSION, "region": f"FR-{dep}", "generated": time.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "places": pid, "sources": sources_meta, "license": PACK_LICENSE, "attribution": ATTRIBUTION,
            "unverified_label": "à vérifier"}
    db.executemany("INSERT INTO meta VALUES (?,?)", [(k, json.dumps(v, ensure_ascii=False)) for k, v in meta.items()])
    db.commit()
    db.execute("INSERT INTO fts(fts) VALUES ('optimize')")
    db.execute("INSERT INTO tri(tri) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    return pid, time.time() - t0


# French search words per category (Overture taxonomy key fragments, NAF codes). Prototype list, to be completed.
CAT_FR = {
    "pharmacy": "pharmacie", "47.73": "pharmacie", "bakery": "boulangerie", "10.71": "boulangerie patisserie",
    "patisserie": "patisserie", "butcher": "boucherie", "47.22": "boucherie", "10.13": "charcuterie boucherie",
    "supermarket": "supermarche", "grocery": "epicerie supermarche", "47.11": "supermarche epicerie superette",
    "convenience": "superette epicerie", "restaurant": "restaurant", "56.10A": "restaurant",
    "fast_food": "restauration rapide fast food", "56.10C": "restauration rapide snack", "kebab": "kebab",
    "pizza": "pizza pizzeria", "burger": "burger", "bar": "bar", "56.30": "bar cafe", "coffee": "cafe",
    "cafe": "cafe", "hotel": "hotel", "55.10": "hotel", "55.30": "camping", "campground": "camping",
    "bed_and_breakfast": "chambre d hotes", "bank": "banque", "64.19": "banque", "post_office": "poste",
    "53.10": "poste", "hair": "coiffeur coiffure", "96.02A": "coiffeur coiffure", "beauty": "institut beaute",
    "96.02B": "institut beaute", "car_repair": "garage", "automotive": "garage auto", "45.20": "garage",
    "fueling": "station service carburant essence", "47.30": "station service carburant essence",
    "car_wash": "lavage auto", "car_dealer": "concessionnaire", "45.11": "concessionnaire",
    "movie_theater": "cinema", "59.14": "cinema", "museum": "musee", "91.02": "musee", "gym": "salle de sport",
    "93.13": "salle de sport", "flower": "fleuriste", "47.76": "fleuriste jardinerie", "tobacco": "tabac",
    "47.26": "tabac", "veterinar": "veterinaire", "75.00": "veterinaire", "dentist": "dentiste",
    "dental": "dentiste", "doctor": "medecin", "hospital": "hopital", "86.10": "hopital clinique",
    "optician": "opticien", "47.78A": "opticien", "clothing": "vetements", "47.71": "vetements",
    "hardware": "bricolage", "47.52": "bricolage quincaillerie", "pet_store": "animalerie",
}


# Display label per category (same keys as CAT_FR, first match wins).
LABEL_FR = {
    "pharmacy": "Pharmacie", "47.73": "Pharmacie", "bakery": "Boulangerie", "10.71": "Boulangerie-pâtisserie",
    "patisserie": "Pâtisserie", "butcher": "Boucherie", "47.22": "Boucherie", "10.13": "Charcuterie",
    "supermarket": "Supermarché", "grocery": "Épicerie", "47.11": "Supérette", "convenience": "Supérette",
    "kebab": "Kebab", "pizza": "Pizzeria", "burger": "Burger", "fast_food": "Restauration rapide",
    "56.10C": "Restauration rapide", "restaurant": "Restaurant", "56.10A": "Restaurant", "bar": "Bar",
    "56.30": "Bar, café", "coffee": "Café", "cafe": "Café", "hotel": "Hôtel", "55.10": "Hôtel", "55.30": "Camping",
    "campground": "Camping", "bed_and_breakfast": "Chambre d'hôtes", "bank": "Banque", "64.19": "Banque",
    "post_office": "Poste", "53.10": "Poste", "hair": "Coiffeur", "96.02A": "Coiffeur", "beauty": "Institut de beauté",
    "96.02B": "Institut de beauté", "car_repair": "Garage", "automotive": "Garage", "45.20": "Garage",
    "fueling": "Station-service", "47.30": "Station-service", "car_wash": "Lavage auto",
    "car_dealer": "Concessionnaire", "45.11": "Concessionnaire", "movie_theater": "Cinéma", "59.14": "Cinéma",
    "museum": "Musée", "91.02": "Musée", "gym": "Salle de sport", "93.13": "Salle de sport", "flower": "Fleuriste",
    "47.76": "Fleuriste", "tobacco": "Tabac", "47.26": "Tabac", "veterinar": "Vétérinaire", "75.00": "Vétérinaire",
    "dentist": "Dentiste", "dental": "Dentiste", "doctor": "Médecin", "hospital": "Hôpital", "86.10": "Hôpital",
    "optician": "Opticien", "47.78A": "Opticien", "clothing": "Vêtements", "47.71": "Vêtements",
    "hardware": "Bricolage", "47.52": "Bricolage", "pet_store": "Animalerie",
}
PACK_LICENSE = ("Pack: ODbL 1.0 (database), contents: Overture Maps Places (CDLA-Permissive-2.0, Apache-2.0 for "
                "Foursquare records, CC0-1.0 for AllThePlaces records) and Base Sirene INSEE (Licence Ouverte 2.0). "
                "No OpenStreetMap data.")
ATTRIBUTION = "© Overture Maps Foundation (overturemaps.org/attribution) · Source : INSEE, base Sirene"


def label_of(cat):
    for k, v in LABEL_FR.items():
        if k in (cat or ""):
            return v
    return "Commerce ou service"


def synonyms():
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "brand_synonyms.tsv")
    rows = []
    for line in open(path, encoding="utf-8"):
        if not line.strip() or line.startswith("#"):
            continue
        canonical, variants = line.rstrip("\n").split("\t")
        rows += [(fold(v), fold(canonical)) for v in variants.split("|") if fold(v) != fold(canonical)]
    return rows


def index(db, pid, names, city, cat):
    uniq = []
    for kind, n in names:
        if n and fold(n) not in {fold(u) for _, u in uniq}:
            uniq.append((kind, n))
    db.executemany("INSERT INTO name VALUES (?,?,?)", [(pid, k, n) for k, n in uniq])
    folded = " | ".join(fold(n) for _, n in uniq)
    catwords = fold((cat or "").replace("_", " ")) + " " + " ".join(v for k, v in CAT_FR.items() if k in (cat or ""))
    db.execute("INSERT INTO fts(rowid, names, city, cat) VALUES (?,?,?,?)", (pid, folded, fold(city or ""), catwords))
    db.execute("INSERT INTO tri(rowid, names) VALUES (?,?)", (pid, folded))


def main():
    src, out, *deps = sys.argv[1:]
    deps = deps or ["80", "62"]
    os.makedirs(out, exist_ok=True)
    con = duckdb.connect(src, read_only=True)
    sources_meta = [
        {"name": "Overture Maps Places", "release": "2026-11-18.0",
         "license": "CDLA-Permissive-2.0 (most sources), Apache-2.0 (Foursquare), CC0-1.0 (AllThePlaces)",
         "attribution": "© Overture Maps Foundation, https://docs.overturemaps.org/attribution"},
        {"name": "Base Sirene (INSEE)", "release": "2026-12-01 / géolocalisation 2026-11",
         "license": "Licence Ouverte 2.0", "attribution": "Source : INSEE, base Sirene, mise à jour du 01/12/2026"},
    ]
    for dep in deps:
        path = os.path.join(out, f"places-FR-{dep}.sqlite")
        n, dt = build(con, dep, path, sources_meta)
        print(f"FR-{dep}: {n} places, {os.path.getsize(path) / 1e6:.1f} MB, built in {dt:.1f} s")


if __name__ == "__main__":
    main()
