"""Pipeline: observations -> zones -> groups -> canonical places with stable ids -> packs.

python3 -m voltplaces.build --work W --out O --zones FR-80,FR-62 --day 2026-12-20 [--source-date 2026-12-16]
Inputs in W: obs_overture.parquet, obs_sirene.parquet (optional), obs_fuel.parquet, irve_stations.parquet,
communes.parquet (IGN ADMIN EXPRESS), osm.pkl (optional, ODbL layer). Registry: W/registry.sqlite.
"""
from __future__ import annotations

import argparse
import datetime
import json
import os
import pickle
import secrets
import sqlite3
import time
from collections import Counter, defaultdict

import duckdb

from . import access as access_mod
from . import pack
from .match import cluster, dist_m, pair_score
from .registry import Registry, ZoneRegistries
from .taxonomy import brands, categories
from .text import fold, name_similarity

ZONE_MWM = {  # owned by the Maps workstream (zones.json); copied here until that table is published
    "FR-80": ["France_Picardy_Somme"], "FR-62": ["France_Nord-Pas-de-Calais_Pas-de-Calais"],
    "FR-59": ["France_Nord-Pas-de-Calais_Nord", "France_Nord-Pas-de-Calais_Lille"],
    "FR-60": ["France_Picardy_Oise"], "FR-02": ["France_Picardy_Aisne"],
    "FR-76": ["France_Upper Normandy"],
}
SRC_RANK = {"overture": 0, "annuaire": 1, "fuel": 1, "sirene": 2, "osm": 3}


def load_obs(work: str, names=("overture", "sirene", "fuel", "annuaire")) -> list[dict]:
    con = duckdb.connect()
    con.execute("LOAD spatial")
    parts = [f"SELECT * FROM '{work}/obs_{n}.parquet'" for n in names if os.path.exists(f"{work}/obs_{n}.parquet")]
    con.execute(f"CREATE TABLE o AS {' UNION ALL '.join(parts)}")
    _zone(con, work, "o")
    cur = con.execute("SELECT * FROM o WHERE dep IS NOT NULL")
    cols = [d[0] for d in cur.description]
    return [dict(zip(cols, r)) for r in cur.fetchall()]


# Parking gates help large stores whose entrance faces their own car park; measured to hurt urban shops, fenced
# chargers and garages (Maps corpus 2, 20/12/2026), so only these categories get one.
GATE_CATEGORIES = {"food.supermarket", "food.hypermarket", "shop.diy", "shop.garden", "shop.furniture"}


def load_parking_gates(path: str) -> dict:
    """vid -> access candidate from the Maps thread's parking-gate TSV (ODbL, OSM). Only rows where the road to the
    pin does not already run inside the parking: there the gate is a better arrival than the pin. Never above
    "probable": a gate is a candidate, not a verified entrance."""
    gates = {}
    with open(path, encoding="utf-8") as f:
        head = f.readline().rstrip("\n").split("\t")
        for line in f:
            r = dict(zip(head, line.rstrip("\n").split("\t")))
            if r.get("pin_road_in_parking") != "0":
                continue
            gates[r["id"]] = {"kind": "parking_gate", "lat": float(r["lat"]), "lon": float(r["lon"]), "conf": 0.6,
                              "way": r.get("parking_osm_id") or None,
                              "note": "road_between" if r.get("road_between") == "1" else None}
    return gates


VERIFIED_TSV = os.path.join(os.path.dirname(__file__), "data", "verified_positions.tsv")
VERIFIED_SOURCE = "IGN BD ORTHO (Licence Ouverte 2.0), relevé au bureau"


