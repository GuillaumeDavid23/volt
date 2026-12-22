"""Pack writers (format: docs/volt/places/PACK_FORMAT.md, schéma 2).

places-<zone>.sqlite      kind "places": Overture Places + SIRENE + prix-carburants (+ links to IRVE stations).
                          No OpenStreetMap-derived value anywhere in this file.
places-osm-<zone>.sqlite  kind "places-osm": ODbL 1.0, OSM-only places, OSM facts (hours, access...) keyed by the
                          stable vn id, car access points. Optional: the core file works alone.
Schema 2 keeps every schema-1 table and column with the same meaning, so a schema-1 reader that accepts the number
keeps working; new tables are additive.
"""
from __future__ import annotations

import json
import os
import sqlite3
import time
from collections import defaultdict

from .match import dist_m
from .taxonomy import brand_aliases, brands, categories, category_words
from .text import fold

SCHEMA = 2
# flags (schema 1 values kept: 2, 4, 8)
F_OFFICIAL = 2          # confirmed by an official open register (SIRENE active, prix-carburants)
F_LOW_CONF = 4          # Overture confidence < 0.5, kept thanks to a register
F_REGISTRY_ONLY = 8     # only known from SIRENE (position = geocoded address)
F_UNCERTAIN = 16        # sources disagree on whether it is open (shown as "possibly closed")
F_TEMP_CLOSED = 32
F_STALE = 64            # not seen in the latest sources, kept during the grace period
F_GENERIC_NAME = 128    # no real name known: the name is the category label
F_OSM_ONLY = 256        # places-osm file: known only from OpenStreetMap

CORE_LICENSE = "cdla-permissive-2.0 AND apache-2.0 AND etalab-2.0"
CORE_ATTRIBUTION = ("© Overture Maps Foundation (overturemaps.org/attribution) · Source : INSEE, base Sirene · "
                    "Ministère de l'Économie, prix des carburants · transport.data.gouv.fr, IRVE · DILA, annuaire service-public.fr")
OSM_ATTRIBUTION = "© les contributeurs d'OpenStreetMap, ODbL 1.0"
LAPOSTE_ATTRIBUTION = "Horaires : La Poste, ODbL 1.0 (data.laposte.fr)"


# Overture Places upstream sources: licence and attribution line as published on docs.overturemaps.org/attribution
# (read 20/12/2026). Only the providers present in a pack are listed in its meta.
OVERTURE_UPSTREAM = {
    "meta": ("CDLA-Permissive-2.0", "Data from Meta."), "Microsoft": ("CDLA-Permissive-2.0", "Data from Microsoft."),
    "PinMeTo": ("CDLA-Permissive-2.0", "Data from PinMeTo."), "DAC": ("CDLA-Permissive-2.0", "Data from DAC."),
    "BrightQuery": ("CDLA-Permissive-2.0", "Data from BrightQuery."), "Uberall": ("CDLA-Permissive-2.0", "Data from Uberall."),
    "OpenTravel": ("CDLA-Permissive-2.0", "Data from OpenTravel Alliance."), "Krick": ("CDLA-Permissive-2.0", "Data from Krick."),
    "RenderSEO": ("CDLA-Permissive-2.0", "Data from RenderSEO."), "Birdeye": ("CDLA-Permissive-2.0", "Data from Birdeye."),
    "Foursquare": ("Apache-2.0", "Copyright 2024 Foursquare Labs, Inc. All rights reserved. Foursquare data was "
                                 "transformed to the Overture schema."),
    "AllThePlaces": ("CC0-1.0", "Data from AllThePlaces."),
}


def _overture_upstream(places) -> list[dict]:
    seen = set()
    for p in places:
        s = p.get("sources") or ""
        if "Overture (" in s:
            seen |= {x.strip() for x in s.split("Overture (", 1)[1].split(")", 1)[0].split(",")}
    return [{"name": f"Overture / {k}", "license": OVERTURE_UPSTREAM[k][0], "attribution": OVERTURE_UPSTREAM[k][1]}
            for k in sorted(seen) if k in OVERTURE_UPSTREAM]


