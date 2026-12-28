"""Reads the five classes with the class 1 geometry. classes.py pdf prefix page step -> v/<prefix><page>.all.json"""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import json
import pdfplumber
import vinci
from collections import defaultdict

VAL = vinci.VAL
NONE = vinci.NONE


def escota(b):
    """The Escota triangle has an empty line after its ninth station, and two-line labels shared with the next station."""
    for c in b["cells"]:
        c[1] += c[1] >= 9
    st = b["st"]
    for i in range(len(st) - 1):
        if len(st[i]) > 1 and st[i][0][0][:2] in ("12", "39", "44", "49") and st[i][-1][1] > 0.3:
            st[i + 1].insert(0, st[i].pop())


def main(pdf, prefix, page, step):
    d = pdfplumber.open(pdf)
    page = int(page)
    step = int(step)
    p1 = d.pages[page - 1]
    B = []
    for b, raw in zip(vinci.parse(p1), sorted(vinci.blocks(p1), key=lambda b: -max(c[2] for c in b))):
        st = b["st"] if b["kind"] == "tri" else b["cols"]
        if sum(1 for s in st if s) < 3:
            continue
        ys = vinci.cluster([c[2] for c in raw], 2.5)[::-1]
        xs = vinci.cluster([c[1] for c in raw], 3.6)
        B.append((b, xs, ys))
    out = []
    for b, xs, ys in B:
        d0 = sorted(b2 - a2 for a2, b2 in zip(xs, xs[1:]))[len(xs) // 2 - 1] if len(xs) > 2 else xs[-1] - xs[0]
        JX = [round((x - xs[0]) / d0) for x in xs]
        d1 = sorted(a2 - b2 for a2, b2 in zip(ys, ys[1:]))[len(ys) // 2 - 1] if len(ys) > 2 else ys[0] - ys[-1]
        IY = [round((ys[0] - y) / d1) for y in ys]
        if JX != list(range(len(xs))) or IY != list(range(len(ys))):
            print(
                "GAPS",
                prefix,
                page,
                [a for a in range(JX[-1]) if a not in JX],
                [a for a in range(IY[-1]) if a not in IY],
                b.get("n"),
                len(xs),
                len(ys),
            )
        prices = []
        for c in range(5):
            p = d.pages[page - 1 + c * step]
            ch = [
                c0
                for c0 in p.chars
                if abs(c0["matrix"][1]) < 1e-3 and c0["matrix"][0] > 0 and c0["size"] < 6.3 and not c0["text"].isspace()
            ]
            best = None
            for off in [k * 0.25 for k in range(-8, 9)]:
                for oy in (-1, 0, 1):
                    cell = defaultdict(list)
                    w = (xs[1] - xs[0]) / 2 + 0.01
                    for q in ch:
                        x = (q["x0"] + q["x1"]) / 2 - off
                        y = q["matrix"][5] - oy
                        i = min(range(len(ys)), key=lambda k: abs(ys[k] - y))
                        if abs(ys[i] - y) > 1.3:
                            continue
                        j = min(range(len(xs)), key=lambda k: abs(xs[k] - x))
                        if abs(xs[j] - x) > w or (b["kind"] == "tri" and j > i):
                            continue
                        cell[i, j].append((x, q["text"], abs(xs[j] - x)))
                    M = {}
                    bad = []
                    sp = 0
                    for k, v in cell.items():
                        v.sort()
                        t = "".join(a[1] for a in v)
                        m = (v[0][0] + v[-1][0]) / 2
                        sp += abs(m - xs[k[1]])
                        if VAL.match(t) and float(t.replace(",", ".")) < 400:
                            M[k] = float(t.replace(",", "."))
                        elif not NONE.match(t):
                            bad.append((k, t))
                    s = (len(bad) - len(M) * 0.01, sp)
                    if best is None or s < best[0]:
                        best = (s, M, bad, off, oy)
                if c == 0 and False:
                    break
            prices.append(best)
        keys = sorted(set().union(*[set(p[1]) for p in prices]))
        full = [k for k in keys if all(k in p[1] for p in prices)]
        order = [
            k
            for k in full
            if not prices[4][1][k] <= prices[0][1][k] <= prices[1][1][k] <= prices[2][1][k] <= prices[3][1][k]
        ]
        print(
            prefix,
            page,
            b["kind"],
            "cells",
            len(keys),
            "full",
            len(full),
            "misordered",
            len(order),
            [(k, [p[1][k] for p in prices]) for k in order[:6]],
            "bad",
            [(p[3], p[4], len(p[2]), p[2][:4]) for p in prices],
            flush=True,
        )
        b2 = {k: v for k, v in b.items() if k != "cells"}
        b2["cells"] = [[IY[i] + (b["kind"] == "tri"), JX[j]] + [p[1].get((i, j)) for p in prices] for i, j in keys]
        if prefix == "e":
            escota(b2)
        out.append(b2)
    json.dump(out, open(f"{WORK}/v/{prefix}{page}.all.json", "w"), ensure_ascii=False)


main(*sys.argv[1:])