def load_verified(path: str = VERIFIED_TSV) -> dict:
    """vid or source key -> {lat, lon, entrances, date, note}: positions read by hand on open orthophotos. Data, not code: any
    place can be listed, none is special-cased in the rules. Empty lat = incoherent pin, right place not found."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            c = (line.rstrip("\n").split("\t") + [""] * 6)[:6]
            ents = [[float(x) for x in e.split(",")] for e in c[3].split("|") if e]
            out[c[0]] = dict(lat=float(c[1]) if c[1] else None, lon=float(c[2]) if c[2] else None,
                             entrances=ents, date=c[4], note=c[5])
    return out


def apply_verified(places: list[dict], verified: dict) -> int:
    n = 0
    for p in places:
        # By VoltNav id, or by a source key (ovt:…, siret:…) for places found before they had a stable id here.
        v = verified.get(p.get("vid")) or next((verified[k] for k in p.get("keys", ()) if k in verified), None)
        if not v:
            continue
        p.setdefault("attrs", {})
        p.setdefault("attr_src", {})
        if v["lat"] is None:
            p["attrs"]["pin"] = "douteuse"
            p["attrs"]["pin_source"] = f"{VERIFIED_SOURCE} {v['date']} : {v['note'] or 'position incohérente'}"
        else:
            p["attrs"]["pin_original"] = [p["lat"], p["lon"]]
            p["lat"], p["lon"] = v["lat"], v["lon"]
            p["attrs"]["pin"] = "releve_ortho"
            p["attrs"]["pin_source"] = f"{VERIFIED_SOURCE} {v['date']}"
            if v["entrances"]:
                p["attrs"]["entrances"] = v["entrances"]
        for k in ("pin", "pin_source", "pin_original", "entrances"):
            if k in p["attrs"]:
                p["attr_src"][k] = "volt"
        n += 1
    return n


def load_pin_on_road(path: str) -> dict:
    """vid -> comma list of roundabout / carriageway / median from the Maps thread's TSV, which then replaces the
    build's own detection (one geometry owner: Maps)."""
    with open(path, encoding="utf-8") as f:
        head = f.readline().rstrip("\n").split("\t")
        rows = [dict(zip(head, line.rstrip("\n").split("\t"))) for line in f if line.strip()]
    return {r["id"]: r["flags"] for r in rows if r.get("flags")}


def exclude_upstream(recs: list[dict], providers) -> tuple[list[dict], int]:
    """Drops every Overture record citing one of these upstream datasets, even when another dataset also backs
    it: Overture does not say which fields came from which dataset in a way we keep, so the safe cut is the
    whole record. The place survives if another source (SIRENE, registries, other Overture records) has it."""
    drop = set(providers)
    kept = [r for r in recs if r["src"] != "overture" or not drop & set((r["provider"] or "").split("+"))]
    return kept, len(recs) - len(kept)


def _zone(con, work, table):
    """Adds citycode_geo and dep from the commune polygon containing each point (IGN ADMIN EXPRESS)."""
    con.execute(f"""CREATE OR REPLACE TABLE communes AS SELECT code_insee, nom, dep, ST_GeomFromWKB(wkb) geom
                    FROM '{work}/communes.parquet'""")
    con.execute(f"""CREATE OR REPLACE TABLE {table} AS
      SELECT o.*, c.code_insee citycode_geo, c.nom city_geo, c.dep dep FROM {table} o
      LEFT JOIN communes c ON ST_Contains(c.geom, ST_Point(o.lon, o.lat))""")


# Words that describe a store format or a branch, not a business of their own: "City Amiens Saint Pierre"
# (Carrefour City), "Super Friville" (Intermarché Super), "Agence Amiens" (a bank), "ALDI France".
_FORMAT_WORDS = {"city", "express", "market", "contact", "super", "hyper", "drive", "proxi", "agence", "france",
                 "magasin", "station", "relais", "centre", "local", "bio", "shop", "store", "sas", "sarl"}


def _brand_forms(brand: str) -> set:
    b = brands()[brand]
    forms = {fold(b.display), fold(brand), *(fold(a) for a in b.aliases)}
    return forms | {f.replace(" ", "") for f in forms}


def _has_brand(name: str, forms: set) -> bool:
    f = fold(name)
    return any(x and (f"{x} " in f + " " and (f.startswith(x) or f" {x}" in f)) for x in forms) or \
        f.replace(" ", "") in forms