def _attr_value(v):
    return json.dumps(v, ensure_ascii=False) if isinstance(v, (list, dict)) else v

_DDL = """
PRAGMA page_size = 4096; PRAGMA journal_mode = OFF; PRAGMA synchronous = OFF;
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
CREATE TABLE place(id INTEGER PRIMARY KEY, sid TEXT NOT NULL, name TEXT NOT NULL, grp TEXT, cat TEXT, label TEXT,
                   lat REAL, lon REAL, cell INTEGER, address TEXT, city TEXT, sources TEXT, conf REAL,
                   flags INTEGER, updated INTEGER,
                   brand TEXT, postcode TEXT, citycode TEXT, phone TEXT, website TEXT, status TEXT, hours TEXT);
CREATE TABLE source(place INTEGER, src TEXT, src_id TEXT, license TEXT, updated INTEGER);
CREATE TABLE name(place INTEGER, kind TEXT, name TEXT);
CREATE TABLE synonym(variant TEXT PRIMARY KEY, canonical TEXT NOT NULL) WITHOUT ROWID;
CREATE TABLE ref(place INTEGER, ns TEXT, id TEXT);
CREATE TABLE attr(sid TEXT, key TEXT, value TEXT, src TEXT, updated INTEGER);
CREATE TABLE category(id TEXT PRIMARY KEY, grp TEXT, labels TEXT, flags TEXT) WITHOUT ROWID;
CREATE TABLE catword(word TEXT, cat TEXT);
CREATE TABLE alias(old TEXT PRIMARY KEY, new TEXT) WITHOUT ROWID;
CREATE TABLE commune(code TEXT, name TEXT, folded TEXT, lat REAL, lon REAL, population INTEGER, kind TEXT);
CREATE VIRTUAL TABLE geo USING rtree(id, minlat, maxlat, minlon, maxlon);
CREATE VIRTUAL TABLE fts USING fts5(names, city, cat, content='', contentless_delete=1,
                                    tokenize='unicode61 remove_diacritics 2', prefix='2 3');
CREATE VIRTUAL TABLE tri USING fts5(names, content='', contentless_delete=1, tokenize='trigram');
"""


def cell_of(lat: float, lon: float) -> int:
    return int((lat + 90) * 200) * 100000 + int((lon + 180) * 200)


def _catwords(cat: str) -> str:
    c = categories().get(cat)
    if not c:
        return ""
    # French label and synonyms only: the other languages are in `catword` (one row per word, not per place),
    # which keeps the full-text index small (all languages per place doubled its size).
    words = [fold(x) for x in [c.labels["fr"], *c.synonyms]]
    return " ".join(dict.fromkeys(w for w in words if w))


def _common(db, zone, mwm, kind, license_, attribution, day, source_date, count, sources):
    db.executemany("INSERT OR IGNORE INTO synonym VALUES (?,?)",
                   [(a, k) for a, k in brand_aliases().items() if a != k])
    db.executemany("INSERT INTO category VALUES (?,?,?,?)",
                   [(c.id, c.group, json.dumps(c.labels, ensure_ascii=False), c.flags) for c in categories().values()])
    db.executemany("INSERT INTO catword VALUES (?,?)", [(w, c) for w, cs in category_words().items() for c in cs])
    meta = {"kind": kind, "schema": SCHEMA, "format_schema": SCHEMA, "region": zone, "zones": [zone], "mwm": mwm,
            "version": day, "source_date": source_date, "generated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "places": count, "sources": sources, "license": license_, "attribution": attribution,
            "unverified_label": "à vérifier", "possibly_closed_label": "fermeture possible",
            "stale_label": "non confirmé récemment", "lang": "fr"}
    db.executemany("INSERT INTO meta VALUES (?,?)", [(k, json.dumps(v, ensure_ascii=False)) for k, v in meta.items()])


def _build_meta(db, build):
    # One id per generation, written in the core and in its ODbL layer: a reader pairs the two files of a zone only
    # when they carry the same id (an ODbL layer from another generation may point at ids the core no longer has).
    if build:
        db.execute("INSERT INTO meta VALUES ('build', ?)", (json.dumps(build),))


