"""Extract matrices from Vinci guides. python3 -I grid.py pdf first last"""

import pdfplumber
import sys
import math


def lines_of(chars):
    """group rotated chars into label lines; returns list of (text, startx, starty, u, size)"""
    # direction 45deg: d=(c,s) in PDF coords (y up)
    L = []
    pts = []
    for c in chars:
        a, b, _, _, e, f = c["matrix"]
        n = math.hypot(a, b)
        ca, sa = a / n, b / n
        pts.append((round(-e * sa + f * ca, 1), e * ca + f * sa, c["text"], e, f, c["size"], c))
    pts.sort(key=lambda p: (p[0], p[1]))
    groups = []
    for p in pts:
        for g in groups[::-1]:
            if abs(g[-1][0] - p[0]) <= 0.35:
                g.append(p)
                break
        else:
            groups.append([p])
    for g in groups:
        g.sort(key=lambda p: p[1])
        cur = [g[0]]
        for p in g[1:]:
            if p[1] - cur[-1][1] > 14:
                L.append(cur)
                cur = [p]
            else:
                cur.append(p)
        L.append(cur)
    out = []
    for g in L:
        s = ""
        last = None
        for p in g:
            w = p[6].get("width", 0)
            if last is not None and p[1] - last[1] > 0.95 * p[5] and not s.endswith(" "):
                s += " "
            s += p[2]
            last = p
        out.append((s.strip(), g[0][3], g[0][4], g[0][0], g[0][5]))
    return out


if __name__ == "__main__":
    d = pdfplumber.open(sys.argv[1])
    p = d.pages[int(sys.argv[2]) - 1]
    rot = [c for c in p.chars if abs(c["matrix"][1]) > 0.1 and abs(c["matrix"][0]) > 0.1]
    for l in sorted(lines_of(rot), key=lambda l: -l[3]):
        print(l[0], [round(x, 1) for x in l[1:]])
    num = [c for c in p.chars if abs(c["matrix"][1]) < 1e-3 and c["size"] < 6]
    print(
        [(c["text"], round(c["x0"], 1), round(c["top"], 1), round(c["size"], 1), c["fontname"][-14:]) for c in num[:30]]
    )