def _brand_display(name: str, brand: str | None, cities: list, others: list = ()) -> str:
    """Shop sign first, never a bare legal or branch name, whatever source gave the name:
    'MC DONALD'S' / 'Mac do Abbeville' -> "McDonald's"; 'City Amiens Saint Pierre' -> 'Carrefour City Amiens
    Saint Pierre'; 'Asteriv' (the operating company of a Netto) -> another name of the group carrying the brand,
    else 'Netto'. Generic rule: no town or brand specific code."""
    if not brand or brand not in brands() or not name:
        return name
    b = brands()[brand]
    forms = _brand_forms(brand)
    city_toks = {t for c in cities if c for t in fold(c).split()}
    toks = fold(name).split()
    rest = [t for t in toks if t not in city_toks and t != "france"]
    if " ".join(rest) in forms or "".join(rest) in forms:
        return b.display
    # A bare format word alias ('market', 'city') is how ATP names the branch, not the sign itself.
    strong = {f for f in forms if f not in _FORMAT_WORDS}
    if _has_brand(name, strong):
        return name
    disp = fold(b.display).split()
    if toks and (toks[0] in disp or toks[0] in _FORMAT_WORDS):
        words = name.split()
        if toks[0] in disp:
            words = words[1:]
        return f"{b.display} {' '.join(words)}".strip()
    for o in others:  # another source names it with its sign
        if o and _has_brand(o, strong):
            return _brand_display(o, brand, cities)
    if city_toks & set(toks) and len(toks) <= 4:
        return f"{b.display} {name}"  # a branch label ("Albert Gambetta"): keep it after the sign
    return b.display


def _since_ts(r: dict) -> int:
    since = json.loads(r["attrs"] or "{}").get("state_since")
    try:
        return int(time.mktime(time.strptime(since[:10], "%Y-%m-%d"))) if since and since != "None" else 0
    except ValueError:
        return 0


