#!/usr/bin/env python3
"""Reference search over VoltNav Places packs (prototype of the on-device algorithm, to be ported to Kotlin).

Usage:
  search_pack.py PACK.sqlite "query" LAT LON            one query, prints the top 10
  search_pack.py --bench SCENARIOS.tsv PACK.sqlite...   runs the scenarios, prints hits and latency

Algorithm: (1) fold the query and expand brand synonyms; (2) FTS5 prefix query on names, commune and French
category words; (3) if too few hits, typo-tolerant fallback on the trigram index; (4) rerank candidates with a
token similarity score and a distance penalty from the user position.
"""
import math
import os
import re
import sqlite3
import statistics
import sys
import time

sys.path.insert(0, os.path.dirname(__file__))
from build_pack import fold  # noqa: E402

STOP = {"le", "la", "les", "l", "de", "du", "des", "d", "a", "au", "aux", "en", "et", "the", "chez"}


def load_synonyms():
    syn = {}
    for line in open(os.path.join(os.path.dirname(__file__), "brand_synonyms.tsv"), encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        canon, variants = line.rstrip("\n").split("\t")
        for v in variants.split("|"):
            syn[fold(v)] = fold(canon)
    return syn


SYN = load_synonyms()


def jw(a, b):
    """Jaro-Winkler similarity."""
    if a == b:
        return 1.0
    la, lb = len(a), len(b)
    if not la or not lb:
        return 0.0
    r = max(la, lb) // 2 - 1
    ma, mb = [False] * la, [False] * lb
    m = 0
    for i, c in enumerate(a):
        for j in range(max(0, i - r), min(lb, i + r + 1)):
            if not mb[j] and b[j] == c:
                ma[i] = mb[j] = True
                m += 1
                break
    if not m:
        return 0.0
    t, k = 0, 0
    for i in range(la):
        if ma[i]:
            while not mb[k]:
                k += 1
            t += a[i] != b[k]
            k += 1
    sim = (m / la + m / lb + (m - t / 2) / m) / 3
    p = 0
    while p < min(4, la, lb) and a[p] == b[p]:
        p += 1
    return sim + p * 0.1 * (1 - sim)


def expand(q):
    """Folded query variants: as typed, and with a known brand nickname replaced by the brand name."""
    out = [q]
    for v, canon in sorted(SYN.items(), key=lambda kv: -len(kv[0])):
        if re.search(rf"\b{re.escape(v)}\b", q):
            out.append(re.sub(rf"\b{re.escape(v)}\b", canon, q))
            break
    return out


def token_score(qtoks, text):
    """Mean over query tokens of the best similarity with a token of the indexed text."""
    toks = text.split()
    if not toks:
        return 0.0
    total = 0.0
    for q in qtoks:
        best = 0.0
        for t in toks:
            if t == q:
                s = 1.0
            elif t.startswith(q) and len(q) >= 2:
                s = 0.9
            else:
                s = jw(q, t) if len(q) >= 4 else 0.0
                s = s if s >= 0.84 else 0.0
            best = max(best, s)
        total += best
    return total / len(qtoks)


def search(db, query, lat, lon, k=10):
    variants = expand(fold(query))
    cand = {}
    for qv in variants:
        toks = [t for t in qv.split() if t not in STOP] or qv.split()
        if not toks:
            continue
        # Stage 1: all tokens must appear (last one as a prefix); OR-relaxation if nothing matches.
        for op in (" AND ", " OR "):
            expr = op.join(f'"{t}"' + ("*" if i == len(toks) - 1 else "") for i, t in enumerate(toks))
            rows = db.execute("SELECT rowid FROM fts WHERE fts MATCH ? ORDER BY rank LIMIT 400", (expr,)).fetchall()
            for (r,) in rows:
                cand.setdefault(r, set()).add(qv)
            if len(cand) >= k:
                break
        # Stage 2: typo fallback on trigrams of each token of 4+ letters.
        if len(cand) < k:
            tris = {t[i:i + 3] for t in toks if len(t) >= 4 for i in range(len(t) - 2)}
            if tris:
                expr = " OR ".join(f'"{g}"' for g in sorted(tris))
                for (r,) in db.execute("SELECT rowid FROM tri WHERE tri MATCH ? ORDER BY rank LIMIT 300", (expr,)):
                    cand.setdefault(r, set()).add(qv)
    if not cand:
        return []
    ids = list(cand)
    rows = db.execute(f"""SELECT p.id, p.name, p.lat, p.lon, p.city, p.cat, p.flags,
                                 (SELECT group_concat(n.name, ' | ') FROM name n WHERE n.place = p.id)
                          FROM place p WHERE p.id IN ({','.join('?' * len(ids))})""", ids).fetchall()
    scored = []
    coslat = math.cos(math.radians(lat))
    for pid, name, plat, plon, city, cat, flags, names in rows:
        text = fold(names or name) + " " + fold(city or "") + " " + fold((cat or "").replace("_", " "))
        s = 0.0
        for qv in variants:  # best over the typed query and its brand expansion
            qtoks = [t for t in qv.split() if t not in STOP] or qv.split()
            s = max(s, 0.6 * token_score(qtoks, text) + 0.4 * token_score(qtoks, fold(names or name)))
        d_km = math.hypot((plat - lat) * 110.574, (plon - lon) * 111.32 * coslat)
        s = s / (1 + d_km / 25)
        scored.append((s, pid, name, city, round(d_km, 2), plat, plon, flags))
    scored.sort(reverse=True)
    return scored[:k]


def bench(path_tsv, packs):
    dbs = [sqlite3.connect(p) for p in packs]
    lines = [l.rstrip("\n").split("\t") for l in open(path_tsv, encoding="utf-8") if l.strip() and not l.startswith("#")]
    lat_ms, results = [], []
    for sid, kind, query, ulat, ulon, exp_name, elat, elon, radius, *_ in lines:
        ulat, ulon, elat, elon, radius = map(float, (ulat, ulon, elat, elon, radius))
        t0 = time.perf_counter()
        res = []
        for db in dbs:
            res += search(db, query, ulat, ulon)
        res.sort(reverse=True)
        res = res[:10]
        lat_ms.append((time.perf_counter() - t0) * 1000)
        rank = None
        for i, (_, _, name, _, _, plat, plon, _) in enumerate(res):
            dist = math.hypot((plat - elat) * 110574, (plon - elon) * 111320 * math.cos(math.radians(elat)))
            if radius == 0 or dist <= radius:  # name ignored on purpose, see scenarios_places.tsv
                rank = i + 1
                break
        if kind == "absent":
            rank = None if rank else 1  # success = nothing returned near the closed place
        top = res[0][2] if res else "-"
        results.append((sid, kind, query, rank, top))
        print(f"{sid}\t{kind}\t{query}\t{rank or '-'}\t{top}\t{lat_ms[-1]:.1f} ms")
    n = len(results)
    top1 = sum(1 for r in results if r[3] == 1)
    top5 = sum(1 for r in results if r[3] and r[3] <= 5)
    print(f"\n{n} scenarios: top1 {top1} ({100 * top1 / n:.0f} %), top5 {top5} ({100 * top5 / n:.0f} %), "
          f"latency p50 {statistics.median(lat_ms):.1f} ms, p95 {sorted(lat_ms)[int(0.95 * n) - 1]:.1f} ms, "
          f"max {max(lat_ms):.1f} ms")


def main():
    if sys.argv[1] == "--bench":
        bench(sys.argv[2], sys.argv[3:])
        return
    db = sqlite3.connect(sys.argv[1])
    for r in search(db, sys.argv[2], float(sys.argv[3]), float(sys.argv[4])):
        print(r)


if __name__ == "__main__":
    main()
