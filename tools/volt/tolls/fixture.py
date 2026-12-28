"""Points of some of those routes near the stations, for TollTariffFileTest. fixture.py OUT.txt"""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import json
import math
from pricer import G

out = open(sys.argv[1], "w")
out.write(
    "# Points of public routes between towns, near toll stations only: name, then lat lon distM timeS. Geometry: OpenStreetMap contributors (ODbL), OSRM.\n"
)
for r in [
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
]:
    j = json.load(open(f"{WORK}/t/{r}.json"))["routes"][0]
    L = [(y, x) for x, y in j["geometry"]["coordinates"]]
    v = j["distance"] / j["duration"]
    c = [0]
    for a, b in zip(L, L[1:]):
        c.append(c[-1] + math.hypot((a[0] - b[0]) * 110574, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0]))))

    def near(p):
        return any(abs(p[0] - g[0]) < 0.004 and abs(p[1] - g[1]) < 0.006 for g in G)

    keep = [near(p) for p in L]
    out.write("> " + r + "\n")
    last = None
    for i, p in enumerate(L):
        if "SaintSaens" in r and False:
            pass
        k = keep[i] or (i and keep[i - 1]) or (i + 1 < len(L) and keep[i + 1]) or last is None or c[i] - last > 15000
        if k:
            out.write(f"{p[0]:.5f} {p[1]:.5f} {c[i]:.0f} {c[i]/v:.0f}\n")
            last = c[i]
out.close()