def canonical(recs: list[dict]) -> dict | None:
    """One place from a group of observations; None if the group is not good enough to publish."""
    by = defaultdict(list)
    for r in recs:
        by[r["src"]].append(r)
    ov = sorted(by["overture"], key=lambda r: -(r["conf"] or 0))
    si = by["sirene"]
    fu = by["fuel"]
    an = by["annuaire"]
    si_open = [r for r in si if r["status"] == "open"]
    si_closed = [r for r in si if r["status"] == "closed"]
    ov_open = [r for r in ov if r["status"] in ("open", None)]
    ov_closed = [r for r in ov if r["status"] == "closed"]
    ov_temp = [r for r in ov if r["status"] == "temp_closed"]
    best_ov = ov_open[0] if ov_open else (ov[0] if ov else None)
    conf_ov = best_ov["conf"] if best_ov and best_ov["conf"] is not None else None
    official = bool(si_open or fu or an)

    # Unsigned head office of a large company with nothing else at that spot: offices, not a place to go to.
    if si and not (ov or fu or an) and all(json.loads(r["attrs"] or "{}").get("hq_unsigned") for r in si):
        return None
    # Publication filter: an official registry confirms it, or Overture is confident and not a bare business register.
    providers = set("+".join(r["provider"] or "" for r in ov).split("+")) - {""}
    if not official:
        if not ov_open:
            return None
        if conf_ov is None or conf_ov < 0.5 or providers == {"BrightQuery"} and conf_ov < 0.8:
            return None
    # Closed in the register after the last time any other source was updated: the others only repeat old
    # information, so it is closed (not "possibly closed"). Without dates the contradiction is kept visible.
    if si_closed and not (si_open or fu or an) and ov_open:
        closed_at = max(_since_ts(r) for r in si_closed)
        last_other = max((r["updated"] or 0) for r in ov_open)
        if closed_at and last_other and last_other < closed_at:
            return None
    # Status: a contradiction is shown as "possibly closed", never resolved silently.
    if ov_open or si_open or fu or an:
        if (si_closed and not si_open) or (ov_closed and not ov_open):
            status = "uncertain"
        elif ov_temp and not ov_open:
            status = "temp_closed"
        else:
            status = "open"
    else:
        return None  # every source says closed

    main = best_ov or (an[0] if an else None) or (si_open[0] if si_open else None) or (fu[0] if fu else None)
    name = (best_ov or {}).get("name") or (an[0]["name"] if an else None) or (si_open[0]["name"] if si_open else None)
    brand = Counter(r["brand"] for r in recs if r.get("brand")).most_common(1)
    brand = brand[0][0] if brand else None
    generic_name = False
    if not name:
        name = brands()[brand].display if brand else None
    if not name:
        name, generic_name = categories()[main["cat"]].labels["fr"], True
    cat = (best_ov or {}).get("cat") or (si_open[0]["cat"] if si_open else None) or main["cat"]
    if an:
        cat = an[0]["cat"]  # the official directory knows what the service is
    if fu:
        cat = "mobility.fuel"
    # Position: Overture (shop pin) > fuel registry > public directory > SIRENE (geocoded address).
    pos = best_ov or (fu[0] if fu else None) or (an[0] if an else None) or si_open[0]
    pin = _pin_precision(pos, best_ov, providers)
    sir = (si_open or si or [None])[0]
    street = ((sir or {}).get("street") or (an[0]["street"] if an else None) or (best_ov or {}).get("street")
              or (fu[0]["street"] if fu else None))
    postcode = ((sir or {}).get("postcode") or (an[0]["postcode"] if an else None)
                or (fu[0]["postcode"] if fu else None) or (best_ov or {}).get("postcode"))
    citycode = (sir or {}).get("citycode") or pos.get("citycode_geo")
    city = pos.get("city_geo") or (sir or {}).get("city") or (best_ov or {}).get("city")
    zone = f"FR-{citycode[:2]}" if citycode and not citycode.startswith("97") else f"FR-{pos['dep']}"
    raw_name = name
    name = _brand_display(name, brand, [city, (best_ov or {}).get("city"), (sir or {}).get("city")],
                          [r.get("name") for r in sorted(recs, key=lambda r: SRC_RANK[r["src"]])])
    names = [name] if name == raw_name else [name, raw_name]
    for r in recs:
        for n in [r.get("name"), *(r.get("names_alt") or [])]:
            if n and all(name_similarity(n, x) < 0.97 for x in names):
                names.append(n)
    attrs, attr_src = {}, {}
    for r in sorted(recs, key=lambda r: SRC_RANK[r["src"]]):
        for k, v in json.loads(r["attrs"] or "{}").items():
            if k not in attrs and v not in (None, "", []):
                attrs[k], attr_src[k] = v, r["src"]
    attrs["pin"], attr_src["pin"] = pin, "volt"
    if providers:
        # Overture upstream datasets behind this place, merged ones included (AllThePlaces audit, 20/12).
        attrs["upstream"], attr_src["upstream"] = sorted(providers), "volt"
    phone = next((r["phone"] for r in [*an, *ov] if r.get("phone")), None)
    website = next((r["website"] for r in [*ov, *an] if r.get("website")), None)
    updated = max((r["updated"] or 0 for r in recs), default=0) or None
    # Confidence 0..1: Overture's own score, raised by official confirmation, lowered by contradictions.
    conf = conf_ov if conf_ov is not None else 0.6
    if si_open:
        conf = max(conf, 0.75) + 0.1
    if fu or an:
        conf = max(conf, 0.85)
    if len(providers - {"BrightQuery"}) >= 2:
        conf += 0.05
    if providers == {"Foursquare"} and not official:
        # Foursquare-only records are often stale (study of 16/12: most never updated since 2020-2022)
        conf = min(conf, 0.55)
    if status == "uncertain":
        conf -= 0.3
    conf = round(min(max(conf, 0.0), 1.0), 2)
    flags = (pack.F_OFFICIAL if official else 0) | (pack.F_LOW_CONF if conf_ov is not None and conf_ov < 0.5 else 0)
    flags |= pack.F_REGISTRY_ONLY if (si and not ov) else 0
    flags |= pack.F_UNCERTAIN if status == "uncertain" else 0
    flags |= pack.F_TEMP_CLOSED if status == "temp_closed" else 0
    flags |= pack.F_GENERIC_NAME if generic_name else 0
    srcnames = []
    if ov:
        srcnames.append("Overture" + (f" ({', '.join(sorted(providers))})" if providers else ""))
    if si:
        srcnames.append("Sirene")
    if fu:
        srcnames.append("Prix des carburants")
    if an:
        srcnames.append("Annuaire service-public")
    cities = []
    for c in [city, (sir or {}).get("city"), *(r.get("city") for r in recs), *(r.get("city_geo") for r in recs)]:
        if c and c not in cities:
            cities.append(c)
    return dict(name=name, names=names, cities=cities, brand=brand, cat=cat, lat=pos["lat"], lon=pos["lon"], street=street,
                postcode=postcode, citycode=citycode, city=city, zone=zone, phone=phone, website=website,
                status=status, conf=conf, flags=flags, updated=updated, attrs=attrs, attr_src=attr_src,
                sources=" + ".join(srcnames), keys=sorted(r["src_id"] for r in recs),
                siret_open=[r["src_id"][6:] for r in si_open], siret_closed=[r["src_id"][6:] for r in si_closed],
                licenses=sorted({r["license"] for r in recs if r["license"]}))


