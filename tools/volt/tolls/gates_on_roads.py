"""Corrects t/g.pkl with real routes: booths of a ramp mapped on the barrier beside it, ramps too near the main road."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import pricer as sim
import glob
import json
from collections import Counter
from pricer import G, K

R = set()
for f in glob.glob(WORK + "/t/*-*.json"):
    try:
        line = [(y, x) for x, y in json.load(open(f))["routes"][0]["geometry"]["coordinates"]]
    except Exception:
        continue
    # raw hits
    h = sim.hits(line, raw=True)
    bs = [(p, i) for p, i, d, gi in h if K[i] == "B"]
    if not bs:
        continue
    for p, i, d, gi in h:
        if K[i] == "R" and G[gi][3] == "o":
            q = min((abs(p - b), j) for b, j in bs)
            if q[0] < 2600:
                R.add((gi, q[1], i))
for gi, j, i in sorted(R, key=lambda x: x[1:]):
    g = G[gi]
    G[gi] = (g[0], g[1], j, "o")
print(Counter((i, j) for _, j, i in R))
import pickle

have = {g[2] for g in G if g[3] == "o"}
for i in list(K):
    if K[i] == "R" and i not in have:
        K[i] = "S"
pickle.dump((G, K), open(WORK + "/t/g.pkl", "wb"))
NEAR = set()
for f in glob.glob(WORK + "/t/*-*.json"):
    try:
        line = [(y, x) for x, y in json.load(open(f))["routes"][0]["geometry"]["coordinates"]]
    except Exception:
        continue
    h = sim.hits(line, raw=True)
    m = {}
    for p, i, d, gi in h:
        m[i] = min(d, m.get(i, 99))
    for p, i, d, gi in h:
        if K[i] == "R" and m[i] > 7:
            NEAR.add(gi)
print("near mainline", Counter(G[g][2] for g in NEAR))
pickle.dump((G, K, NEAR), open(WORK + "/t/g.pkl", "wb"))