def _index(db, pid, p, label):
    names = []
    for n in p["names"]:
        if n and fold(n) not in {fold(x) for x in names}:
            names.append(n)
    brand_name = None
    if p.get("brand") and p["brand"] in brands():
        d = brands()[p["brand"]].display
        if fold(d) not in {fold(x) for x in names}:
            names.append(d)
            brand_name = d
    # Only the brand's own display name is labelled brand: a sign name from SIRENE is an alternative name.
    db.executemany("INSERT INTO name VALUES (?,?,?)",
                   [(pid, "primary" if i == 0 else ("brand" if n == brand_name else "alt"), n)
                    for i, n in enumerate(names)])
    folded = " | ".join(fold(n) for n in names)
    db.execute("INSERT INTO fts(rowid, names, city, cat) VALUES (?,?,?,?)",
               (pid, folded, " | ".join(dict.fromkeys(fold(c) for c in (p.get("cities") or [p.get("city") or ""]))),
                _catwords(p["cat"])))
    db.execute("INSERT INTO tri(rowid, names) VALUES (?,?)", (pid, folded))


def _place_row(pid, p):
    c = categories()[p["cat"]]
    addr = ", ".join(x for x in (p.get("street"), " ".join(y for y in (p.get("postcode"), p.get("city")) if y)) if x)
    hours = (p.get("attrs") or {}).get("opening_hours")
    return (pid, p["vid"], p["name"], c.group, p["cat"], c.labels["fr"], p["lat"], p["lon"], cell_of(p["lat"], p["lon"]),
            addr or None, p.get("city"), p.get("sources"), p.get("conf"), p.get("flags", 0), p.get("updated"),
            p.get("brand"), p.get("postcode"), p.get("citycode"), p.get("phone"), p.get("website"),
            p.get("status"), hours)