# SIRENE geocoding quality (qualite_xy): 1x street sure, 2x street probable, 33 street unknown; x1 number found,
# x2 random position along the street.
_SIRENE_PIN = {"11": "adresse", "21": "adresse", "12": "rue", "22": "rue", "33": "commune"}


def _pin_precision(pos: dict, best_ov: dict | None, providers: set) -> str:
    """What the pin points at, for routing: 'lieu' (the place itself), 'adresse' (a geocoded postal address,
    which on a large site can be far from the customer entrance), 'rue', 'commune', or 'douteuse' (a
    Foursquare-only record, often stale or misplaced). Measured on the Maps thread's 100-site corpus (20/12):
    wrong pins 1/63 for Overture other providers, 4/16 Foursquare-only, 6/17 SIRENE-only."""
    if pos is not best_ov:
        if pos["src"] == "sirene":
            return _SIRENE_PIN.get(str(json.loads(pos["attrs"] or "{}").get("geo_quality")), "adresse")
        if pos["src"] == "fuel":
            # Coordinates declared by the station, unchecked: 2 of the wrong pins of the Maps corpora 2 and 4
            # (20/12) are registry-only stations in fields or on a house.
            return "adresse"
        return "lieu"  # public-service directory: the office itself
    if providers == {"Foursquare"}:
        return "douteuse"
    if providers == {"BrightQuery"}:
        return "adresse"  # business register, geocoded like SIRENE
    return "lieu"


def attach_osm(places: list[dict], osm_pois: list[dict]) -> tuple[dict, list[dict]]:
    """OSM features matched to core places (vid -> osm obs) and unmatched OSM features (ODbL layer only)."""
    from .osm import to_obs

    grid = defaultdict(list)
    for i, p in enumerate(places):
        grid[(int(p["lat"] / 0.002), int(p["lon"] / 0.002))].append(i)
    matched, extra, used = {}, [], set()
    cand = []
    obs = [to_obs(p) for p in osm_pois]
    core = [dict(src="core", name=p["name"], names_alt=p["names"][1:4], brand=p["brand"], cat=p["cat"],
                 lat=p["lat"], lon=p["lon"], phone=p["phone"], website=p["website"], street=p["street"])
            for p in places]
    for j, o in enumerate(obs):
        cy, cx = int(o["lat"] / 0.002), int(o["lon"] / 0.002)
        best, bs = None, 0.62
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for i in grid.get((cy + dy, cx + dx), []):
                    p = places[i]
                    a = core[i]
                    if not o["name"]:
                        if o["cat"] == p["cat"] and dist_m(o["lat"], o["lon"], p["lat"], p["lon"]) < 60:
                            s = 0.7
                        else:
                            continue
                    else:
                        s = pair_score(a, o)
                    if s is not None and s > bs:
                        best, bs = i, s
        cand.append((bs, j, best))
    for s, j, i in sorted(cand, key=lambda t: -t[0]):
        if i is not None and i not in used:
            used.add(i)
            matched[places[i]["vid"]] = obs[j]
        else:
            extra.append(obs[j])
    return matched, extra


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


MOVE_MAX_KM = 20.0


