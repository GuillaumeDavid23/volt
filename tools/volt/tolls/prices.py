"""Every grid -> t/p.pkl: price of each pair of stations and of each open barrier, one table by operator, and the clashes between them."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import json
import re
from stations import IDS, resolve

_R = resolve
_C = {}


def resolve(s, n, num, r):
    k = (s, n, num, tuple(sorted(r)))
    if k not in _C:
        _C[k] = _R(s, n, num, r)
    return _C[k]


from collections import defaultdict, Counter
import labels as LB

P = {}  # network -> {(a,b):prices}
OP = {}  # network -> {a:prices}
conf = []


def add(net, a, b, p, src=""):
    if a is None or b is None or a == b:
        return
    d = P.setdefault(net, {})
    if (a, b) in d and d[a, b] != p:
        conf.append((net, a, b, d[a, b], p, src))
        return
    d[a, b] = p


def op(net, a, p):
    assert a in IDS, a
    OP.setdefault(net, {})[a] = p


# --- Vinci grids
ST = {}
for f in [f"a{p}" for p in range(7, 16)] + ["e7"]:
    for bi, b in enumerate(json.load(open(f"{WORK}/v/{f}.all.json"))):
        net = "ESCOTA" if f == "e7" else "ASF"
        page = 7 if f == "e7" else int(f[1:])
        if b["kind"] == "tri":
            r = c = [LB.lab([t for t, _ in s]) for s in b["st"]]
        else:
            c = [LB.lab([t for t, _, _ in s]) for s in b["cols"]]
            r = [LB.lab(x["r"] if page >= 14 else x["l"]) for x in b["rows"]]
        rt = set() if f == "e7" else set(LB.HDR[page].split())
        R = [resolve(net, n, num, rt)[0] if n else None for num, n in r]
        C = R if r is c else [resolve(net, n, num, rt)[0] if n else None for num, n in c]
        ST[f, bi] = (b, r)
        for i, j, *p in b["cells"]:
            if R[i] and C[j]:
                add(net, R[i], C[j], p, f"{f}/{bi} {r[i]} {c[j]}")
                add(net, C[j], R[i], p, f"{f}/{bi} {r[i]} {c[j]}")


def cell(f, bi, i, j):
    b = ST[f, bi][0]
    for c in b["cells"]:
        if c[0] == max(i, j) and c[1] == min(i, j):
            return c[2:]
    raise KeyError((f, bi, i, j))


# --- Cofiroute

UNG = re.compile(r"^(ANGERS|NANTES|TOURS CENTRE)$")
for l in open(WORK + "/v/cofiroute.txt"):
    m = LB.rx.match(l)
    if not m:
        continue
    p = [float(m[k].replace(",", ".")) for k in range(7, 12)]
    A = [(m[k + 2].strip(), m[k + 1] if m[k + 1] != "-" else "", {m[k]}) for k in (1, 4)]
    ids = [resolve("COFIROUTE", *a)[0] for a in A]
    if ids[0] and ids[1]:
        add("COFIROUTE", ids[0], ids[1], p, l[:110])
    for x, y in ((0, 1), (1, 0)):
        if ids[x] is None and UNG.match(A[x][0]) and A[x][1] and ids[y]:
            op("COFIROUTE", ids[y], p)
# --- APRR/AREA (existing asset)
T = json.load(open(WORK + "/v/aprr.json"))
for t in T["tables"]:
    S = [resolve(t["network"], s, "", set())[0] for s in t["stations"]]
    print(t["network"], "unresolved", [s for s, i in zip(t["stations"], S) if not i])
    for a, b, km, *p in t["closed"]:
        if S[a] and S[b]:
            add(t["network"], S[a], S[b], p)
            if t["symmetric"]:
                add(t["network"], S[b], S[a], p)
    for a, *p in t["open"]:
        if S[a]:
            op(t["network"], S[a], p)
# --- Sanef / SAPN
SG = {}
for n in ("sanef", "sapn"):
    for bi, b in enumerate(json.load(open(f"{WORK}/v/{n}.json"))):
        SG[n, bi] = {(i, j): p for i, j, *p in b["cells"]}
        if n == "sapn" and bi:
            continue
        R = [resolve(n.upper(), l, "", set())[0] for l in b["labels"]]
        if n == "sanef" and bi == 2:
            MB = R[4]
        for i, j, *p in b["cells"]:
            if n == "sanef" and bi == 2 and j in (1, 2):
                if j == 1 or i < 5:
                    continue
                add("SANEF", R[i], MB, p)
                add("SANEF", MB, R[i], p)
                continue
            add(n.upper(), R[i], R[j], p)
            add(n.upper(), R[j], R[i], p)


def s2(n, bi, i, j):
    return SG[n, bi][max(i, j), min(i, j)]


op("SANEF", "Coutevroult BPV|A4", s2("sanef", 2, 0, 2))
op("SANEF", "Montreuil bretelles vers Paris|A4", s2("sanef", 2, 1, 4))
op("SANEF", "Saint Jean les Deux Jumeaux|A4", s2("sanef", 2, 1, 3))
op("SANEF", "Saint-Avold A BPV|A4", s2("sanef", 2, 26, 29))
op("SANEF", "Boulay PSB|A4", s2("sanef", 2, 26, 27))
op("SANEF", "Saint-Avold B|A4", s2("sanef", 2, 28, 29))
for a, p in (
    ("Vallee de la Hem|A26", [1.3, 2.0, 2.6, 4.3, 0.8]),
    ("La Neuvillette|A26", [0.9, 1.3, 1.8, 2.4, 0.5]),
    ("Saint Witz|A1", [1.0, 1.4, 1.8, 2.2, 0.5]),
):
    op("SANEF", a, p)
q = lambda i, j: s2("sapn", 1, i, j)
for a, ij in (
    ("Buchelay BPV|A13", (17, 19)),
    ("Heudebouville BPV|A13", (15, 17)),
    ("Heudebouville Echangeur|A13", (16, 17)),
    ("Incarville BPV|A154", (14, 15)),
    ("Bourg-Achard|A13", (13, 14)),
    ("Bourneville Annexe|A13", (12, 14)),
    ("Bourneville BPV Principale|A131", (11, 14)),
    ("Toutainville|A13", (10, 14)),
    ("Beuzeville BPV|A13", (5, 14)),
    ("Beuzeville ech Rouen|A13", (9, 14)),
    ("Beuzeville ech Caen|A13", (5, 9)),
    ("Dozule BPV|A13", (0, 5)),
    ("Dozule Echangeur|A13", (0, 3)),
    ("Troarn|A13", (0, 2)),
    ("Cagny|A13", (0, 1)),
    ("Quetteville BPV|A29", (5, 6)),
):
    op("SAPN", a, q(*ij))
for x, ij in (
    ("Beuzeville BPV|A13", (6, 14)),
    ("Beuzeville ech Rouen|A13", (6, 9)),
    ("Beuzeville ech Caen|A13", (6, 9)),
    ("Dozule BPV|A13", (0, 6)),
    ("Dozule Echangeur|A13", (3, 6)),
):
    for a, b in ((x, "Quetteville BPV|A29"), ("Quetteville BPV|A29", x)):
        add("SAPN", a, b, q(*ij))
op("SAPN", "Saint Romain de Colbosc (ouvert)|A29", s2("sapn", 0, 0, 1))
# Escota open system
E = lambda i, j: cell("e7", 0, i, j)
for a, ij in (
    ("Antibes BPV|A8", (35, 37)),
    ("Antibes|A8", (35, 36)),
    ("Cagnes Ouest|A8", (37, 39)),
    ("Cagnes Est|A8", (38, 39)),
    ("Saint Isidore BPV|A8", (39, 43)),
    ("Saint Isidore Ech Ouest|A8", (39, 42)),
    ("Saint Isidore Ech Est|A8", (42, 43)),
    ("La Turbie BPV|A8", (43, 47)),
    ("La Turbie Echangeur|A8", (43, 45)),
    ("Monaco|A500", (43, 44)),
    ("Les Adrets|A8", (34, 35)),
    ("Bandol BPV|A50", (12, 16)),
    ("Bandol Echangeur|A50", (12, 15)),
    ("La Ciotat BPV|A50", (16, 18)),
    ("La Ciotat Ech.|A50", (16, 17)),
    ("Cassis|A50", (18, 20)),
    ("Auriol|A520", (20, 22)),
    ("Ollioules|A50", (12, 14)),
    ("Le Canet De Meyreuil|A8", (25, 26)),
):
    op("ESCOTA", a, E(*ij))
A = lambda i, j: cell("a11", 0, i, j)
for a, ij in (
    ("Biriatou|A63", (0, 3)),
    ("Saint Jean De Luz Sud|A63", (2, 3)),
    ("Biarritz|A63", (3, 4)),
    ("La Negresse|A63", (3, 7)),
    ("Bayonne Sud|A63", (7, 8)),
    ("Ondres|A63", (9, 10)),
    ("Capbreton Sud|A63", (10, 11)),
    ("Capbreton Nord|A63", (13, 14)),
    ("Benesse|A63", (10, 14)),
):
    op("ASF", a, A(*ij))
op("ASF", "Muret|A64", cell("a10", 1, 0, 3))
op("ASF", "Toulouse Est BPV|A68", cell("a9", 1, 0, 7))
op("ASF", "L'Union|A68", cell("a9", 1, 5, 6))
op("ASF", "Condrieu|A7", cell("a7", 0, 0, 10))
op("ASF", "Tarare Est ouvert|A89", cell("a14", 0, 9, 10))
op("ASF", "Tonnay-Charente|A837", cell("a12", 0, 48, 49))
# --- Journal officiel
from jo import tables

J = tables(WORK + "/dl/JORFTEXT000053417592.xml")
f = lambda s: float(s.replace(",", ".").replace("€", "").strip())


def tri(k, names):
    M = []
    for c in range(5):
        rows = J[k + c][1]
        m = {}
        for i, r in enumerate(rows):
            r = [x for x in r]
            for j in range(i + 1):
                if j < len(r) and re.match(r"^\d+,\d+$", r[j]):
                    m[i, j] = f(r[j])
        M.append(m)
    ks = set.intersection(*[set(m) for m in M])
    return {k2: [m[k2] for m in M] for k2 in ks}, [
        next((x for x in r if re.search("[A-Za-z]{3}", x)), "") for r in J[k][1]
    ]


at, al = tri(0, None)
print(al)
for a, k in (
    ("Nangy|A40", (8, 3)),
    ("Bonneville Ouest|A40", (9, 8)),
    ("Bonneville Est|A40", (10, 8)),
    ("Scionzier|A40", (11, 8)),
    ("Cluses Aval|A40", (11, 8)),
    ("Cluses-Est BPV|A40", (13, 8)),
    ("Cluses Amont|A40", (13, 13)),
):
    op("ATMB", a, at[k])
B = ["Bonneville Ouest|A40", "Bonneville Est|A40"]
for a, b, k in (
    [(B[0], B[1], (10, 10))]
    + [(x, y, (11, 8)) for x in B for y in ("Scionzier|A40", "Cluses Aval|A40")]
    + [(x, "Cluses-Est BPV|A40", (13, 8)) for x in B]
):
    add("ATMB", a, b, at[k])
    add("ATMB", b, a, at[k])
ar, arl = tri(31, None)
op("ALICORNE", "Necy|A88", ar[2, 0])
op("ALICORNE", "Ronai BPV|A88", ar[3, 0])
op("ALICORNE", "Sees|A88", ar[6, 2])
m = J[36][1]
op("ATLANDES", "Saugnacq|A63", [4.4, 6.6, None, None, 2.2])
op("ATLANDES", "Castets|A63", [4.4, 6.6, None, None, 2.2])
assert m[1][1] == "4,40" and m[2][1] == "6,60" and m[3][1] == "2,20"
op("ALBEA", "Bouville|A150", [4.2, 6.7, 8.5, 11.8, 2.5])
for (i, j), p in SG["sapn", 0].items():
    pass
Y = {"Epretot BPV|A29": 0, "Saint Romain de Colbosc (ferme)|A29": 1, "Bolbec|A29": 2, "Fecamp|A29": 3}
bv = OP["ALBEA"]["Bouville|A150"]
for a, i in Y.items():
    if (4, i) in SG["sapn", 0]:
        t = [round(x + y, 2) for x, y in zip(SG["sapn", 0][4, i], bv)]
        add("ALBEA", a, "Bouville|A150", t)
        add("ALBEA", "Bouville|A150", a, t)
add("ALBEA", "Bouville|A150", "Yvetot|A150", bv)
add("ALBEA", "Yvetot|A150", "Bouville|A150", bv)
g3 = "Gares de peage de saint germain|A75"
op("CEVM", g3, [11.3, 17.0, 37.6, 47.7, 6.8])
op("SAPN", "Plateau|A29", q(6, 7))
op("SAPN", "Montesson BPV|A14", [10.8, 20.8, 37.2, 45.7, 5.5])
op("SAPN", "Chambourcy|A14", [2.6, 5.2, 9.4, 12.4, 1.3])
op("ASF", "Puymorens A-PO|N523", [7.8, 16.1, 26.4, 43.5, 4.6])
op("CCI Seine Estuaire", "PEAGE PONT NORMANDIE|N1029", [6.1, 7.1, 7.6, 15.1, None])
op("CCI Seine Estuaire", "PEAGE PONT TANCARVILLE|N182", [2.9, 3.7, 4.4, 7.5, None])
op("COFIROUTE", "Ancenis Bpv|A11", [10.4, 16.2, 24.5, 33.0, 6.2])
op("COFIROUTE", "Vieilleville|A11", [0.7, 2.0, 2.1, 2.2, 0.5])
op("COFIROUTE", "Dourdan|A10", [1.7, 4.1, 4.8, 6.4, 1.0])
for a in IDS:
    if re.match("Chambray|La Thibaudiere", a):
        op("COFIROUTE", a, [0.9, 0.9, 1.8, 1.8, 0.9])
if __name__ == "__main__":
    print("conflicts", len(conf))
    for c in conf[:25]:
        print(c)
    allp = defaultdict(dict)
    for n, d in P.items():
        for k, p in d.items():
            allp[k][n] = p
    dif = [(k, v) for k, v in allp.items() if len({tuple(p) for p in v.values()}) > 1]
    print(
        {n: len(d) for n, d in P.items()},
        {n: len(d) for n, d in OP.items()},
        "pairs",
        len(allp),
        "multi",
        sum(len(v) > 1 for v in allp.values()),
        "disagree",
        len(dif),
    )
    print(Counter(tuple(sorted(v)) for k, v in dif))
    for k, v in dif[:40]:
        print(k, {n: p[0] for n, p in v.items()})
    pri = {i for k in allp for i in k} | {a for d in OP.values() for a in d}
    print("unpriced", [i for i in IDS if i not in pri])
    import pickle

    pickle.dump((P, OP, IDS), open(WORK + "/t/p.pkl", "wb"))
