#!/usr/bin/env python3
"""Build VoltNav's vehicle catalogue (first launch and garage "add a vehicle") from four open datasets.

Electric cars: OpenEV Data (https://github.com/open-ev-data/open-ev-data-dataset), CDLA-Permissive-2.0.
  The layered `src/` fragments are merged as the dataset documents it (base.json < year file < variant file;
  objects deep-merged, arrays and scalars replaced). Only vehicles sold in France ("FR" in markets) are kept.
Combustion and hybrid cars: ADEME Car Labelling (https://www.data.gouv.fr/datasets/ademe-car-labelling),
  Licence Ouverte 2.0. Electric rows of this file are not used: OpenEV has the battery and charging figures.
Older electric cars (2011-2020): open-ev-data of 2020 (https://github.com/OpenChargingCloud/open-ev-data), MIT.
Older combustion and hybrid cars (2012-2015): the yearly ADEME files of the cars sold in France
  (https://www.data.gouv.fr/datasets/emissions-de-co2-et-de-polluants-des-vehicules-commercialises-en-france),
  Licence Ouverte. One entry per make, model, energy and power; consumption on the NEDC cycle, marked as such.
Cars none of them lists yet: CHECKED_ENTRIES below, copied by hand from the manufacturer's sheets.

Usage:
  python3 -I tools/volt/vehicle_catalog.py --openev OPEN_EV_CHECKOUT --ademe ADEME_CSV \\
    --openev2020 EV_DATA_JSON --ademe-old 2012=A.csv 2013=B.csv 2014=C.csv 2015=D.csv \\
    --out android/app/src/main/assets/volt/vehicle_catalog.json

Format (version 1, documented in docs/volt/VEHICLE_CATALOG.md): one JSON object with "version", "generated",
"sources" and "entries". Unknown figures are left out, never set to zero. The app marks every figure with the
provenance "provider" (a third-party dataset), which the driver can correct.
"""

import argparse
import csv
import glob
import json
import os
import re
from datetime import date

OPENEV_SOURCE = {
    "id": "openev",
    "name": "OpenEV Data",
    "url": "https://github.com/open-ev-data/open-ev-data-dataset",
    "licence": "CDLA-Permissive-2.0",
}
ADEME_SOURCE = {
    "id": "ademe",
    "name": "ADEME, Car Labelling",
    "url": "https://www.data.gouv.fr/datasets/ademe-car-labelling",
    "licence": "Licence Ouverte 2.0",
}

OPENEV2020_SOURCE = {
    "id": "openev2020",
    "name": "Open EV Data 2020",
    "url": "https://github.com/OpenChargingCloud/open-ev-data",
    "licence": "MIT",
}
ADEME_OLD_SOURCE = {
    "id": "ademe-old",
    "name": "ADEME, véhicules commercialisés en France 2012-2015",
    "url": "https://www.data.gouv.fr/datasets/"
           "emissions-de-co2-et-de-polluants-des-vehicules-commercialises-en-france",
    "licence": "Licence Ouverte",
}

HYUNDAI_SOURCE = {
    "id": "hyundai",
    "name": "Hyundai, fiches techniques Inster ; capacité utile : ev-database.org",
    "url": "https://www.hyundai.news/eu/models/electrified/inster/press-kit/all-new-inster.html",
    "licence": "Figures only, checked by hand (docs/volt/VEHICLE_CATALOG.md)",
}

# Cars sold in France that no open dataset lists yet, checked by hand: documents and pages in
# docs/volt/VEHICLE_CATALOG.md. The range is the lowest official one of the version (17-inch wheels).
_INSTER = {"make": "Hyundai", "model": "Inster", "year": 2025, "yearTo": 2026, "powertrain": "ELECTRIC", "kind": "CAR",
           "maxAcKw": 11.0, "lengthMm": 3825, "widthMm": 1610, "heightMm": 1610, "source": "hyundai"}