def _finish(db, path):
    db.execute("CREATE INDEX name_place ON name(place)")
    db.execute("CREATE INDEX ref_id ON ref(ns, id)")
    db.execute("CREATE INDEX ref_place ON ref(place)")
    db.execute("CREATE INDEX attr_sid ON attr(sid)")
    db.execute("CREATE INDEX place_sid ON place(sid)")
    db.execute("CREATE INDEX place_cat ON place(cat)")
    db.execute("CREATE INDEX catword_word ON catword(word)")
    db.commit()
    db.execute("INSERT INTO fts(fts) VALUES ('optimize')")
    db.execute("INSERT INTO tri(tri) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    return os.path.getsize(path)


def write_core(path, zone, mwm, places, irve, aliases, day, source_date, communes=(), profile=None, build=None) -> dict:
    if os.path.exists(path):
        os.remove(path)
    db = sqlite3.connect(path)
    db.executescript(_DDL + "CREATE TABLE charger_link(place INTEGER, station TEXT, dist_m INTEGER);")
    t0 = time.time()
    sgrid = defaultdict(list)
    for s in irve:
        sgrid[(int(s["lat"] / 0.005), int(s["lon"] / 0.005))].append(s)
    counts = defaultdict(int)
    for pid, p in enumerate(sorted(places, key=lambda p: p["vid"]), start=1):
        db.execute(f"INSERT INTO place VALUES ({','.join('?' * 22)})", _place_row(pid, p))
        db.execute("INSERT INTO geo VALUES (?,?,?,?,?)", (pid, p["lat"], p["lat"], p["lon"], p["lon"]))
        for k in p["keys"]:
            ns, _, v = k.partition(":")
            db.execute("INSERT INTO ref VALUES (?,?,?)", (pid, ns, v))
            src = {"ovt": "overture", "siret": "sirene", "fuel": "prix-carburants", "spl": "annuaire"}.get(ns, ns)
            db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (pid, src, v, None, p.get("updated")))
        for k, v in (p.get("attrs") or {}).items():
            if k in ("naf", "geo_quality", "state_since", "hq_unsigned"):
                continue
            db.execute("INSERT INTO attr VALUES (?,?,?,?,?)",
                       (p["vid"], k, v if isinstance(v, str) else json.dumps(v, ensure_ascii=False),
                        p["attr_src"].get(k, "") if p.get("attr_src") else "", p.get("updated")))
        _index(db, pid, p, None)
        # Charging stations within 400 m (straight line; walking distance is in the OSM layer when known).
        cy, cx = int(p["lat"] / 0.005), int(p["lon"] / 0.005)
        near = []
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for s in sgrid.get((cy + dy, cx + dx), []):
                    d = dist_m(p["lat"], p["lon"], s["lat"], s["lon"])
                    if d <= 400:
                        near.append((d, s))
        near.sort(key=lambda t: t[0])
        for d, s in near[:3]:
            db.execute("INSERT INTO charger_link VALUES (?,?,?)", (pid, s["station"], round(d)))
        if near and near[0][0] <= 80 and p["cat"] != "mobility.ev_charging":
            best = max((s for d, s in near if d <= 80), key=lambda s: s["max_kw"] or 0)
            db.execute("INSERT INTO attr VALUES (?,?,?,?,?)", (p["vid"], "ev_charging_nearby", json.dumps(
                {"stations": sorted({s["station"] for d, s in near if d <= 80}), "max_kw": best["max_kw"]}),
                "irve", None))
        counts[p["cat"]] += 1
        counts["_flag_official"] += bool(p.get("flags", 0) & F_OFFICIAL)
        counts["_with_hours"] += bool((p.get("attrs") or {}).get("opening_hours"))
    db.execute("CREATE INDEX charger_link_station ON charger_link(station)")
    db.executemany("INSERT OR IGNORE INTO alias VALUES (?,?)", aliases)
    # Commune names (IGN ADMIN EXPRESS, Licence Ouverte), delegated communes included ("Hesdin" in Hesdin-la-Forêt)
    db.executemany("INSERT INTO commune VALUES (?,?,?,?,?,?,?)",
                   [(c["code_insee"], c["nom"], fold(c["nom"]), c["lat"], c["lon"], c["population"], c["kind"])
                    for c in communes])
    db.execute("CREATE INDEX commune_folded ON commune(folded)")
    _common(db, zone, mwm, "places", CORE_LICENSE, CORE_ATTRIBUTION, day, source_date, len(places), [
        {"name": "Overture Maps Places", "license": "CDLA-Permissive-2.0 / Apache-2.0 (Foursquare)",
         "attribution": "© Overture Maps Foundation"},
        {"name": "Base Sirene (INSEE)", "license": "Licence Ouverte 2.0", "attribution": "Source : INSEE, base Sirene"},
        {"name": "Prix des carburants", "license": "Licence Ouverte 2.0", "attribution": "Ministère de l'Économie"},
        {"name": "IRVE consolidée", "license": "Licence Ouverte 2.0", "attribution": "transport.data.gouv.fr"},
        {"name": "Annuaire de l'administration", "license": "Licence Ouverte 2.0",
         "attribution": "DILA, service-public.fr"}] + _overture_upstream(places) + (
        [{"name": "IGN BD ORTHO (positions relevées à la main)", "license": "Licence Ouverte 2.0",
          "attribution": "IGN, BD ORTHO"}]
        if any((p.get("attrs") or {}).get("pin") == "releve_ortho" for p in places) else []))
    _build_meta(db, build)
    if profile:
        db.execute("INSERT INTO meta VALUES ('profile', ?)", (json.dumps(profile, ensure_ascii=False),))
    size = _finish(db, path)
    return {"places": len(places), "bytes": size, "seconds": round(time.time() - t0, 1),
            "by_category": dict(sorted(((k, v) for k, v in counts.items() if not k.startswith("_")),
                                       key=lambda kv: -kv[1])),
            "official": counts["_flag_official"], "with_hours": counts["_with_hours"]}


