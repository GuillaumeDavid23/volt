"""Source extractors. Each writes observations with the common schema OBS_COLUMNS to <work>/obs_<src>.parquet.

Licences (details in docs/volt/places/LICENSES.md):
  overture  CDLA-Permissive-2.0 (Meta, Uberall, PinMeTo, Microsoft...) / Apache-2.0 (Foursquare) per record
  sirene    Licence Ouverte 2.0 (etalab-2.0), INSEE
  fuel      Licence Ouverte 2.0, Ministère de l'Économie (prix-carburants)
  irve      Licence Ouverte 2.0, consolidation transport.data.gouv.fr (used to link places to chargers only)
  osm       ODbL 1.0: only ever written to the separate places-osm file, never into the core pack
"""
from __future__ import annotations

import datetime as dt
import json
import os
import re

import duckdb

from . import hours as hours_mod
from .taxonomy import brand_within, detect_brand, naf_category, osm_category, overture_category
from .text import fold, nice, phone_e164

# Not open to the public: warehouses, head offices, back offices. Matched on the folded name and street.
_NOT_PUBLIC = re.compile(r"\b(entrepot|entrepots|logistique|plate ?forme logistique|siege social|siege administratif|"
                         r"e ?commerce|direction regionale|direction generale|services centraux|bureaux administratifs|"
                         r"centre de distribution|base logistique|depot logistique)\b")


def not_public(*texts) -> bool:
    return any(t and _NOT_PUBLIC.search(fold(t)) for t in texts)


OBS_COLUMNS = ("src", "src_id", "license", "name", "brand", "cat", "lat", "lon", "street", "postcode", "city",
               "citycode", "phone", "website", "status", "updated", "conf", "provider", "names_alt", "attrs")


def _ts(s) -> int | None:
    if not s:
        return None
    try:
        return int(dt.datetime.fromisoformat(str(s).replace("Z", "+00:00")[:25]).replace(
            tzinfo=dt.timezone.utc).timestamp())
    except ValueError:
        try:
            return int(dt.datetime.strptime(str(s)[:10], "%Y-%m-%d").replace(tzinfo=dt.timezone.utc).timestamp())
        except ValueError:
            return None


def _duckdb():
    """DuckDB with a memory cap: the national SIRENE join otherwise takes > 11 GB (killed, 20/12) instead of
    spilling to disk. VOLTPLACES_DUCKDB_MEMORY overrides the 4 GB default."""
    import os
    import tempfile
    return duckdb.connect(config={"memory_limit": os.environ.get("VOLTPLACES_DUCKDB_MEMORY", "4GB"),
                                  "temp_directory": os.path.join(tempfile.gettempdir(), "voltplaces-duckdb")})


def _batches(cur, size: int = 50_000):
    """Rows of a DuckDB cursor without materialising them all: fetchall() of a national Overture extract with its
    nested columns needs > 8 GB of Python objects (measured 20/12, lot of 13 departments, 1.4 M rows)."""
    while True:
        chunk = cur.fetchmany(size)
        if not chunk:
            return
        yield from chunk


def write_obs(rows: list[dict], path: str) -> int:
    import pyarrow as pa
    import pyarrow.parquet as pq

    types = {"lat": pa.float64(), "lon": pa.float64(), "updated": pa.int64(), "conf": pa.float64(),
             "names_alt": pa.list_(pa.string())}
    cols = {c: pa.array([r.get(c) for r in rows], type=types.get(c, pa.string())) for c in OBS_COLUMNS}
    pq.write_table(pa.table(cols), path, compression="zstd")
    return len(rows)


# --- Overture Places -------------------------------------------------------------------------------------------

# Sign-required categories: a person's name is the norm there, BrightQuery-only records are dropped.
_PERSONAL = {"services.doctor", "services.dentist", "services.hairdresser", "services.beauty",
             "services.estate_agent", "services.veterinary"}