_INSTER_49 = {**_INSTER, "usableKwh": 46.0, "maxDcKw": 85, "wltpKm": 359}
CHECKED_ENTRIES = [
    {"id": "hyundai:inster/42", **_INSTER, "variant": "42 kWh", "usableKwh": 39.0, "maxDcKw": 74, "wltpKm": 323,
     "massKg": 1386},
    {"id": "hyundai:inster/49", **_INSTER_49, "variant": "49 kWh", "massKg": 1416},
    {"id": "hyundai:inster/cross-49", **_INSTER_49, "variant": "Cross 49 kWh", "massKg": 1439, "lengthMm": 3845},
]

# One name per make whatever the source writes, so that the driver finds each make once.
MAKES = {
    "ALFA-ROMEO": "Alfa Romeo", "B.M.W.": "BMW", "BMW": "BMW", "BMW I": "BMW", "BYD": "BYD", "CITROEN": "Citroën",
    "DS": "DS", "DS AUTOMOBILES": "DS", "JAGUAR LAND ROVER LIMITED": "Land Rover", "LAMBORGHIN": "Lamborghini",
    "M.G.": "MG", "MG": "MG", "MG MOTOR": "MG", "MERCEDES": "Mercedes-Benz", "MERCEDES AMG": "Mercedes-Benz",
    "MERCEDES BENZ": "Mercedes-Benz", "MERCEDES-BENZ": "Mercedes-Benz", "QUATTRO": "Audi", "ROLLS ROYC": "Rolls-Royce",
    "ROLLS ROYCE": "Rolls-Royce", "SKODA": "Škoda", "SAIC": "Maxus", "AIRWAYS": "Aiways", "SSANGYONG": "SsangYong",
}
JAGUAR_MODELS = ("F-TYPE", "XF", "XJ", "XK", "XE")
# Converters and prototypes: their cars are listed under the manufacturer's own name.
SKIPPED_MAKES = {"DANGEL", "RENAULT TECH", "FORD-CNG-TECHNIK"}
OLD_MODELS = {("Renault", "MEGANE SCENIC"): "Scenic", ("Audi", "AUDI TT"): "TT", ("Audi", "AUDI TTS"): "TTS",
              ("Audi", "AUDI TT RS"): "TT RS"}


def make_name(raw, model=""):
    key = raw.strip().upper()
    if key == "JAGUAR LAND ROVER LIMITED" and model.upper().startswith(JAGUAR_MODELS):
        return "Jaguar"
    if key in MAKES:
        return MAKES[key]
    if len(key) <= 3:
        return key
    return raw.strip().title() if raw.strip().isupper() or raw.strip().islower() else raw.strip()


def model_name(raw):
    """"SERIE 3" -> "Serie 3", "DS3", "RCZ" and "C4" kept: short words and those with digits are names."""
    return " ".join(w if len(w) <= 3 or re.search(r"\d", w) else w.capitalize() for w in raw.strip().upper().split())


# ADEME "Energie" column -> (powertrain, fuel). Rows with other values are skipped.
ADEME_ENERGY = {
    "ESSENCE": ("PETROL", "SP95_E10"),
    "GAZOLE": ("DIESEL", "DIESEL"),
    "ESS+ELEC HNR": ("HYBRID", "SP95_E10"),
    "GAZ+ELEC HNR": ("HYBRID", "DIESEL"),
    "ELEC+ESSENC HR": ("PLUG_IN_HYBRID", "SP95_E10"),
    "ELEC+GAZOLE HR": ("PLUG_IN_HYBRID", "DIESEL"),
    "SUPERETHANOL": ("PETROL", "E85"),
    "ESS+G.P.L.": ("PETROL", "LPG"),
}
OPENEV_KIND = {"van": "VAN", "pickup": "CAR"}

# OpenEV figures proven wrong for the cars sold in France, replaced at generation (docs/volt/VEHICLE_CATALOG.md).
# Hyundai Kona Electric 2023-2025 is the 2nd generation (SX2), but OpenEV gives 36/58 kWh, 305/484 km and 4180 mm:
# none of its versions (1st gen: 39.2/64 kWh, 305/484 km). ev-database cars 1829 (48 kWh) and 1830 (65 kWh).
_KONA_SX2_48 = {"usableKwh": 48.4, "maxAcKw": 11, "maxDcKw": 75, "wltpKm": 377, "massKg": 1690,
                "lengthMm": 4355, "widthMm": 1825, "heightMm": 1575, "variant": "48 kWh"}