def write_osm(path, zone, mwm, extra, matched, access, day, source_date, odbl_attrs=None, profile=None,
              aliases=(), build=None) -> dict:
    """ODbL layer. extra: OSM-only (or La Poste-only) places (with vid); matched: vid -> OSM observation of a core
    place; access: vid -> list of access candidates; odbl_attrs: vid -> [(key, value, src)] from other ODbL
    sources (La Poste hours)."""
    odbl_attrs = odbl_attrs or {}
    if os.path.exists(path):
        os.remove(path)
    db = sqlite3.connect(path)
    db.executescript(_DDL + """CREATE TABLE access(sid TEXT, kind TEXT, lat REAL, lon REAL, conf REAL, way TEXT,
                                                   note TEXT);
                               CREATE TABLE link(sid TEXT, ns TEXT, id TEXT);""")
    t0 = time.time()
    for pid, o in enumerate(extra, start=1):
        p = dict(o, names=[o["name"] or categories()[o["cat"]].labels["fr"]],
                 name=o["name"] or categories()[o["cat"]].labels["fr"],
                 flags=F_OSM_ONLY | (0 if o["name"] else F_GENERIC_NAME), sources=o.get("sources", "OpenStreetMap"),
                 attrs=json.loads(o["attrs"] or "{}"), street=o.get("street"))
        db.execute(f"INSERT INTO place VALUES ({','.join('?' * 22)})", _place_row(pid, p))
        db.execute("INSERT INTO geo VALUES (?,?,?,?,?)", (pid, p["lat"], p["lat"], p["lon"], p["lon"]))
        ns, _, v = o["src_id"].partition(":")
        db.execute("INSERT INTO ref VALUES (?,?,?)", (pid, ns, v))
        _index(db, pid, p, None)
        for k, v in p["attrs"].items():
            db.execute("INSERT INTO attr VALUES (?,?,?,?,?)", (p["vid"], k, _attr_value(v), o.get("src", "osm"), None))
    n_attr = 0
    for vid, kvs in odbl_attrs.items():
        for k, v, src in kvs:
            db.execute("INSERT INTO attr VALUES (?,?,?,?,?)", (vid, k, _attr_value(v), src, None))
    for vid, o in matched.items():
        db.execute("INSERT INTO link VALUES (?,?,?)", (vid, "osm", o["src_id"].partition(":")[2]))
        for k, v in json.loads(o["attrs"] or "{}").items():
            db.execute("INSERT INTO attr VALUES (?,?,?,?,?)", (vid, k, v, "osm", None))
            n_attr += 1
        for k in ("phone", "website"):
            if o.get(k):
                db.execute("INSERT INTO attr VALUES (?,?,?,?,?)", (vid, k, o[k], "osm", None))
    n_acc = 0
    for vid, cands in access.items():
        for c in cands:
            db.execute("INSERT INTO access VALUES (?,?,?,?,?,?,?)",
                       (vid, c["kind"], c["lat"], c["lon"], c["conf"], c.get("way"), c.get("note")))
            n_acc += 1
    db.execute("CREATE INDEX access_sid ON access(sid)")
    db.execute("CREATE INDEX link_sid ON link(sid)")
    srcs = [{"name": "OpenStreetMap", "license": "ODbL 1.0", "attribution": OSM_ATTRIBUTION}]
    attribution = OSM_ATTRIBUTION
    if any(src == "laposte" for kvs in odbl_attrs.values() for _, _, src in kvs) or \
            any(o.get("src") == "laposte" for o in extra):
        srcs.append({"name": "La Poste", "license": "ODbL 1.0", "attribution": LAPOSTE_ATTRIBUTION,
                     "url": "https://data.laposte.fr/datasets/laposte-ouvertur"})
        attribution = f"{OSM_ATTRIBUTION} ; {LAPOSTE_ATTRIBUTION}"
    _common(db, zone, mwm, "places-osm", "odbl-1.0", attribution, day, source_date, len(extra), srcs)
    db.executemany("INSERT OR IGNORE INTO alias VALUES (?,?)", aliases)
    db.execute("INSERT INTO meta VALUES ('requires', ?)", (json.dumps([f"places/{zone}"]),))
    _build_meta(db, build)
    if profile:
        db.execute("INSERT INTO meta VALUES ('profile', ?)", (json.dumps(profile, ensure_ascii=False),))
    size = _finish(db, path)
    return {"osm_only_places": len(extra), "matched_core": len(matched), "osm_attrs": n_attr,
            "access_points": n_acc, "bytes": size, "seconds": round(time.time() - t0, 1)}
