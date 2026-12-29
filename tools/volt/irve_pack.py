#!/usr/bin/env python3
"""Build Volt's charging-station pack from the consolidated French IRVE file.

Source: https://transport.data.gouv.fr/datasets/fichier-consolide-des-bornes-de-recharge-pour-vehicules-electriques
Licence: Licence Ouverte / Open Licence 2.0 (Etalab). Attribution is written in the pack header.

Usage: python3 -I tools/volt/irve_pack.py irve.csv android/app/src/main/assets/volt/irve_stations.pack

The pack is gzip-compressed TSV. It is not named .gz because aapt would unpack and rename it in the APK.

One row per station (id_station_itinerance), points of charge aggregated:
id, lat, lon, max_kw, connectors (C=CCS, T=Type 2, H=CHAdeMO), points, network, name, card (1/0/empty), pricing,
town (consolidated_commune, else read in adresse_station; packs built before Alpha 4 campaign 3 have no town column),
hours (horaires as published, empty when the points of the station disagree; packs built before 6.1 have none),
how many of the points give 50 kW or more,
doubts (letters, empty when none; packs built before 28/12/2026 have no such column): I = id cut short (the operator
prefix alone), O = the station not updated for OLD_YEARS years, S = its producer's file not republished for STALE_YEARS
years, both counted back from the newest date of the file. Such a station is shown « à confirmer » and the planner takes
it only when no other one makes the trip possible.
Stations with "Accès réservé" are dropped: they are not open to the public. Two operators open to all are declared so by
mistake in one of the feeds (OPEN_TO_ALL) and are kept where the bank card is taken.

The app converts the same CSV on the phone with IrveCsv.kt (android/libs/ev): keep both in sync.
"""

import csv
import gzip
import re
import sys
from datetime import date

PRICING_MAX = 80
# Longer hours are left out rather than cut.
HOURS_MAX = 400
# A station of 120 kW often has 22 kW points too: those of this power or more are counted apart.
FAST_KW = 50


# Electra (declared open to all in its own file on data.gouv.fr, 27/12/2026) and IONITY (same, under its former ids):
# QualiCharge publishes both as "Accès réservé".
OPEN_TO_ALL = ("FRELC", "FRIOY")
# Doubts (see the docstring). An id is FR, three characters of the operator, P and at least one more.
SHORT_ID = 6
OLD_YEARS = 3
STALE_YEARS = 2
# Former ids of the same stations: left out as soon as the new ones are there.
FORMER_IDS = {"FRION": "FRIOY"}


# The town in adresse_station, since the file has no consolidated_commune any more: same rules as AddressTown.kt.
AFTER_POSTCODE = re.compile(r"(?:^|[^0-9])[0-9]{5}[ ,]+([^ ,(0-9][^,(0-9]*)")
BEFORE_POSTCODE = re.compile(r"(?:^|,)([^,(0-9]+)[ ,]+[0-9]{5}(?:[ ,]+France)?$", re.I)
TAIL = re.compile(r"[ -]+(?:cedex|france)$", re.I)
TOWN = re.compile(r"[^\W\d_](?:[^\W\d_]|[ '’./-]){1,44}")
NOT_A_TOWN = re.compile(
    r"(?:france|fr|cedex|(?:rue|route|rte|avenue|av\.?|boulevard|bd|chemin|chem\.?|place|pl\.?|parking|"
    r"all[ée]e|impasse|quai|zone|za|zi|zac)(?: .*)?)", re.I)


def repaired(text):
    """UTF-8 read as Latin-1, sometimes twice, before it was published."""
    if "Ã" not in text:
        return text
    try:
        return repaired(text.encode("latin-1").decode("utf-8"))
    except UnicodeError:
        return text


def clean(text):
    return " ".join(repaired(text).replace("\t", " ").split())


def town(address):
    for pattern in (AFTER_POSTCODE, BEFORE_POSTCODE):
        found = pattern.findall(address)
        if found:
            name = TAIL.sub("", found[-1].strip(" -."))
            if TOWN.fullmatch(name) and not NOT_A_TOWN.fullmatch(name):
                return name
    return ""


def power_kw(raw):
    try:
        value = float(raw)
    except ValueError:
        return None
    # A few operators publish watts instead of kilowatts.
    return value / 1000 if value >= 1000 else value


def is_open(row):
    access = row["condition_acces"].strip().lower()
    return access == "accès libre" or (access == "accès réservé" and row["paiement_cb"].strip().lower() == "true"
                                       and row["id_station_itinerance"].strip().startswith(OPEN_TO_ALL))