def detect_moves(places: list[dict]) -> int:
    """A place whose only register record closed, while the same company (SIREN) has an open establishment of the
    same kind nearby that is another place: it moved. The old place stays visible as 'moved' (with a pointer to the
    new one) instead of being shown as possibly open; a closure without such a successor stays 'uncertain'."""
    by_siren = defaultdict(list)
    for p in places:
        for s in p.get("siret_open") or []:
            by_siren[s[:9]].append(p)
    n = 0
    for p in places:
        if p["status"] != "uncertain" or p.get("siret_open") or not p.get("siret_closed"):
            continue
        group = categories()[p["cat"]].group
        best = None
        for s in p["siret_closed"]:
            for q in by_siren.get(s[:9], []):
                if q is p or categories()[q["cat"]].group != group:
                    continue
                d = dist_m(p["lat"], p["lon"], q["lat"], q["lon"])
                if d <= MOVE_MAX_KM * 1000 and (best is None or d < best[0]):
                    best = (d, q)
        if best:
            p["status"] = "moved"
            p["attrs"]["moved_to"] = best[1]["vid"]
            p["attr_src"]["moved_to"] = "sirene"
            n += 1
    return n


def attach_laposte(obs: list[dict], core: list[dict], osm_extra: list[dict]) -> tuple[dict, list[dict]]:
    """La Poste points -> ODbL attrs of the post office they describe (core place, else OSM-only place of the
    layer), or a layer-only place. Never written into the core."""
    attrs, extra = defaultdict(list), []
    targets = [p for p in core if p["cat"] == "services.post_office"] + \
              [o for o in osm_extra if o["cat"] == "services.post_office"]
    grid = defaultdict(list)
    for t in targets:
        grid[(int(t["lat"] / 0.002), int(t["lon"] / 0.002))].append(t)
    taken = set()
    for o in obs:
        radius = 150 if o["kind"] in ("bureau", "agence") else 40
        best, bd = None, radius
        cy, cx = int(o["lat"] / 0.002), int(o["lon"] / 0.002)
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for t in grid.get((cy + dy, cx + dx), []):
                    d = dist_m(o["lat"], o["lon"], t["lat"], t["lon"])
                    if d < bd and t["vid"] not in taken:
                        best, bd = t, d
        a = json.loads(o["attrs"])
        if best is not None:
            taken.add(best["vid"])
            attrs[best["vid"]] += [(k, v, "laposte") for k, v in a.items()] + [("laposte_id", o["src_id"][8:], "laposte")]
        else:
            extra.append(dict(o, sources="La Poste", attrs=json.dumps(a)))
    return dict(attrs), extra


