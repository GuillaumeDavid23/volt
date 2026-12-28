"""Vinci guide grids -> JSON {page:[{kind,cols,rows,cells}]}. python3 -I vinci.py pdf page out"""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import pdfplumber
import re
import json
from collections import defaultdict
from vinci_labels import lines_of

VAL = re.compile(r"^\d+(,\d+)?$")
NONE = re.compile(r"^(\.|x|-+|–+)$")


def words(chars, gap=1.2):
    rows = defaultdict(list)
    for c in chars:
        rows[round(c["matrix"][5] * 2) / 2].append(c)
    out = []
    for y, cs in rows.items():
        cs.sort(key=lambda c: c["x0"])
        cur = []

        def flush():
            if cur:
                out.append(
                    [
                        "".join(c["text"] for c in cur).strip(),
                        cur[0]["x0"],
                        cur[-1]["x1"],
                        cur[0]["matrix"][5],
                        cur[0]["size"],
                        cur[0]["fontname"],
                    ]
                )

        for c in cs:
            if c["text"].isspace() and gap < 2:
                flush()
                cur = []
                continue
            if cur and c["x0"] - cur[-1]["x1"] > gap:
                flush()
                cur = []
            cur.append(c)
        flush()
    return [w for w in out if w[0]]


def cluster(vals, tol):
    vals = sorted(vals)
    g = [[vals[0]]]
    for v in vals[1:]:
        if v - g[-1][-1] <= tol:
            g[-1].append(v)
        else:
            g.append([v])
    return [sum(x) / len(x) for x in g]


def blocks(p):
    up = [c for c in p.chars if abs(c["matrix"][1]) < 1e-3 and c["matrix"][0] > 0]
    ws = words([c for c in up if c["size"] < 6.3])
    cells = [(w[0], (w[1] + w[2]) / 2, w[3]) for w in ws if VAL.match(w[0]) or NONE.match(w[0])]
    # connected blocks: neighbours within 13 pt horizontally on a row / 14 vertically in a column
    n = len(cells)
    par = list(range(n))

    def f(i):
        while par[i] != i:
            par[i] = par[par[i]]
            i = par[i]
        return i

    byrow = defaultdict(list)
    for i, c in enumerate(cells):
        byrow[round(c[2])].append(i)
    order = sorted(range(n), key=lambda i: -cells[i][2])
    for i in range(n):
        for j in range(i + 1, n):
            a, b = cells[i], cells[j]
            dx, dy = abs(a[1] - b[1]), abs(a[2] - b[2])
            if (dy < 1 and dx < 16) or (dx < 4 and dy < 16):
                par[f(i)] = f(j)
    g = defaultdict(list)
    for i in range(n):
        g[f(i)].append(cells[i])
    return [b for b in g.values() if len(b) >= 3 and len({round(c[1] / 3) for c in b}) > 1]


def labels(p):
    rot = [
        c
        for c in p.chars
        if abs(c["matrix"][1]) > 0.1
        and abs(c["matrix"][0]) > 0.1
        and c["non_stroking_color"] not in ((0, 0, 0, 0), (1,), (1, 1, 1))
    ]
    L = []
    for t, x, y, u, s in lines_of([c for c in rot]):
        if re.match(r"^A\d+( ?/ ?A\d+)*$", t):
            continue
        L.append((t, x, y))
    return L


def norm_label(ls):
    num = None
    name = []
    for t, x, y in ls:
        m = re.match(r"^(\d+(?:\.\d+)?)\s*(.*)$", t)
        if m and num is None and not re.match(r"^\d+ ?km", t):
            num = m[1]
            t = m[2]
        if t:
            name.append((t, x, y))
    return num, name


def parse(p):
    out = []
    L = labels(p)
    up = [c for c in p.chars if abs(c["matrix"][1]) < 1e-3 and c["matrix"][0] > 0]
    text = words([c for c in up if 4 < c["size"] < 9], gap=3.5)
    for b in sorted(blocks(p), key=lambda b: -max(c[2] for c in b)):
        ys = cluster([c[2] for c in b], 2.5)[::-1]
        xs = cluster([c[1] for c in b], 3.6)
        M = {}
        for t, x, y in b:
            i = min(range(len(ys)), key=lambda k: abs(ys[k] - y))
            j = min(range(len(xs)), key=lambda k: abs(xs[k] - x))
            M[i, j] = float(t.replace(",", ".")) if VAL.match(t) else None
        nr, nc = len(ys), len(xs)
        tri = nr >= 3 and nc <= nr <= nc + 1 and all(j <= i for i, j in M)
        dy = (ys[0] - ys[-1]) / (nr - 1) if nr > 1 else 10
        dx = (xs[-1] - xs[0]) / (nc - 1) if nc > 1 else 10
        if tri:
            N = nr + 1
            st = [[] for _ in range(N)]
            for t, x, y in L:
                # anchor of station k: x=xs[0]+k*dx , y=ys[0]-(k-1)*dy
                u = -x + y
                u0 = -xs[0] + ys[0] + dy
                k = (u0 - u) / (dx + dy)
                v = (x - xs[0]) / dx
                kr = round(k)
                if -0.6 <= k < N - 0.3 and 0 <= kr < N and abs(v - kr) < 1.7:
                    st[kr].append((round(k - kr, 2), t, x, y))
            out.append(
                dict(
                    kind="tri",
                    st=[[(a[1], a[0]) for a in sorted(s, key=lambda a: (a[2]))] for s in st],
                    n=N,
                    cells=[[i + 1, j, v] for (i, j), v in M.items() if v is not None],
                    box=[xs[0], ys[0], xs[-1], ys[-1]],
                )
            )
        else:
            cols = [[] for _ in xs]
            for t, x, y in L:
                h = y - ys[0]
                if not 3 < h < 30:
                    continue
                k = (x - h + 9.8 - xs[0]) / dx
                kr = round(k)
                if 0 <= kr < nc:
                    cols[kr].append((t, round(x - xs[kr], 1), round(h, 1)))
            rows = []
            for yy in ys:
                left = [w for w in text if abs(w[3] - yy) < 3 and w[2] < xs[0] - 3 and w[2] > xs[0] - 150]
                right = [w for w in text if abs(w[3] - yy) < 3 and w[1] > xs[-1] + 3 and w[1] < xs[-1] + 130]
                rows.append(dict(l=[w[0] for w in left], r=[w[0] for w in right]))
            out.append(
                dict(
                    kind="rect",
                    cols=cols,
                    rows=rows,
                    cells=[[i, j, v] for (i, j), v in M.items() if v is not None],
                    box=[xs[0], ys[0], xs[-1], ys[-1]],
                )
            )
    return out


if __name__ == "__main__":
    d = pdfplumber.open(sys.argv[1])
    R = {}
    for a in sys.argv[3:]:
        R[a] = parse(d.pages[int(a) - 1])
    json.dump(R, open(sys.argv[2], "w"), ensure_ascii=False)