def overture(parquet: str, out: str) -> dict:
    con = _duckdb()
    cur = con.execute(f"""
      SELECT id, name, names.common, category, hierarchy, alt_categories, confidence, operating_status, websites,
             phones, brand.names.primary, brand.wikidata, addresses, sources, lat, lon
      FROM read_parquet('{parquet}') WHERE name IS NOT NULL""")
    out_rows, stats = [], {"read": 0, "unmapped": 0, "kept": 0, "closed": 0, "personal_dropped": 0,
                           "not_public": 0}
    for (oid, name, common, cat, hier, alts, conf, status, webs, phones, brand, wikidata, addrs, srcs,
         lat, lon) in _batches(cur):
        stats["read"] += 1
        vcat = overture_category(cat, hier)
        if vcat is None:
            for a in alts or []:
                vcat = overture_category(a, None)
                if vcat:
                    break
        if vcat is None:
            stats["unmapped"] += 1
            continue
        providers = sorted({s["dataset"] for s in srcs or [] if s["dataset"] and s["dataset"] != "Overture"})
        if vcat in _PERSONAL and providers == ["BrightQuery"]:
            stats["personal_dropped"] += 1
            continue
        licenses = sorted({s["license"] for s in srcs or [] if s["license"]})
        upd = max((_ts(s["update_time"]) or 0 for s in srcs or [] if s["dataset"] != "Overture"), default=0) or None
        a = (addrs or [None])[0] or {}
        if not_public(name, a.get("freeform")):
            stats["not_public"] += 1
            continue
        st = {"open": "open", "permanently_closed": "closed", "temporarily_closed": "temp_closed"}.get(status or "")
        if st == "closed":
            stats["closed"] += 1
        alt = [v for v in (common or {}).values() if v and v != name]
        attrs = {}
        if wikidata:
            attrs["brand_wikidata"] = wikidata
        out_rows.append(dict(
            src="overture", src_id=f"ovt:{oid}", license=" AND ".join(licenses).lower(), name=name,
            brand=detect_brand(name, brand, vcat), cat=vcat, lat=lat, lon=lon, street=a.get("freeform"),
            postcode=a.get("postcode"), city=a.get("locality"), citycode=None,
            phone=phone_e164((phones or [None])[0]), website=(webs or [None])[0], status=st, updated=upd,
            conf=conf, provider="+".join(providers), names_alt=alt, attrs=json.dumps(attrs) if attrs else None))
    stats["kept"] = write_obs(out_rows, out)
    return stats


# --- SIRENE ----------------------------------------------------------------------------------------------------

_BAD_STREET = re.compile(r"\b(APPT|APT|APPARTEMENT|ETAGE|BAT|BATIMENT|CHEZ|RESIDENCE)\b")
_BAD_NAME = re.compile(r"(A|À) DOMICILE|\bMOBILE\b|AMBULANT|\bHOLDING\b|\bSCI\b")


