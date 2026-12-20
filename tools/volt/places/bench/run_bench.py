#!/usr/bin/env python3
"""Runs a corpus (scenarios.tsv format + optional expected_cat) against VoltNav Places packs.

Usage: run_bench.py PACKS_DIR CORPUS.tsv [--core-only] [--out RESULTS.tsv]
Metrics: top 1, top 5, found in 20, by kind; latency p50/p95/p99 (warm, single thread); peak RSS.
"""
import argparse
import glob
import os
import resource
import statistics
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.match import dist_m  # noqa: E402
from voltplaces.search import Engine  # noqa: E402


def load(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        c = line.rstrip("\n").split("\t")
        c += ["-"] * (11 - len(c))
        rows.append(dict(id=c[0], kind=c[1], q=c[2], ulat=float(c[3]), ulon=float(c[4]), ename=c[5],
                         elat=float(c[6]), elon=float(c[7]), radius=float(c[8]), note=c[9], ecat=c[10]))
    return rows


def hit(r, s):
    if dist_m(r.lat, r.lon, s["elat"], s["elon"]) > s["radius"]:
        return False
    if s["kind"] == "categorie" and s["ecat"] != "-":
        return r.cat == s["ecat"]
    return True


def pct(v, p):
    v = sorted(v)
    return v[min(len(v) - 1, int(round(p / 100 * (len(v) - 1))))]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("corpus")
    ap.add_argument("--core-only", action="store_true")
    ap.add_argument("--out")
    a = ap.parse_args()
    files = sorted(glob.glob(os.path.join(a.packs, "places-*.sqlite")))
    if a.core_only:
        files = [f for f in files if "places-osm-" not in f]
    e = Engine(files)
    rows = load(a.corpus)
    for s in rows[:20]:  # warm-up (page cache), not measured
        e.search(s["q"], s["ulat"], s["ulon"], limit=20)
    lat, by = [], {}
    out = []
    for s in rows:
        t = time.perf_counter()
        res = e.search(s["q"], s["ulat"], s["ulon"], limit=20)
        ms = (time.perf_counter() - t) * 1000
        lat.append(ms)
        rank = next((i + 1 for i, r in enumerate(res) if hit(r, s)), None)
        k = by.setdefault(s["kind"], [0, 0, 0, 0])
        k[0] += 1
        k[1] += rank == 1
        k[2] += rank is not None and rank <= 5
        k[3] += rank is not None
        top = res[0] if res else None
        out.append("\t".join(str(x) for x in (s["id"], s["kind"], s["q"], rank or "-", f"{ms:.1f}",
                                              top.name if top else "-", top.sid if top else "-",
                                              f"{dist_m(top.lat, top.lon, s['elat'], s['elon']):.0f}" if top else "-",
                                              top.pack if top else "-")))
    tot = [sum(v[i] for v in by.values()) for i in range(4)]
    print(f"packs: {', '.join(os.path.basename(f) for f in files)}")
    print(f"{'kind':<12} {'n':>4} {'top1':>6} {'top5':>6} {'found':>6}")
    for kind, (n, t1, t5, f) in sorted(by.items()) + [("TOTAL", tot)]:
        print(f"{kind:<12} {n:>4} {100 * t1 / n:>5.1f}% {100 * t5 / n:>5.1f}% {100 * f / n:>5.1f}%")
    print(f"latency ms: p50 {statistics.median(lat):.1f}  p95 {pct(lat, 95):.1f}  p99 {pct(lat, 99):.1f}  "
          f"max {max(lat):.1f}")
    print(f"peak RSS: {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024:.0f} MB")
    if a.out:
        with open(a.out, "w") as f:
            f.write("id\tkind\tquery\trank\tms\ttop_name\ttop_sid\ttop_dist_m\ttop_pack\n" + "\n".join(out) + "\n")


if __name__ == "__main__":
    main()