def run(work: str, out: str, zones: list[str], day: str, source_date: str, osm_pkl: str | None,
        laposte_dir: str | None = None, registry_dir: str | None = None,
        exclude_providers: tuple[str, ...] = (), parking_gates: str | None = None,
        profile: str | None = None, pin_on_road: str | None = None, previous: str | None = None) -> dict:
    t0 = time.time()
    stats = {"profile": profile} if profile else {}
    gates = load_parking_gates(parking_gates) if parking_gates else {}
    pin_flags = load_pin_on_road(pin_on_road) if pin_on_road else None
    profile_meta = {"name": profile, "excluded_upstream": list(exclude_providers)} if profile else None
    build_id = f"{day}-{secrets.token_hex(4)}"
    recs = load_obs(work)
    live_keys = {r["src_id"] for r in recs}  # before any exclusion: an excluded record is not a missing place
    if exclude_providers:
        recs, n = exclude_upstream(recs, exclude_providers)
        stats["excluded_upstream"] = {"providers": list(exclude_providers), "overture_records": n}
        log("excluded upstream", stats["excluded_upstream"])
    stats["observations"] = dict(Counter(r["src"] for r in recs))
    log("observations", stats["observations"])
    groups = cluster(recs)
    log("groups", len(groups))
    stats["groups"] = len(groups)
    stats["t_cluster_s"] = round(time.time() - t0, 1)
    reg = ZoneRegistries(registry_dir, zones) if registry_dir else Registry(os.path.join(work, "registry.sqlite"))
    places, dropped = [], Counter()
    for g in groups:
        c = canonical([recs[i] for i in g])
        if c is None:
            dropped["filtered_or_closed"] += 1
            continue
        if c["zone"] not in zones:
            continue
        c["vid"], c["absorbed"] = reg.assign(c["keys"], c["zone"], day)
        places.append(c)
    stats["dropped"] = dict(dropped)
    stats["moved"] = detect_moves(places)
    laposte_obs = []
    if laposte_dir:
        from . import laposte as laposte_mod
        laposte_obs, stats["laposte"] = laposte_mod.load(os.path.join(laposte_dir, "poincont2.json"),
                                                         os.path.join(laposte_dir, "ouvertur.csv"),
                                                         [z[3:] for z in zones], datetime.date.fromisoformat(day))
        log("laposte", stats["laposte"])
    osm_matched, osm_extra = {}, []
    osm_data = None
    if osm_pkl and os.path.exists(osm_pkl):
        osm_data = pickle.load(open(osm_pkl, "rb"))
        log("places", len(places), "attaching OSM")
        osm_matched, osm_extra = attach_osm(places, osm_data["pois"])
        log("osm matched", len(osm_matched), "osm only", len(osm_extra))
        # An OSM-only place of an earlier run now matched to a core place: its id becomes an alias.
        stats["osm_absorbed"] = sum(1 for v, o in osm_matched.items() if reg.attach(o["src_id"], v, day))
        stats["osm"] = {"pois": len(osm_data["pois"]), "matched": len(osm_matched), "osm_only": len(osm_extra)}
    irve = duckdb.connect().execute(f"SELECT * FROM '{work}/irve_stations.parquet'").fetchdf().to_dict("records")
    commune_names = duckdb.connect().execute(f"SELECT * FROM '{work}/commune_names.parquet'").fetchdf().to_dict(
        "records")
    ozone = _zone_points(work, osm_extra) if osm_data is not None else []
    stats["verified_positions"] = apply_verified(places, load_verified())
    for z in zones:
        zp = [p for p in places if p["zone"] == z]
        present = {p["vid"] for p in zp}
        prev = os.path.join(previous, f"places-{z}.sqlite") if previous else None
        published = ({s for (s,) in sqlite3.connect(f"file:{prev}?mode=ro", uri=True).execute("SELECT sid FROM place")}
                     if prev and os.path.exists(prev) else None)
        stale = [s for s in reg.missing(z, day, present, live_keys, published)]
        for s in stale:
            s["flags"] = s.get("flags", 0) | pack.F_STALE
        for p in zp:
            snap = {k: v for k, v in p.items() if k not in ("absorbed",)}
            reg.seen(p["vid"], day, snap)
        core = os.path.join(out, f"places-{z}.sqlite")
        communes = [c for c in commune_names if f"FR-{c['dep']}" == z]
        # Aliases of this zone's places only (q3f carried every zone's aliases in each pack); those found through
        # OSM matching go to the ODbL layer.
        # An alias whose target is not in this generation (place gone since) is dropped: a favourite then falls back
        # to its name and position instead of resolving to nothing.
        core_sids = {p["vid"] for p in zp + stale}
        core_aliases = [a for a in reg.aliases() if a[1] in core_sids]
        stats_dead = sum(1 for a in reg.aliases() if a[1].startswith(f"vn:{z}:") and a[1] not in core_sids)
        stats[z] = pack.write_core(core, z, ZONE_MWM.get(z, []), zp + stale, irve, core_aliases, day, source_date,
                                   communes, profile_meta, build=build_id)
        stats[z]["aliases_dead_target_dropped"] = stats_dead
        if osm_data is not None:
            zextra = [o for o, zz in zip(osm_extra, ozone) if zz == z]
            for o in zextra:
                o["vid"], _ = reg.assign([o["src_id"]], z, day, layer="osm")
            lp_attrs, lp_extra = ({}, [])
            if laposte_obs:
                lp_attrs, lp_extra = attach_laposte([o for o in laposte_obs if o["citycode"][:2] == z[3:]], zp, zextra)
                for o in lp_extra:
                    o["vid"], _ = reg.assign([o["src_id"]], z, day, layer="osm")
                stats[z]["laposte"] = {"matched": len(lp_attrs), "layer_only": len(lp_extra)}
            log(z, "core written, access points")
            acc = access_mod.compute(zp + zextra + lp_extra, osm_data) if osm_data else {}
            log(z, "access points", len(acc))
            here = present | {o["vid"] for o in zextra + lp_extra}
            big_box = {p["vid"] for p in zp + zextra + lp_extra if p.get("cat") in GATE_CATEGORIES}
            n_gates = 0
            for vid, c in gates.items():
                if vid in big_box:
                    acc.setdefault(vid, []).append(c)
                    n_gates += 1
            stats[z]["parking_gates"] = n_gates
            on_road = ({v: f for v, f in pin_flags.items() if v in here} if pin_flags is not None
                       else access_mod.pins_on_road(zp + zextra + lp_extra, osm_data))
            for vid, v in on_road.items():
                lp_attrs.setdefault(vid, []).append(("pin_on_road", v, "osm"))
            stats[z]["pin_on_road"] = dict(Counter(on_road.values()))
            incoherent = access_mod.pins_incoherent(zp + zextra + lp_extra, osm_data)
            for vid, v in incoherent.items():
                lp_attrs.setdefault(vid, []).append(("pin_check", v, "osm"))
            stats[z]["pin_check"] = dict(Counter(incoherent.values()))
            log(z, "pins on road", len(on_road))
            stats[z]["osm_layer"] = pack.write_osm(os.path.join(out, f"places-osm-{z}.sqlite"), z,
                                                   ZONE_MWM.get(z, []), zextra + lp_extra,
                                                   {v: o for v, o in osm_matched.items() if v in present}, acc,
                                                   day, source_date, lp_attrs, profile_meta,
                                                   [a for a in reg.aliases(osm=True)
                                                    if a[1] in core_sids or a[1] in {o["vid"] for o in zextra + lp_extra}],
                                                   build=build_id)
    reg.commit()
    stats["t_total_s"] = round(time.time() - t0, 1)
    return stats


