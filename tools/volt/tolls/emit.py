"""t/p.pkl and t/g.pkl -> toll_tariffs.json, the file the app reads. emit.py OUT.json"""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import json
import re
import pricer as sim
from pricer import P, OP, G, K

V = "https://www.vinci-autoroutes.com/fr/tarifs-peage/"
import datetime

SRC = {  # network: (name, licence, url)
    "SANEF": (
        "Sanef, grille des tarifs 2026",
        "Document public réutilisé avec source et date",
        "https://www.autoroutes.sanef.com/fr/assistance/tarifs-peage",
    ),
    "SAPN": (
        "SAPN, grille des tarifs 2026",
        "Document public réutilisé avec source et date",
        "https://www.autoroutes.sanef.com/fr/assistance/tarifs-peage",
    ),
    "ASF": ("ASF (Vinci Autoroutes), grille des tarifs 2026", "Document public réutilisé avec source et date", V),
    "ESCOTA": ("Escota (Vinci Autoroutes), grille des tarifs 2026", "Document public réutilisé avec source et date", V),
    "COFIROUTE": (
        "Cofiroute (Vinci Autoroutes), grille des tarifs 2026",
        "Document public réutilisé avec source et date",
        V,
    ),
    "APRR": ("APRR, data.gouv.fr", "Licence Ouverte 2.0", "https://www.data.gouv.fr/datasets/tarifs-autoroutes-aprr"),
    "AREA": ("AREA, data.gouv.fr", "Licence Ouverte 2.0", "https://www.data.gouv.fr/datasets/tarifs-autoroutes-aprr"),
    "JO": (
        "Journal officiel, tarifs de péage au 1er février 2026 (ATMB, A88, A63, ALBEA, Millau, Puymorens)",
        "Licence Ouverte 2.0",
        "https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000053417592",
    ),
    "PONTS": (
        "Journal officiel, ponts de Normandie et de Tancarville",
        "Licence Ouverte 2.0",
        "https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000053916305",
    ),
}
NET = {"ATMB": "JO", "ALICORNE": "JO", "ATLANDES": "JO", "ALBEA": "JO", "CEVM": "JO", "CCI Seine Estuaire": "PONTS"}
VF = {"PONTS": "2026-05-01"}
names = sorted(set(g[2] for g in G))
ix = {n: i for i, n in enumerate(names)}
used = set()


def clean(n):
    n = n.split("|")[0].replace("\ufffd", "é").strip()
    n = re.sub(r"(?i)\b(gares? de p[ée]age( de)?|BPV|PEAGE|Principale|Annexe)\b", "", n)
    n = re.sub(r"\s+", " ", n).strip(" -")
    return n.title() if n.isupper() or n.islower() else n


KC = {"B": 1, "S": 2, "R": 0}
c10 = lambda p: [-1 if x is None else round(x * 100) for x in p]
srcs = []
tables = []
seen = {}
ORDER = ["SANEF", "SAPN", "ASF", "ESCOTA", "COFIROUTE", "APRR", "AREA"] + list(NET)
bys = {}
for n in ORDER:
    s = NET.get(n, n)
    t = bys.setdefault(s, {"closed": [], "open": []})
    d = P.get(n, {})
    for (a, b), p in d.items():
        if a not in ix or b not in ix:
            continue
        assert d.get((b, a), p) == p, (a, b)
        k = (min(ix[a], ix[b]), max(ix[a], ix[b]))
        if k in seen:
            assert seen[k] == p
            continue
        seen[k] = p
        t["closed"].append([*k, *c10(p)])
    for a, p in OP.get(n, {}).items():
        if a in ix:
            t["open"].append([ix[a], *c10(p)])
for s, t in bys.items():
    name, lic, url = SRC[s]
    t["closed"].sort()
    tables.append(
        {
            "source": name,
            "licence": lic,
            "url": url,
            "validFrom": VF.get(s, "2026-02-01"),
            "closed": [x for r in t["closed"] for x in r],
            "open": [x for r in t["open"] for x in r],
        }
    )
gs = []
for gi, (la, lo, i, s) in enumerate(G):
    gs += [round(la * 1e5), round(lo * 1e5), ix[i], sim.tol(gi)]
I = lambda n: next(v for k, v in ix.items() if k.startswith(n))
out = {
    "version": 2,
    "generated": datetime.date.today().isoformat(),
    "stations": [[clean(n), n.split("|")[1], KC[K[n]]] for n in names],
    "gates": gs,
    "tables": tables,
    "timed": [
        {
            "station": ix["Montesson BPV|A14"],
            "days": "work",
            "hours": [[600, 960], [1260, 1800]],
            "prices": c10([6.6, 13.6, 24.1, 36.3, 3.4]),
        },
        {
            "station": ix["Gares de peage de saint germain|A75"],
            "dates": ["06-15", "09-15"],
            "prices": c10([13.8, 20.7, 37.6, 47.7, 6.8]),
        },
    ],
    "varies": [
        {
            "stations": [ix[n] for n in ("Arsy|A1", "Chevrieres|A1", "Senlis-Bonsecours|A1", "Chamant BPV|A1")],
            "days": "rest",
            "hours": [[870, 1410]],
        }
    ],
}
f = sys.argv[1]
json.dump(out, open(f, "w", encoding="utf8"), ensure_ascii=False, separators=(",", ":"))
import os
import gzip

print(
    os.path.getsize(f),
    len(gzip.compress(open(f, "rb").read())),
    len(names),
    len(gs) // 4,
    [(t["source"][:20], len(t["closed"]) // 7, len(t["open"]) // 6) for t in tables],
)
