"""Points of some of those routes near the stations, for TollTariffFileTest. fixture.py OUT.txt"""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import json
import math
import urllib.request
from pricer import G

ROUTES = [
    "SaintSaens-LeHavre",
    "LeHavre-SaintSaens",
    "Paris-Caen",
    "Aix-Nice",
    "Dijon-Lyon",
    "Lille-Paris",
    "LeHavre-Caen",
    "Clermont-Montpellier",
    "Grenoble-Annecy",
    "Paris-Reims",
    "Rouen-Louviers",
]
# Routes of the engine of the app: name here, file of "lat lon distM timeS" lines in WORK/moteur
ENGINE = {
    "Abbeville-LeHavre VoltNav": "abbeville-lehavre.txt",
    "LeHavre-Abbeville VoltNav": "lehavre-abbeville.txt",
}
# Leaving the motorway in the town in the middle, to charge, then coming back by the same station
STOPS = {
    "Paris-Roye-Lille": "2.3522,48.8566;2.7905,49.6995;3.0573,50.6292",
    "Abbeville-Berck-Boulogne": "1.8340,50.1056;1.5700,50.4080;1.6138,50.7256",
}
OSRM = "https://router.project-osrm.org/route/v1/driving/%s?overview=full&geometries=geojson"


def near(p):
    return any(abs(p[0] - g[0]) < 0.004 and abs(p[1] - g[1]) < 0.006 for g in G)


def osrm(r):
    if r in STOPS:
        j = json.load(urllib.request.urlopen(OSRM % STOPS[r]))["routes"][0]
    else:
        j = json.load(open(f"{WORK}/t/{r}.json"))["routes"][0]
    line = [(y, x) for x, y in j["geometry"]["coordinates"]]
    v = j["distance"] / j["duration"]
    c = [0]
    for a, b in zip(line, line[1:]):
        c.append(
            c[-1]
            + math.hypot(
                (a[0] - b[0]) * 110574,
                (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])),
            )
        )
    return [(*p, d, d / v) for p, d in zip(line, c)]


def engine(name):
    rows = (
        row for row in open(f"{WORK}/moteur/{name}") if row.strip() and row[0] != "#"
    )
    return [tuple(map(float, row.split())) for row in rows]


def write(name, points):
    keep = [near(p) for p in points]
    out.write("> " + name + "\n")
    last = None
    for i, (lat, lon, dist, time) in enumerate(points):
        if any(keep[max(i - 1, 0) : i + 2]) or last is None or dist - last > 15000:
            out.write(f"{lat:.5f} {lon:.5f} {dist:.0f} {time:.0f}\n")
            last = dist


out = open(sys.argv[1], "w")
out.write(
    "# Points of public routes between towns, near toll stations only: name, then lat lon distM timeS. Geometry: OpenStreetMap contributors (ODbL), OSRM; those named VoltNav come from the engine of the app.\n"
)
for r in [*ROUTES, *STOPS]:
    write(r, osrm(r))
for r, name in ENGINE.items():
    write(r, engine(name))
out.close()