def _zone_points(work: str, obs: list[dict]) -> list[str | None]:
    if not obs:
        return []
    con = duckdb.connect()
    con.execute("LOAD spatial")
    con.execute("CREATE TABLE o (i INTEGER, lat DOUBLE, lon DOUBLE)")
    con.executemany("INSERT INTO o VALUES (?,?,?)", [(i, o["lat"], o["lon"]) for i, o in enumerate(obs)])
    _zone(con, work, "o")
    z = dict(con.execute("SELECT i, dep FROM o").fetchall())
    return [f"FR-{z[i]}" if z.get(i) else None for i in range(len(obs))]


# Distribution profiles. commercial leaves out AllThePlaces (rights to re-examine before any paid version,
# LICENSES.md §5); alpha keeps every source and is the benchmark reference.
PROFILES = {"alpha": (), "commercial": ("AllThePlaces",)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--zones", default="FR-80,FR-62")
    ap.add_argument("--day", default=time.strftime("%Y-%m-%d"))
    ap.add_argument("--source-date", required=True, help="date of the newest source batch (shown to users)")
    ap.add_argument("--osm", default=None, help="osm.pkl from voltplaces.osm (ODbL layer)")
    ap.add_argument("--laposte", default=None, help="dir with poincont2.json + ouvertur.csv (ODbL layer)")
    ap.add_argument("--registry-dir", default=None,
                    help="one registry file per zone (parallel lots); default: WORK/registry.sqlite")
    ap.add_argument("--exclude-upstream", default="",
                    help="comma-separated Overture datasets to leave out, e.g. AllThePlaces")
    ap.add_argument("--parking-gates", default=None, help="parking-gate TSV from the Maps thread (ODbL layer)")
    ap.add_argument("--pin-on-road", default=None,
                    help="pin-on-road TSV from the Maps thread; replaces the build's own detection")
    ap.add_argument("--previous", default=None,
                    help="packs of the previous published generation: only their ids can be kept as stale")
    ap.add_argument("--profile", choices=sorted(PROFILES), default=None,
                    help="alpha: all sources (benchmarks); commercial: distribution without AllThePlaces")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    excl = tuple(x for x in a.exclude_upstream.split(",") if x)
    if a.profile:
        excl = tuple(dict.fromkeys(PROFILES[a.profile] + excl))
    s = run(a.work, a.out, a.zones.split(","), a.day, a.source_date, a.osm, a.laposte, a.registry_dir, excl,
            a.parking_gates, a.profile, a.pin_on_road, a.previous)
    print(json.dumps(s, indent=1, ensure_ascii=False, default=str))
    with open(os.path.join(a.out, f"build-stats-{a.day}.json"), "w") as f:
        json.dump(s, f, indent=1, ensure_ascii=False, default=str)


if __name__ == "__main__":
    main()
