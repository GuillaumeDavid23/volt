"""SANEF / SAPN price triangles -> v/<name>.json : [{labels, cells:[[a,b,c1..c5]]}], open rows printed."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import pdfplumber
import re
import json

P = re.compile(r"^\d+,\d+$")


def page(p, off, span):
    ws = p.extract_words(x_tolerance=1.0, y_tolerance=0.6, extra_attrs=["size"])
    rows = []
    for w in sorted(ws, key=lambda w: (w["top"], w["x0"])):
        for r in rows[-6:]:
            if abs(r[0] - w["top"]) < 1.5:
                r[1].append(w)
                break
        else:
            rows.append((w["top"], [w]))
    T = []
    cur = None
    opens = []
    for top, r in rows:
        r.sort(key=lambda w: w["x0"])
        if top < 100:
            continue
        # segments of label words
        seg = []
        prices = []
        for w in r:
            if P.match(w["text"]):
                prices.append(w)
                seg.append(None)
                continue
            if seg and seg[-1] is not None and w["x0"] - seg[-1][2] < 4:
                seg[-1][0] += " " + w["text"]
                seg[-1][2] = w["x1"]
            else:
                seg.append([w["text"], w["x0"], w["x1"]])
        seg = [s for s in seg if s]
        if (
            seg
            and seg[0][1] < 9.5
            and not prices
            and top > 105
            and re.search(r"[A-Z]{4}", seg[0][0])
            and not re.match("TARIF|POUR|PEAGE|PONT", seg[0][0].upper())
        ):
            cur = dict(st=[(seg[0][0], seg[0][1])], cells=[])
            T.append(cur)
            continue
        if cur is None:
            continue
        if not prices and not seg:
            continue
        labs = [s for s in seg if re.search(r"[A-ZÀ-Þ]{3}", s[0]) and not re.match(r"^(A\d+|AUTOROUTE)", s[0])]
        if prices and labs and labs[0][1] < prices[0]["x0"]:
            opens.append((round(top), " ".join(w["text"] for w in r)))
            continue
        last = max([w["x1"] for w in prices], default=0)
        lab = [s for s in labs if s[1] > last]
        if not prices:
            # label-only line: station without a price of its own above, or a continuation
            if lab and lab[0][1] > 9.5 and re.search(r"N°\d|\(A\d", lab[0][0]):
                cur["st"].append((lab[0][0], lab[0][1]))
                continue
            if lab:
                cur.setdefault("lone", []).append((lab[0][0], round(lab[0][1], 1), round(top)))
            continue
        k = None
        if lab and lab[0][1] - last < 60:
            k = len(cur["st"])
            cur["st"].append((lab[0][0], lab[0][1]))
        else:
            opens.append((round(top), "NOLABEL " + " ".join(w["text"] for w in r)))
            continue
        n = 0
        for w in prices:
            c = (w["x0"] + w["x1"]) / 2
            j = min(
                range(k),
                key=lambda j: abs(cur["st"][j][1] + off - c) if j else abs(w["x0"] - (10.4 if span < 16 else 6)),
            )
            d = abs(cur["st"][j][1] + off - c) if j else 0
            if d > span * 0.45:
                cur.setdefault("bad", []).append((lab[0][0], w["text"], round(d, 1)))
                continue
            cur["cells"].append((k, j, float(w["text"].replace(",", "."))))
    return T, opens


if __name__ == "__main__":
    for name, off, span in (("sanef", 6.3, 13.8), ("sapn", 9.3, 20.4)):
        d = pdfplumber.open(f"{WORK}/dl/{name}.pdf")
        PG = [page(d.pages[i], off, span) for i in range(1, 6)]
        for i, (T, o) in enumerate(PG):
            print(
                name,
                "class",
                i + 1,
                [
                    (len(t["st"]), len(t["cells"]), len({(a, b) for a, b, _ in t["cells"]}), len(t.get("bad", [])))
                    for t in T
                ],
            )
        T, o = PG[0]
        for t in T:
            print("  lone", t.get("lone"))
            print("  bad", t.get("bad"))
        for i in range(5):
            print(i + 1, PG[i][1])
        out = []
        for ti, t in enumerate(T):
            M = [{(a, b): v for a, b, v in PG[c][0][ti]["cells"]} for c in range(5)]
            assert all([s[0] for s in PG[c][0][ti]["st"]] == [s[0] for s in t["st"]] for c in range(5)), ti
            ks = sorted(set().union(*M))
            full = [k for k in ks if all(k in m for m in M)]
            mis = [k for k in full if not M[4][k] <= M[0][k] <= M[1][k] <= M[2][k] <= M[3][k]]
            print(ti, "cells", len(ks), "full", len(full), "misordered", mis[:5])
            out.append(dict(labels=[s[0] for s in t["st"]], cells=[[a, b] + [m[a, b] for m in M] for a, b in full]))
        json.dump(out, open(f"{WORK}/v/{name}.json", "w"), ensure_ascii=False)