def sirene(etab: str, geoloc: str, ul: str, deps: list[str], out: str, closed_since: str = "2023-01-01") -> dict:
    """Public-facing establishments with a usable name. Closed ones (etat F since closed_since) are kept with
    status 'closed' so that other sources' stale records can be flagged, never displayed as open."""
    con = _duckdb()
    dep_filter = " OR ".join(f"e.codeCommuneEtablissement LIKE '{d}%'" for d in deps)
    rows = con.execute(f"""
      SELECT e.siret, e.activitePrincipaleEtablissement, e.codeCommuneEtablissement, e.etatAdministratifEtablissement,
             e.dateDebut, e.dateDernierTraitementEtablissement, e.dateCreationEtablissement,
             nullif(trim(e.enseigne1Etablissement), ''), nullif(trim(e.denominationUsuelleEtablissement), ''),
             nullif(trim(u.denominationUsuelle1UniteLegale), ''), nullif(trim(u.denominationUniteLegale), ''),
             u.categorieJuridiqueUniteLegale, u.categorieEntreprise, e.etablissementSiege,
             concat_ws(' ', e.numeroVoieEtablissement, e.indiceRepetitionEtablissement, e.typeVoieEtablissement,
                       e.libelleVoieEtablissement),
             e.codePostalEtablissement, e.libelleCommuneEtablissement, g.x_longitude, g.y_latitude, g.qualite_xy
      FROM read_parquet('{etab}') e
      JOIN read_parquet('{geoloc}') g USING (siret)
      JOIN read_parquet('{ul}') u ON u.siren = e.siren
      WHERE ({dep_filter}) AND e.statutDiffusionEtablissement = 'O' AND u.statutDiffusionUniteLegale = 'O'
        AND g.x_longitude IS NOT NULL
        AND (e.etatAdministratifEtablissement = 'A' OR e.dateDebut >= '{closed_since}')""")
    stats = {"read": 0, "naf_out": 0, "no_name": 0, "private_address": 0, "not_public": 0, "kept_open": 0,
             "kept_closed": 0}
    out_rows = []
    for (siret, naf, commune, etat, since, upd, created, ens, du_e, du_u, den, catj, catent, siege, street, cp, city,
         lon, lat, q) in _batches(rows):
        stats["read"] += 1
        cat, sign = naf_category(naf)
        if cat is None:
            stats["naf_out"] += 1
            continue
        # The legal unit's usual name is company-wide ("WEBAVOO WEBAVOUS" for every Crédit Mutuel Nord Europe
        # branch): for a large company it does not name the establishment, its brand does.
        big = catent in ("GE", "ETI")
        usable = ens or du_e or (None if big and (brand_within(den, cat) or brand_within(du_u, cat)) else du_u)
        if not usable and (catj == "1000" or sign or not den):
            stats["no_name"] += 1
            continue
        name = usable or den
        if _BAD_STREET.search(street or "") or _BAD_NAME.search(name or ""):
            stats["private_address"] += 1
            continue
        # Head office of a large company without a shop sign (regional bank HQ, caisse locale, retail group
        # office), warehouses and back offices: not a place customers go to.
        # The legal unit's names describe the head office ("DIRECTION GENERALE DE LA POSTE"): only read for it.
        if not_public(name, street) or (siege and not_public(du_u, den)):
            stats["not_public"] += 1
            continue
        # Head office of a large company without a shop sign: often only offices (regional bank HQ, retail group),
        # sometimes also the shop (a dealer group's main site). Published only if another source shows a place
        # open to the public there (canonical()).
        hq = bool(siege and catent in ("GE", "ETI") and not (ens or du_e))
        stats["hq_unsigned"] = stats.get("hq_unsigned", 0) + hq
        status = "open" if etat == "A" else "closed"
        stats["kept_open" if status == "open" else "kept_closed"] += 1
        alt = [nice(x) for x in {den, du_u, du_e} if x and x != name]
        out_rows.append(dict(
            src="sirene", src_id=f"siret:{siret}", license="etalab-2.0", name=nice(name),
            brand=detect_brand(name, None, cat) or (big and (brand_within(den, cat) or brand_within(du_u, cat)))
            or None, cat=cat, lat=lat, lon=lon, street=nice(street), postcode=cp,
            city=nice(city), citycode=commune, status=status, updated=_ts(upd), conf=None, provider="SIRENE",
            names_alt=alt, attrs=json.dumps({"naf": naf, "created": str(created) if created else None, "state_since": str(since),
                                             "geo_quality": q, **({"hq_unsigned": True} if hq else {})})))
    write_obs(out_rows, out)
    return stats


# --- Prix des carburants ---------------------------------------------------------------------------------------

_FUEL_SERVICES = {
    "Toilettes publiques": "toilets", "Boutique alimentaire": "shop_food", "Boutique non alimentaire": "shop",
    "Restauration à emporter": "takeaway", "Restauration sur place": "restaurant", "Bornes électriques": "ev_charging",
    "DAB (Distributeur automatique de billets)": "atm", "Station de gonflage": "air", "Lavage automatique": "car_wash",
    "Lavage manuel": "car_wash_manual", "Wifi": "wifi", "Aire de camping-cars": "motorhome", "Douches": "showers",
    "Bar": "bar", "Relais colis": "parcel", "Piste poids lourds": "hgv", "Laverie": "laundry",
    "Espace bébé": "baby_changing", "Automate CB 24/24": "card_24_7", "Vente de gaz domestique (Butane, Propane)": "gas",
}


