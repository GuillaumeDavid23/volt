"""Prices routes between towns, computed by the public OSRM server and kept in t/. Without argument: all of them."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import json
from pricer import hits, price
import urllib.request
from concurrent.futures import ThreadPoolExecutor

C = dict(
    Paris=(48.8566, 2.3522),
    Lyon=(45.758, 4.835),
    Marseille=(43.2965, 5.3698),
    Lille=(50.6292, 3.0573),
    Calais=(50.95, 1.85),
    Reims=(49.2583, 4.0317),
    Metz=(49.1193, 6.1757),
    Strasbourg=(48.5734, 7.7521),
    Dijon=(47.322, 5.0415),
    Nancy=(48.692, 6.184),
    Caen=(49.183, -0.37),
    Rouen=(49.443, 1.0993),
    LeHavre=(49.4944, 0.1079),
    SaintSaens=(49.672, 1.286),
    Amiens=(49.8942, 2.2957),
    Rennes=(48.1173, -1.6778),
    Nantes=(47.2184, -1.5536),
    LeMans=(48.006, 0.199),
    Tours=(47.394, 0.6848),
    Orleans=(47.9029, 1.909),
    Bordeaux=(44.8378, -0.5792),
    Toulouse=(43.6047, 1.4442),
    Montpellier=(43.61, 3.8767),
    Nice=(43.7102, 7.262),
    Aix=(43.5297, 5.4474),
    Toulon=(43.1242, 5.928),
    Perpignan=(42.6887, 2.8948),
    Bayonne=(43.4929, -1.4748),
    SanSebastian=(43.318, -1.98),
    Pau=(43.2951, -0.3708),
    Clermont=(45.7772, 3.087),
    Grenoble=(45.1885, 5.7245),
    Annecy=(45.8992, 6.1294),
    Geneve=(46.2044, 6.1432),
    Chamonix=(45.9237, 6.8694),
    Modane=(45.2, 6.66),
    Limoges=(45.8336, 1.2611),
    Brive=(45.158, 1.533),
    Beziers=(43.344, 3.215),
    Troyes=(48.2973, 4.0744),
    Sens=(48.197, 3.283),
    Alencon=(48.4329, 0.0913),
    Angers=(47.4784, -0.5632),
    Poitiers=(46.58, 0.34),
    Bourges=(47.081, 2.399),
    Macon=(46.307, 4.828),
    Mulhouse=(47.7508, 7.3359),
    Besancon=(47.2378, 6.0241),
    Gap=(44.559, 6.079),
    Monaco=(43.7384, 7.4246),
    Evreux=(49.024, 1.151),
    Boulogne=(50.7264, 1.6147),
    Beauvais=(49.4295, 2.0807),
    Niort=(46.3237, -0.4588),
    Yvetot=(49.617, 0.755),
)
T = """SaintSaens LeHavre
LeHavre SaintSaens
Amiens LeHavre
Rouen LeHavre
Paris Caen
Caen Paris
LeHavre Caen
Paris Rouen
Paris Lyon
Lyon Marseille
Paris Marseille
Lille Paris
Paris Lille
Calais Reims
Paris Reims
Paris Metz
Paris Strasbourg
Reims Dijon
Nancy Dijon
Dijon Lyon
Paris Rennes
Paris Nantes
LeMans Angers
Paris Tours
Paris Bordeaux
Tours LeMans
Orleans Clermont
Clermont Montpellier
Bordeaux Toulouse
Toulouse Montpellier
Montpellier Perpignan
Aix Nice
Nice Aix
Marseille Toulon
Aix Toulon
Nice Monaco
Bordeaux Bayonne
Bayonne SanSebastian
Bayonne Toulouse
Pau Bordeaux
Lyon Grenoble
Lyon Annecy
Lyon Geneve
Geneve Chamonix
Lyon Modane
Brive Clermont
Bordeaux Brive
Limoges Toulouse
Rouen LeMans
Alencon Caen
Nantes Niort
Nantes Bordeaux
Tours Nantes
Bourges Tours
Sens Troyes
Macon Geneve
Besancon Mulhouse
Dijon Besancon
Grenoble Marseille
Aix Gap
Amiens Boulogne
Paris Beauvais
Paris Amiens
Lyon Clermont
Clermont Lyon
Paris Clermont
Annecy Geneve
Rouen Yvetot
Yvetot LeHavre
Orleans Sens
Grenoble Lyon""".split("\n")
T += """Marseille Nice
Toulon Nice
Nice Toulon
Marseille Paris
Marseille Lyon
Bordeaux Paris
Nantes Paris
Rennes Paris
Strasbourg Paris
Metz Paris
Reims Calais
Reims Paris
Lyon Paris
Lyon Dijon
Dijon Reims
Dijon Nancy
Montpellier Toulouse
Toulouse Bordeaux
Perpignan Montpellier
Bayonne Bordeaux
SanSebastian Bayonne
Toulouse Bayonne
Bordeaux Pau
Annecy Lyon
Geneve Lyon
Chamonix Geneve
Modane Lyon
Clermont Brive
Brive Bordeaux
Toulouse Limoges
LeMans Rouen
Caen Alencon
Angers LeMans
Niort Nantes
Bordeaux Nantes
Nantes Tours
Tours Bourges
Troyes Sens
Mulhouse Besancon
Marseille Grenoble
Gap Aix
Boulogne Amiens
Beauvais Paris
Amiens Paris
Paris Troyes
Troyes Reims
Troyes Dijon
Lyon Bordeaux
Bourges Paris
Paris Orleans
Orleans Tours
Poitiers Bordeaux
Tours Poitiers
Angers Nantes
Grenoble Chambery
Grenoble Annecy
Lille Reims
Calais Paris
Nice Marseille
Toulon Marseille
Toulouse Perpignan
Annecy Chamonix
Lyon Besancon
Metz Strasbourg
Clermont Paris
LeHavre Rouen
Caen LeHavre
Paris Evreux
Rouen Paris
LeMans Tours
Tours LeMans
Orleans Bourges
Montpellier Clermont""".split("\n")
C["Chambery"] = (45.5646, 5.9178)
T = list(dict.fromkeys(T))
import os


def rt(l):
    a, b = l.split()
    f = f"{WORK}/t/{a}-{b}.json"
    if not os.path.exists(f):
        for k in range(4):
            try:
                u = f"https://router.project-osrm.org/route/v1/driving/{C[a][1]},{C[a][0]};{C[b][1]},{C[b][0]}?overview=full&geometries=geojson"
                d = urllib.request.urlopen(
                    urllib.request.Request(u, headers={"User-Agent": "curl/8"}), timeout=30
                ).read()
                open(f, "wb").write(d)
                break
            except Exception as e:
                import time

                time.sleep(2)
    try:
        j = json.load(open(f))["routes"][0]
    except Exception:
        return l, None, 0
    return l, [(y, x) for x, y in j["geometry"]["coordinates"]], j["distance"] / 1000


with ThreadPoolExecutor(4) as ex:
    R = list(ex.map(rt, T))
if sys.argv[1:] == ["fetch"]:
    sys.exit()
V = set(sys.argv[1:])
for l, line, km in R:
    if V and l.replace(" ", "-") not in V:
        continue
    if not line:
        print(l, "NO ROUTE")
        continue
    h = hits(line)
    if V:
        print(h)
    b = price([x[1] for x in h])
    print(
        f"{l:22}{km:5.0f}km {'?' if b[0][0] else ' '} {sorted(b[1])}",
        [
            (u[0].split("|")[0][:18], *[x if not isinstance(x, str) else x.split("|")[0][:18] for x in u[1:]])
            for u in b[2]
        ],
    )
