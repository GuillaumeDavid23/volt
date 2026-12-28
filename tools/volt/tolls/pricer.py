"""Reference pricer: the stations a route passes and what they cost. The app does the same in TollPricer.kt."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import pickle
import math

P, OP, IDS = pickle.load(open(WORK + "/t/p.pkl", "rb"))
_g = pickle.load(open(WORK + "/t/g.pkl", "rb"))
G, K = _g[:2]
NEAR = _g[2] if len(_g) > 2 else set()
TOL = {"o": 14, "v": 9}
TIGHT = {"Incarville BPV|A154": 15}  # gantries on the A154 ramps, 23 m from the A13 which does not pay there


def tol(gi):
    g = G[gi]
    i = g[2]
    return TIGHT.get(i, 40) if K[i] == "B" else 6 if gi in NEAR else TOL[g[3]]


PR = {}
for d in P.values():
    PR.update(d)
O = {}
for d in OP.values():
    O.update(d)


def hits(line, raw=False):
    kx = math.cos(math.radians(line[0][0])) * 111320
    ky = 110574
    out = []
    cell = {}
    for gi, (la, lo, i, s) in enumerate(G):
        cell.setdefault((int(la * 50), int(lo * 50)), []).append(gi)
    best = {}
    c = 0
    for (a, b), (a2, b2) in zip(line, line[1:]):
        kx = math.cos(math.radians(a)) * 111320
        dx, dy = (b2 - b) * kx, (a2 - a) * ky
        L = math.hypot(dx, dy)
        if L:
            for u in range(int(min(a, a2) * 50) - 1, int(max(a, a2) * 50) + 2):
                for v in range(int(min(b, b2) * 50) - 1, int(max(b, b2) * 50) + 2):
                    for gi in cell.get((u, v), ()):
                        g = G[gi]
                        x, y = (g[1] - b) * kx, (g[0] - a) * ky
                        t = max(0, min(1, (x * dx + y * dy) / L / L))
                        d = math.hypot(x - t * dx, y - t * dy)
                        if d <= tol(gi):
                            q = best.get(gi)
                            if q is None or d < q[0]:
                                best[gi] = (d, c + t * L)
        c += L
    if raw:
        return [(p, G[gi][2], d, gi) for gi, (d, p) in best.items()]
    r = sorted((p, G[gi][2], round(d)) for gi, (d, p) in best.items())
    o = []
    for p, i, d in r:
        if o and o[-1][1] == i:
            continue
        o.append((round(p / 1000, 1), i, d))
    return o


def price(seq, c=0):
    n = len(seq)
    INF = (9, 9e9)
    # state (k, open?) k gates consumed ; shared barrier start allowed
    best = [None] * (n + 1)
    best[0] = ((0, 0), {0.0}, [])
    for j in range(1, n + 1):
        cand = []
        g = seq[j - 1]

        def ext(k, cost, p, u):
            b = best[k]
            if b:
                cand.append(((b[0][0] + cost[0], b[0][1] + cost[1]), {round(x + p, 2) for x in b[1]}, b[2] + [u]))

        if g in O and O[g][c] is not None:
            ext(j - 1, (0, 1), O[g][c], (g, O[g][c]))
        else:
            ext(j - 1, (1, 1), 0, (g, "?"))
        for i in range(j - 1):
            q = PR.get((seq[i], g))
            if q and all(K[s] != "R" for s in seq[i + 1 : j - 1]):
                u = (seq[i], g, q[c])
                ext(i, (0, 1), q[c], u)
                if K[seq[i]] != "R" and i > 0:
                    ext(i + 1, (0, 1), q[c], u)
        m = min(x[0] for x in cand)
        cand = [x for x in cand if x[0] == m]
        best[j] = (m, set().union(*[x[1] for x in cand]), cand[0][2])
    return best[n]