_KONA_SX2_65 = {"usableKwh": 65.4, "maxAcKw": 11, "maxDcKw": 105, "wltpKm": 514, "massKg": 1773,
                "lengthMm": 4355, "widthMm": 1825, "heightMm": 1575, "variant": "65 kWh"}
OPENEV_CORRECTIONS = {}
for _year in (2023, 2024, 2025):
    OPENEV_CORRECTIONS[f"openev:hyundai/kona_electric/{_year}/kona_electric"] = _KONA_SX2_48
    OPENEV_CORRECTIONS[f"openev:hyundai/kona_electric/{_year}/kona_electric_long_range"] = _KONA_SX2_65
# Still sold unchanged in 2026 (Hyundai France price list, November 2026: 65.4 kWh, 514 km, 1773 kg). VoltNav's own
# profile already offers the 48 kWh one for these years: named twice, it would only confuse.
OPENEV_CORRECTIONS["openev:hyundai/kona_electric/2025/kona_electric_long_range"] = {**_KONA_SX2_65, "yearTo": 2026}


def corrected(entry):
    fix = OPENEV_CORRECTIONS.get(entry["id"])
    return {**entry, **fix} if fix else entry


def merge(low, high):
    if isinstance(low, dict) and isinstance(high, dict):
        out = dict(low)
        for key, value in high.items():
            out[key] = merge(low[key], value) if key in low else value
        return out
    return high


def openev_vehicles(root):
    for base_path in sorted(glob.glob(os.path.join(root, "src", "*", "*", "base.json"))):
        model_dir = os.path.dirname(base_path)
        base = json.load(open(base_path, encoding="utf-8"))
        for year_dir in sorted(glob.glob(os.path.join(model_dir, "*", ""))):
            slugs = sorted(os.path.basename(f)[:-5] for f in glob.glob(os.path.join(year_dir, "*.json")))
            # A year base file is one no other file of the folder is a prefix of.
            heads = [s for s in slugs if not any(o != s and s.startswith(o + "_") for o in slugs)]
            for head in heads:
                vehicle = merge(base, json.load(open(os.path.join(year_dir, head + ".json"), encoding="utf-8")))
                yield os.path.relpath(os.path.join(year_dir, head), os.path.join(root, "src")), vehicle
                for slug in slugs:
                    if slug != head and slug.startswith(head + "_"):
                        variant = merge(vehicle, json.load(open(os.path.join(year_dir, slug + ".json"), encoding="utf-8")))
                        yield os.path.relpath(os.path.join(year_dir, slug), os.path.join(root, "src")), variant


def positive(value):
    return value if isinstance(value, (int, float)) and value > 0 else None


def openev_entry(path, v):
    battery = v.get("battery", {})
    charging = v.get("charging", {})
    wltp = [r.get("range_km") for r in v.get("range", {}).get("rated", []) if r.get("cycle") == "wltp"]
    dims = v.get("dimensions", {})
    trim = (v.get("trim") or {}).get("name")
    variant = (v.get("variant") or {}).get("name")
    parts = [x for x in (trim if trim and trim.lower() != "base" else None, variant) if x]
    label = " ".join(dict.fromkeys(parts))  # trim and variant often repeat the same name
    entry = {
        "id": "openev:" + path.replace(os.sep, "/"),
        "make": make_name(v["make"]["name"]),
        "model": v["model"]["name"],
        "year": v.get("year"),
        "variant": label or None,
        "powertrain": "ELECTRIC",
        "kind": OPENEV_KIND.get(v.get("vehicle_type"), "CAR"),
        "usableKwh": positive(battery.get("pack_capacity_kwh_net")),
        "maxAcKw": positive(charging.get("ac", {}).get("max_power_kw")),
        "maxDcKw": positive(charging.get("dc", {}).get("max_power_kw")),
        "wltpKm": positive(wltp[0]) if wltp else None,
        "massKg": positive(v.get("weights", {}).get("curb_weight_kg")),
        "lengthMm": positive(dims.get("length_mm")),
        "widthMm": positive(dims.get("width_mm")),
        "heightMm": positive(dims.get("height_mm")),
        "source": "openev",
    }
    return {k: val for k, val in entry.items() if val is not None}