def network(row):
    """The brand, or the operator when the brand is a reference ("692") or only repeats the name of the station."""
    brand, operator, name = (clean(row[k]) for k in ("nom_enseigne", "nom_operateur", "nom_station"))
    if not any(c.isalpha() for c in brand):
        return operator
    if not name or not operator or name.lower() not in brand.lower():
        return brand
    first = operator.split(" ")[0]
    if brand.lower().startswith(first.lower()):
        return first
    return operator if brand.lower() == name.lower() else brand


def years_before(day, years):
    """The same day [years] earlier, as yyyy-mm-dd (29 February falls back to the 28th)."""
    y, m, d = (int(x) for x in day.split("-"))
    return date(y - years, m, min(d, 28) if m == 2 else d).isoformat()


def station_doubts(sid, updated, published, newest):
    """Letters of the doubts on a station (see the docstring); dates as yyyy-mm-dd, an empty one says nothing."""
    letters = ""
    if len(sid.replace("*", "")) <= SHORT_ID:
        letters += "I"
    if newest and updated and updated < years_before(newest, OLD_YEARS):
        letters += "O"
    if newest and published and published < years_before(newest, STALE_YEARS):
        letters += "S"
    return letters


def main(src, dst):
    stations = {}
    newest = ""
    with open(src, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            if not is_open(row):
                continue
            sid = row["id_station_itinerance"].strip()
            try:
                lat = float(row["consolidated_latitude"])
                lon = float(row["consolidated_longitude"])
            except ValueError:
                continue
            if not sid or not (-90 <= lat <= 90 and -180 <= lon <= 180) or (lat == 0 and lon == 0):
                continue
            newest = max(newest, row["datagouv_last_modified"])
            s = stations.setdefault(sid, {
                "lat": lat, "lon": lon, "kw": 0.0, "conn": set(), "pdc": set(), "fast": set(),
                "network": network(row),
                "name": clean(row["nom_station"]), "card": None, "pricing": clean(row["tarification"])[:PRICING_MAX],
                "town": clean(row.get("consolidated_commune", "")) or town(clean(row.get("adresse_station", ""))),
                "hours": None, "updated": "", "published": "",
            })
            s["updated"] = max(s["updated"], row.get("date_maj", "").strip()[:10])
            s["published"] = max(s["published"], row["datagouv_last_modified"].strip()[:10])
            kw = power_kw(row["puissance_nominale"])
            if kw:
                s["kw"] = max(s["kw"], kw)
            for col, letter in (("prise_type_combo_ccs", "C"), ("prise_type_2", "T"), ("prise_type_chademo", "H")):
                if row[col].strip().lower() == "true":
                    s["conn"].add(letter)
            point = row["id_pdc_itinerance"].strip() or str(len(s["pdc"]))
            s["pdc"].add(point)
            if kw and kw >= FAST_KW:
                s["fast"].add(point)
            hours = clean(row.get("horaires", ""))
            hours = hours if len(hours) <= HOURS_MAX else ""
            s["hours"] = hours if s["hours"] in (None, hours) else ""
            card = row["paiement_cb"].strip().lower()
            if card in ("true", "false"):
                s["card"] = (s["card"] or False) or card == "true"

    with gzip.open(dst, "wt", encoding="utf-8", compresslevel=9) as out:
        out.write("# Volt IRVE pack v1\n")
        out.write("# Source: fichier consolidé des bornes de recharge IRVE, transport.data.gouv.fr\n")
        out.write("# Licence Ouverte / Open Licence 2.0 (Etalab)\n")
        out.write(f"# Source last modified: {newest[:10]}; generated: {date.today().isoformat()}\n")
        operators = {sid[:5] for sid in stations}
        for sid in sorted(stations):
            s = stations[sid]
            if FORMER_IDS.get(sid[:5]) in operators:
                continue
            if s["kw"] <= 0 or not s["conn"]:
                continue
            doubts = station_doubts(sid, s["updated"], s["published"], newest[:10])
            card = "" if s["card"] is None else ("1" if s["card"] else "0")
            conn = "".join(sorted(s["conn"]))
            out.write(f"{sid}\t{s['lat']:.5f}\t{s['lon']:.5f}\t{s['kw']:g}\t{conn}\t{len(s['pdc'])}\t"
                      f"{s['network']}\t{s['name']}\t{card}\t{s['pricing']}\t{s['town']}\t"
                      f"{s['hours']}\t{len(s['fast'])}\t{doubts}\n")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
