#!/usr/bin/env python3
"""Build Volt's pack of the car chargers of OpenStreetMap that the IRVE file does not know.
The map draws its chargers from the IRVE pack (irve_pack.py) and hides those of OpenStreetMap; a charger mapped in
OpenStreetMap with no IRVE record within MATCH_M is kept from this pack, shown « à confirmer ». One known to IRVE only
by records left out of the pack (« Accès réservé », no power) is not kept: the IRVE file says it is not open to all.
Source: OpenStreetMap contributors, ODbL 1.0 (the pack header carries the attribution). Input: the JSON of an Overpass
query `nwr["amenity"="charging_station"](area France); out center tags;`, the IRVE CSV and the IRVE pack built from it.
Usage: python3 -I tools/volt/osm_chargers_pack.py chargers.json irve.csv irve_stations.pack osm_chargers.pack
gzip TSV, one charger per line: osm id (n/w/r + number), lat, lon, max kW (0 = not said), connectors (as the IRVE
pack), name, operator.
"""
import csv
import gzip
import json
import math
import sys
from datetime import date

MATCH_M = 150
CELL_DEG = 0.01
# OpenStreetMap socket keys and the pack's letters.
SOCKETS = {"type2_combo": "C", "type2": "T", "type2_cable": "T", "chademo": "H"}
MAX_PLAUSIBLE_KW = 400


def is_public_car(tags):
    if tags.get("access") in ("private", "no", "customers") or "no" in (tags.get("motorcar"), tags.get("motor_vehicle")):
        return False
    car_socket = any(k.startswith("socket:") and k.split(":")[1] in SOCKETS for k in tags)
    return not (tags.get("bicycle") == "yes" and "motorcar" not in tags and not car_socket)


def power_kw(tags):
    """Highest socket output in kW, 0 when none is said or it reads wrong."""
    best = 0.0
    for key, value in tags.items():
        if not (key.endswith(":output") and key.startswith(("socket:", "charging_station:"))):
            continue
        for part in value.replace(",", ".").split(";"):
            text = part.strip().lower().replace(" ", "")
            scale = 1.0
            if text.endswith("kw"):
                text = text[:-2]
            elif text.endswith("w"):
                text, scale = text[:-1], 0.001
            try:
                kw = float(text) * scale
            except ValueError:
                continue
            if 0 < kw <= MAX_PLAUSIBLE_KW:
                best = max(best, kw)
    return best


def clean(text):
    return " ".join(str(text).replace("\t", " ").split())


class Grid:
    def __init__(self):
        self.cells = {}

    def add(self, lat, lon, value):
        self.cells.setdefault((math.floor(lat / CELL_DEG), math.floor(lon / CELL_DEG)), []).append((lat, lon, value))

    def near(self, lat, lon):
        y, x = math.floor(lat / CELL_DEG), math.floor(lon / CELL_DEG)
        found = set()
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for plat, plon, value in self.cells.get((y + dy, x + dx), ()):
                    dm = math.hypot((plat - lat) * 111_320, (plon - lon) * 111_320 * math.cos(math.radians(lat)))
                    if dm < MATCH_M:
                        found.add(value)
        return found


def main(osm_json, irve_csv, irve_pack, dst):
    grid = Grid()
    with open(irve_csv, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            try:
                grid.add(float(row["consolidated_latitude"]), float(row["consolidated_longitude"]), "irve")
            except ValueError:
                continue
    with gzip.open(irve_pack, "rt", encoding="utf-8") as f:
        for line in f:
            if not line.startswith("#") and line.strip():
                fields = line.split("\t")
                grid.add(float(fields[1]), float(fields[2]), "pack")
    with open(osm_json, encoding="utf-8") as f:
        elements = json.load(f)["elements"]
    kept, counts = [], {"osm": 0, "in_pack": 0, "left_out_by_irve": 0}
    for e in elements:
        tags = e.get("tags", {})
        lat, lon = e.get("lat", e.get("center", {}).get("lat")), e.get("lon", e.get("center", {}).get("lon"))
        if lat is None or not is_public_car(tags):
            continue
        counts["osm"] += 1
        near = grid.near(lat, lon)
        if "pack" in near:
            counts["in_pack"] += 1
            continue
        if near:
            counts["left_out_by_irve"] += 1
            continue
        conn = "".join(sorted({SOCKETS[k.split(":")[1]] for k in tags
                               if k.startswith("socket:") and k.count(":") == 1 and k.split(":")[1] in SOCKETS}))
        kept.append((e["type"][0] + str(e["id"]), lat, lon, power_kw(tags), conn, clean(tags.get("name", "")),
                     clean(tags.get("operator") or tags.get("network") or tags.get("brand") or "")))
    with gzip.open(dst, "wt", encoding="utf-8", compresslevel=9) as out:
        out.write("# Volt OSM chargers pack v1\n")
        out.write("# Source: OpenStreetMap contributors, openstreetmap.org/copyright\n")
        out.write("# Licence: Open Database License (ODbL) 1.0\n")
        out.write(f"# Generated: {date.today().isoformat()}; car chargers {counts['osm']}, known to the IRVE pack "
                  f"{counts['in_pack']}, left out by IRVE {counts['left_out_by_irve']}, kept {len(kept)}\n")
        for k in sorted(kept):
            out.write(f"{k[0]}\t{k[1]:.5f}\t{k[2]:.5f}\t{k[3]:g}\t{k[4]}\t{k[5]}\t{k[6]}\n")
    print(counts, "kept", len(kept))


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    main(*sys.argv[1:])