def number(text):
    text = (text or "").strip().replace(",", ".")
    try:
        return positive(round(float(text), 3))
    except ValueError:
        return None


def ademe_entries(csv_path, year):
    best = {}
    with open(csv_path, encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f, delimiter=";"):
            mapping = ADEME_ENERGY.get(row["Energie"].strip())
            if not mapping:
                continue
            powertrain, fuel = mapping
            raw_model = row["Libellé modèle"].strip()
            variant = " ".join(row["Description Commerciale"].split())
            # The max of the WLTP range: options and wheels make the min optimistic.
            liters = number(row["Conso vitesse mixte Max"]) or number(row["Conso vitesse mixte Min"])
            key = (row["Marque"].strip().title(), raw_model.title(), variant, powertrain, fuel)
            entry = {
                "id": "ademe:" + "|".join(key).lower(),
                "make": make_name(row["Marque"], raw_model),
                "model": model_name(raw_model),
                "year": year,
                "variant": variant,
                "powertrain": powertrain,
                "fuel": fuel,
                "kind": "VAN" if "MINIBUS" in row["Carrosserie"] or "FOURGON" in row["Carrosserie"] else "CAR",
                "liters100km": liters,
                "electricWhKm": number(row["Conso elec Max"]) if powertrain == "PLUG_IN_HYBRID" else None,
                "electricRangeKm": number(row["Autonomie elec Min"]) if powertrain == "PLUG_IN_HYBRID" else None,
                "massKg": number(row["Poids à vide"]),
                "source": "ademe",
            }
            entry = {k: val for k, val in entry.items() if val is not None}
            previous = best.get(key)
            # Same car listed with several gearboxes or options: keep the highest consumption (cautious).
            if previous is None or entry.get("liters100km", 0) > previous.get("liters100km", 0):
                best[key] = entry
    return list(best.values())


# Yearly files: energy code and "hybride" column -> (powertrain, fuel). FE = superethanol, GP = LPG, natural gas left out.
OLD_ENERGY = {
    ("ES", "non"): ("PETROL", "SP95_E10"), ("GO", "non"): ("DIESEL", "DIESEL"), ("FE", "non"): ("PETROL", "E85"),
    ("GP/ES", "non"): ("PETROL", "LPG"), ("ES", "oui"): ("HYBRID", "SP95_E10"), ("EH", "oui"): ("HYBRID", "SP95_E10"),
    ("GO", "oui"): ("HYBRID", "DIESEL"), ("GH", "oui"): ("HYBRID", "DIESEL"),
    ("EE", "oui"): ("PLUG_IN_HYBRID", "SP95_E10"), ("GL", "oui"): ("PLUG_IN_HYBRID", "DIESEL"),
}


def old_rows(year, path):
    with open(path, encoding="latin1", newline="") as f:
        rows = csv.reader(f, delimiter=";")
        next(rows)
        for row in rows:
            o = 1 if year >= 2015 else 0  # one more column from 2015 on
            if len(row) < 23 + o:
                continue
            row = [c.strip() for c in row]
            yield {"make": row[0], "model": row[1], "name": row[3 + o], "energy": (row[6 + o], row[7 + o]),
                   "kw": number(row[9 + o]), "liters": number(row[(15 if o else 13)]),
                   "mass": number(row[22 if o else 20])}


