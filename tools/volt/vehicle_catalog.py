#!/usr/bin/env python3
"""Build VoltNav's vehicle catalogue (garage "add a vehicle" search) from two open datasets.

Electric cars: OpenEV Data (https://github.com/open-ev-data/open-ev-data-dataset), CDLA-Permissive-2.0.
  The layered `src/` fragments are merged as the dataset documents it (base.json < year file < variant file;
  objects deep-merged, arrays and scalars replaced). Only vehicles sold in France ("FR" in markets) are kept.
Combustion and hybrid cars: ADEME Car Labelling (https://www.data.gouv.fr/datasets/ademe-car-labelling),
  Licence Ouverte 2.0. Electric rows of this file are not used: OpenEV has the battery and charging figures.

Usage:
  python3 -I tools/volt/vehicle_catalog.py OPEN_EV_CHECKOUT ADEME_CSV android/app/src/main/assets/volt/vehicle_catalog.json

Format (version 1, documented in docs/volt/VEHICLE_CATALOG.md): one JSON object with "version", "generated",
"sources" and "entries". Unknown figures are left out, never set to zero. The app marks every figure with the
provenance "provider" (a third-party dataset), which the driver can correct.
"""

import csv
import glob
import json
import os
import sys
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
        "make": v["make"]["name"],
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
        return positive(float(text))
    except ValueError:
        return None


def ademe_entries(csv_path):
    best = {}
    with open(csv_path, encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f, delimiter=";"):
            mapping = ADEME_ENERGY.get(row["Energie"].strip())
            if not mapping:
                continue
            powertrain, fuel = mapping
            make = row["Marque"].strip().title()
            model = row["Libellé modèle"].strip().title()
            variant = " ".join(row["Description Commerciale"].split())
            # The max of the WLTP range: options and wheels make the min optimistic.
            liters = number(row["Conso vitesse mixte Max"]) or number(row["Conso vitesse mixte Min"])
            key = (make, model, variant, powertrain, fuel)
            entry = {
                "id": "ademe:" + "|".join(key).lower(),
                "make": make,
                "model": model,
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


def main(openev_root, ademe_csv, out_path):
    electric = [corrected(openev_entry(p, v)) for p, v in openev_vehicles(openev_root) if "FR" in v.get("markets", [])]
    thermal = ademe_entries(ademe_csv)
    entries = sorted(electric + thermal, key=lambda e: (e["make"].lower(), e["model"].lower(), -e.get("year", 0), e.get("variant", "")))
    catalogue = {
        "version": 1,
        "generated": date.today().isoformat(),
        "sources": [OPENEV_SOURCE, ADEME_SOURCE],
        "entries": entries,
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(catalogue, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print(f"{len(electric)} electric (OpenEV), {len(thermal)} combustion/hybrid (ADEME) -> {out_path}")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