def fuel(path: str, deps: list[str], out: str) -> dict:
    data = json.load(open(path, encoding="utf-8"))
    out_rows = []
    for d in data:
        cp = str(d.get("cp") or "")
        if not any(cp.startswith(x) for x in deps):
            continue
        g = d.get("geom") or {}
        if not g.get("lat"):
            continue
        services = sorted({_FUEL_SERVICES.get(s, None) for s in
                           (json.loads(d["services"]).get("service", []) if d.get("services") else [])} - {None})
        prices = json.loads(d["prix"]) if d.get("prix") else []
        if isinstance(prices, dict):
            prices = [prices]
        fuels = sorted({p["@nom"] for p in prices})
        upd = max((_ts(p.get("@maj")) or 0 for p in prices), default=0) or None
        oh = hours_mod.from_prix_carburants(d.get("horaires"))
        attrs = {"fuel_types": fuels, "services": services, "highway": d.get("pop") == "A"}
        if oh:
            attrs["opening_hours"] = oh
        # Card payment at the pump around the clock: a fact of the register, not the hours of the shop.
        if d.get("horaires_automate_24_24") == "Oui":
            attrs["pay_at_pump_24_7"] = True
        out_rows.append(dict(
            src="fuel", src_id=f"fuel:{d['id']}", license="etalab-2.0", name=None, brand=None,
            cat="mobility.fuel", lat=g["lat"], lon=g["lon"], street=nice(d.get("adresse")), postcode=cp,
            city=nice(d.get("ville")), status="open", updated=upd, provider="prix-carburants",
            attrs=json.dumps(attrs, ensure_ascii=False)))
    write_obs(out_rows, out)
    return {"kept": len(out_rows)}


# --- IRVE (link only) ------------------------------------------------------------------------------------------

def irve_stations(csv: str, bbox: tuple[float, float, float, float], out: str) -> dict:
    """One row per IRVE station (id_station_itinerance) inside bbox: position, max power, connectors.
    Kept apart (chargers flow): only used to attach 'ev_charging' facts and charger links to places."""
    con = _duckdb()
    xmin, ymin, xmax, ymax = bbox
    con.execute(f"""
      COPY (
        WITH p AS (
          SELECT *, try_cast(trim(split_part(trim(coordonneesXY, '[] '), ',', 1)) AS DOUBLE) lon,
                    try_cast(trim(split_part(trim(coordonneesXY, '[] '), ',', 2)) AS DOUBLE) lat
          FROM read_csv('{csv}', all_varchar=true, header=true))
        SELECT id_station_itinerance station, any_value(nom_station) name, any_value(nom_enseigne) brand,
               any_value(nom_operateur) operator, any_value(implantation_station) implantation,
               any_value(adresse_station) address, any_value(code_insee_commune) citycode,
               avg(lat) lat, avg(lon) lon, count(*) pdc,
               max(try_cast(puissance_nominale AS DOUBLE)) max_kw,
               bool_or(lower(prise_type_combo_ccs) IN ('true','1')) ccs, bool_or(lower(prise_type_2) IN ('true','1')) t2,
               bool_or(lower(prise_type_chademo) IN ('true','1')) chademo, bool_or(lower(prise_type_ef) IN ('true','1')) ef,
               any_value(horaires) opening, any_value(condition_acces) access_cond, max(date_maj) updated
        FROM p WHERE lat BETWEEN {ymin} AND {ymax} AND lon BETWEEN {xmin} AND {xmax} AND id_station_itinerance IS NOT NULL
        GROUP BY 1) TO '{out}' (FORMAT parquet)""")
    return {"stations": con.execute(f"SELECT count(*) FROM '{out}'").fetchone()[0]}