def ademe_old_entries(files):
    groups = {}
    for year, path in sorted(files.items()):
        for row in old_rows(year, path):
            mapping = OLD_ENERGY.get(row["energy"])
            if not mapping or row["make"].upper() in SKIPPED_MAKES or not row["liters"] or not row["kw"]:
                continue
            make = make_name(row["make"], row["model"])
            model = OLD_MODELS.get((make, row["model"].upper())) or model_name(row["model"])
            group = groups.setdefault((make, model, *mapping, round(row["kw"])), {"years": set(), "rows": []})
            group["years"].add(year)
            group["rows"].append(row)
    for (make, model, powertrain, fuel, kw), group in groups.items():
        rows = group["rows"]
        masses = sorted(r["mass"] for r in rows if r["mass"])
        # The shortest commercial name is the one without the options of a given version.
        name = min((r["name"] for r in rows if r["name"]), key=lambda n: (len(n), n), default="")
        name = " ".join(name.split())
        entry = {
            "id": "ademe-old:" + "|".join((make, model, powertrain, fuel, str(kw))).lower(),
            "make": make,
            "model": model,
            "year": min(group["years"]),
            "yearTo": max(group["years"]),
            "variant": name if "ch)" in name else f"{name} ({round(kw * 1.35962)}ch)".strip(),
            "powertrain": powertrain,
            "fuel": fuel,
            "kind": "CAR",
            "liters100km": sorted(r["liters"] for r in rows)[len(rows) // 2],
            "cycle": "NEDC",
            "massKg": masses[len(masses) // 2] if masses else None,
            "source": "ademe-old",
        }
        yield {k: v for k, v in entry.items() if v is not None}


OPENEV2020_PORTS = {"ccs": "CCS", "chademo": "CHADEMO", "type2": "TYPE2"}


def openev2020_entries(path):
    for v in json.load(open(path, encoding="utf-8"))["data"]:
        usable = positive(v.get("usable_battery_size"))
        if v.get("type") != "bev" or not usable:
            continue
        dc = v.get("dc_charger") or {}
        curve = [[p["percentage"], p["power"]] for p in dc.get("charging_curve") or []]
        ports = [OPENEV2020_PORTS[p] for p in v["ac_charger"]["ports"] + (dc.get("ports") or []) if p in OPENEV2020_PORTS]
        mean = positive((v.get("energy_consumption") or {}).get("average_consumption"))
        entry = {
            "id": "openev2020:" + v["id"],
            "make": make_name(v["brand"]),
            "model": v["model"].strip(),
            "year": v.get("release_year"),
            "variant": (v.get("variant") or "").strip() or None,
            "powertrain": "ELECTRIC",
            "kind": "CAR",
            "usableKwh": usable,
            "maxAcKw": positive(v["ac_charger"].get("max_power")),
            "maxDcKw": positive(dc.get("max_power")),
            "noDc": None if dc else True,
            "dcCurve": curve if curve and not dc.get("is_default_charging_curve", True) else None,
            "connectors": sorted(set(ports)) or None,
            "meanWhKm": round(mean * 10) if mean else None,
            "source": "openev2020",
        }
        yield {k: val for k, val in entry.items() if val is not None}


def sort_key(e):
    return e["make"].lower(), e["model"].lower(), -e.get("year", 0), e.get("variant", ""), e["id"]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--openev", required=True)
    parser.add_argument("--ademe", required=True)
    parser.add_argument("--ademe-year", type=int, default=date.today().year, help="year the ADEME file was downloaded")
    parser.add_argument("--openev2020", required=True)
    parser.add_argument("--ademe-old", nargs="+", required=True, metavar="YEAR=CSV")
    parser.add_argument("--out", required=True)
    a = parser.parse_args()
    parts = {
        "OpenEV": [corrected(openev_entry(p, v)) for p, v in openev_vehicles(a.openev) if "FR" in v.get("markets", [])],
        "ADEME": ademe_entries(a.ademe, a.ademe_year),
        "Open EV Data 2020": list(openev2020_entries(a.openev2020)),
        "ADEME 2012-2015": list(ademe_old_entries({int(f.split("=")[0]): f.split("=", 1)[1] for f in a.ademe_old})),
        "checked by hand": CHECKED_ENTRIES,
    }
    entries = sorted((e for part in parts.values() for e in part), key=sort_key)
    catalogue = {
        "version": 1,
        "generated": date.today().isoformat(),
        "sources": [OPENEV_SOURCE, ADEME_SOURCE, OPENEV2020_SOURCE, ADEME_OLD_SOURCE, HYUNDAI_SOURCE],
        "entries": entries,
    }
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(catalogue, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print(", ".join(f"{len(p)} {n}" for n, p in parts.items()), "->", a.out)


if __name__ == "__main__":
    main()
