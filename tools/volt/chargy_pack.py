#!/usr/bin/env python3
"""Public chargers of Luxembourg (Chargy) -> android/app/src/main/assets/volt/chargers_lu.tsv.

  python3 -I tools/volt/chargy_pack.py chargy.kml android/app/src/main/assets/volt/chargers_lu.tsv [--date yyyy-mm-dd]

Source: « Bornes de chargement publiques pour voitures électriques », data.public.lu, CC0, the KML address published on
that page. Same columns as irve_pack.py, so the app reads both the same way (IrvePack). The states in the KML are those
of the moment and are not kept.
"""
import argparse
import datetime
import json
import re
import sys
import xml.etree.ElementTree as ElementTree

KML = "{http://www.opengis.net/kml/2.2}"
# A few dozen stations at least, or the file is not the whole network.
MIN_STATIONS = 300
FAST_KW = 50
# Luxembourg and a little around it: anything else is a mistake of the file.
LAT, LON = (49.4, 50.25), (5.7, 6.6)


def stations(kml):
    """Rows of the pack, sorted by id. A charger without a position or a power is left out."""
    rows = []
    for place in ElementTree.parse(kml).getroot().iter(KML + "Placemark"):
        devices = [json.loads(d.find(KML + "value").text) for d in place.iter(KML + "Data")
                   if d.get("name") == "chargingdevice"]
        powers = [float(c["maxchspeed"]) for d in devices for c in d["connectors"] if c.get("maxchspeed")]
        where = place.find(".//" + KML + "coordinates")
        if not powers or where is None:
            continue
        lon, lat = (float(x) for x in where.text.strip().split(",")[:2])
        if not (LAT[0] <= lat <= LAT[1] and LON[0] <= lon <= LON[1]):
            continue
        fast = sum(p >= FAST_KW for p in powers)
        # The file writes « Type 2 » on its 160 to 400 kW plugs as well: that power only exists in CCS.
        connectors = ("C" if fast else "") + ("T" if fast < len(powers) else "")
        name = " ".join((place.findtext(KML + "name") or "").split())
        town = re.search(r"\bL-?\d{4} (.+?) Luxembourg$", " ".join((place.findtext(KML + "address") or "").split()))
        rows.append([
            "LUCHARGY" + min(d["name"] for d in devices), "%.5f" % lat, "%.5f" % lon, "%g" % round(max(powers), 1),
            connectors, str(len(powers)), "Chargy", name, "", "", town.group(1) if town else "", "", str(fast),
        ])
    return sorted(rows)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("kml")
    ap.add_argument("out")
    ap.add_argument("--date", default=datetime.date.today().isoformat(), help="day the KML was downloaded")
    args = ap.parse_args(argv)
    rows = stations(args.kml)
    if len(rows) < MIN_STATIONS or len({r[0] for r in rows}) != len(rows):
        print("not written: %d stations, %d ids" % (len(rows), len({r[0] for r in rows})), file=sys.stderr)
        return 1
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        f.write("# Volt charger pack v1, Luxembourg\n# Source: Chargy, data.public.lu, CC0\n")
        f.write("# Source last modified: %s\n" % args.date)
        for row in rows:
            f.write("\t".join(field.replace("\t", " ") for field in row) + "\n")
    print("%d stations, %d of 50 kW or more" % (len(rows), sum(r[12] != "0" for r in rows)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
