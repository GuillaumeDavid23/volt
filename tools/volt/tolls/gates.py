"""Stations, toll booths (OpenStreetMap) and free-flow gantries (data.gouv.fr) -> t/g.pkl, the points where a car pays."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import csv
import math
import re
import pickle
from names import norm, key
from difflib import SequenceMatcher

P, OP, IDS = pickle.load(open(WORK + "/t/p.pkl", "rb"))
DM = lambda a, b: math.hypot((a[0] - b[0]) * 110574, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))
FLUX = set("A13 A14 A154 A131".split())
kind = {i: ("B" if any(g[2] == "Bpv" for g in v) else "R") for i, v in IDS.items()}
pts = {i: [(g[0], g[1]) for g in v] for i, v in IDS.items()}
# free-flow gantries
new = {"A79": "A79", "A69": "A69"}
FMAP = [("Boulay", "Boulay PSB|A4")]
fl = []
FX = {
    "Heudebouville FL": "Heudebouville BPV|A13",
    "Incarville FL": "Incarville BPV|A154",
    "Beuzeville": "Beuzeville BPV|A13",
    "Beuzeville FL E vers Caen": "Beuzeville ech Caen|A13",
    "Beuzeville FL E vers Paris": "Beuzeville ech Rouen|A13",
    "Dozulé FL": "Dozule BPV|A13",
    "Dozulé FL E": "Dozule Echangeur|A13",
}
kind["Chambourcy|A14"] = "R"
for r in csv.DictReader(open(WORK + "/dl/flux.csv", encoding="latin1"), delimiter=";"):
    la, lo = map(float, r["Coordonnées GPS"].split(","))
    fl.append((r["Nom"], la, lo, r["Autoroute"]))
near = []
for n, la, lo, a in fl:
    d, i = min((min(DM((la, lo), p) for p in v), i) for i, v in pts.items())
    if n in FX:
        pts[FX[n]].append((la, lo))
        i = FX[n]
    elif d > 900 or a in ("A79", "A69"):
        i = f'{re.sub("Portique flux libre ","",n)}|{a}'
        pts[i] = [(la, lo)]
        kind[i] = "B"
    else:
        pts[i].append((la, lo))
    near.append((n, a, round(d), i))
booths = []
for l in open(WORK + "/dl/booths.tsv"):
    if "@lat" in l:
        continue
    f = l.rstrip("\n").split("\t")
    booths.append((float(f[1]), float(f[2]), f[3] if len(f) > 3 else "", f[4] if len(f) > 4 else ""))
FB = {
    "arras est": "L'Arrageois|A1",
    "barriere de peage d ittenheim": "Ittenheim|A355",
    "chalons en champagne la veuve": "La Veuve|A4",
    "copponex est": "Copponex|A41",
    "copponex ouest": "Copponex|A41",
    "mont de marsan": "Gare de peage Le Caloy|A65",
    "peage val de saone": "Val De Saone|A406",
    "peage de pouilly en auxois": "Pouilly-En-Auxois|A6",
    "peage de reims nord": "Ormes BPV|A26",
    "peage de reims ouest": "Thillois BPV|A344",
    "peage du tunnel maurice lemaire": "Lusse|N159",
    "peage du tunnel prado carenage": "Prado Carenage|Marseille",
    "peage tunnel du mont blanc": "Tunnel du Mont-Blanc|N205",
    "saint quentin sud": "Gauchy|A26",
    "tours centre sorigny": "Sorigny Bpv|A10",
    "tours centre cande": "Tours centre Cande|A10",
    "tunnel de frejus": "Tunnel du Frejus|N543",
    "vichy": "Vichy|A719",
    "peage de saint arnoult": "Saint-Arnoult Bpv|A10",
    "deux chaises": "Deux-Chaises|A79",
}
BARR = {
    "Ittenheim|A355",
    "Prado Carenage|Marseille",
    "Tunnel du Mont-Blanc|N205",
    "Tunnel du Frejus|N543",
    "Deux-Chaises|A79",
    "Lusse|N159",
    "Saint-Arnoult Bpv|A10",
}
UN = []
gates = []
got = {i: 0 for i in pts}
for la, lo, n, o in booths:
    if norm(n) in FB:
        i = FB[norm(n)]
        pts.setdefault(i, [(la, lo)])
        kind.setdefault(i, "R")
        if i in BARR:
            kind[i] = "B"
        gates.append((la, lo, i, "o"))
        got[i] = got.get(i, 0) + 1
        continue
    c = sorted((min(DM((la, lo), p) for p in v), i) for i, v in pts.items())[:6]
    best = None
    for d, i in c:
        s = SequenceMatcher(None, key(n), key(i.split("|")[0])).ratio() if n else 0
        if d < 60 or (d < 150 and (not n or s > 0.4)) or (s > 0.6 and d < 4000):
            q = d - 1000 * (s > 0.6)
            if best is None or q < best[0]:
                best = (q, i, d)
    if not best and (n or o):
        UN.append((n, o, round(la, 4), round(lo, 4), [(round(d), i) for d, i in c[:2]]))
    if best:
        gates.append((la, lo, best[1], "o"))
        got[best[1]] += 1
for i, v in pts.items():
    for la, lo in v:
        if kind[i] == "R" and got[i] and not any(DM((la, lo), (g[0], g[1])) < 30 for g in gates if g[2] == i):
            continue
        gates.append((la, lo, i, "v"))
if __name__ == "__main__":
    for x in near:
        print(x)
    print(len(gates), "no booth:", [i for i in got if not got[i]])
    pickle.dump((gates, kind), open(WORK + "/t/g.pkl", "wb"))


    seen = set()
    for u in sorted(UN):
        if (u[0], u[1]) not in seen or not u[0]:
            seen.add((u[0], u[1]))
            print("UN", u)