# --- Annuaire de l'administration (service-public.fr) -------------------------------------------------------------
# Licence Ouverte 2.0 (DILA). Only services with a public reception; the people attached to a service
# (affectation_personne) are personal data and are never read.

_ANNUAIRE_CAT = {
    "mairie": "services.townhall", "mairie_mobile": None, "police_municipale": "services.police",
    "gendarmerie": "services.police", "commissariat_police": "services.police",
    **{k: "services.public_service" for k in (
        "france_services", "france_travail", "cpam", "caf", "carsat", "msa", "sip", "sie", "tresorerie",
        "sous_pref", "prefecture", "mission_locale", "point_justice", "mds", "pmi", "cio", "ccas",
        "point_accueil_numerique", "maison_handicapees", "mda", "cij", "urssaf", "centre_impots_fonciers",
        "pif", "prudhommes", "tribunal_judiciaire", "tgi", "ti")},
}
_DAYS = {"Lundi": "Mo", "Mardi": "Tu", "Mercredi": "We", "Jeudi": "Th", "Vendredi": "Fr", "Samedi": "Sa",
         "Dimanche": "Su"}


def annuaire_hours(raw: str | None) -> str | None:
    """plage_ouverture JSON -> opening_hours. None when empty or when a range has a free-text comment (often an
    exception we cannot read reliably): unknown stays unknown."""
    if not raw:
        return None
    parts = []
    for p in json.loads(raw):
        if (p.get("commentaire") or "").strip():
            return None
        d1, d2 = _DAYS.get(p.get("nom_jour_debut")), _DAYS.get(p.get("nom_jour_fin") or p.get("nom_jour_debut"))
        if not d1 or not d2:
            return None
        spans = [f"{p[f'valeur_heure_debut_{i}'][:5]}-{p[f'valeur_heure_fin_{i}'][:5]}" for i in (1, 2)
                 if p.get(f"valeur_heure_debut_{i}") and p.get(f"valeur_heure_fin_{i}")]
        if not spans:
            return None
        parts.append(f"{d1 if d1 == d2 else d1 + '-' + d2} {','.join(spans)}")
    return "; ".join(parts) or None


def annuaire(path: str, deps: list[str], out: str) -> dict:
    """Export JSON of api-lannuaire-administration (records of the départements)."""
    rows, skipped = [], 0
    for d in json.load(open(path, encoding="utf-8")):
        if not any(str(d.get("code_insee_commune") or "").startswith(x) for x in deps):
            continue
        pivot = json.loads(d["pivot"]) if d.get("pivot") else []
        cat = _ANNUAIRE_CAT.get(pivot[0]["type_service_local"]) if pivot else None
        addr = next((a for a in json.loads(d.get("adresse") or "[]") if a.get("latitude")), None)
        if not cat or not addr:
            skipped += 1
            continue
        tel = json.loads(d["telephone"])[0]["valeur"] if d.get("telephone") and json.loads(d["telephone"]) else None
        web = json.loads(d["site_internet"])[0]["valeur"] if d.get("site_internet") and json.loads(
            d["site_internet"]) else None
        attrs = {"service_type": pivot[0]["type_service_local"]}
        oh = annuaire_hours(d.get("plage_ouverture"))
        if oh:
            attrs["opening_hours"] = oh
        rows.append(dict(
            src="annuaire", src_id=f"spl:{d['id']}", license="etalab-2.0", name=d["nom"], brand=None, cat=cat,
            lat=float(addr["latitude"]), lon=float(addr["longitude"]), street=addr.get("numero_voie") or None,
            postcode=addr.get("code_postal"), city=addr.get("nom_commune"), citycode=d.get("code_insee_commune"),
            phone=phone_e164(tel) if tel else None, website=web, status="open",
            updated=_ts(d.get("date_modification_datetime")), provider="service-public.fr",
            attrs=json.dumps(attrs, ensure_ascii=False)))
    write_obs(rows, out)
    return {"kept": len(rows), "skipped": skipped, "with_hours": sum('"opening_hours"' in r["attrs"] for r in rows)}
