#!/usr/bin/env python3
"""Runs a corpus (scenarios.tsv format + optional expected_cat) against VoltNav Places packs.

Usage: run_bench.py PACKS_DIR CORPUS.tsv [--core-only] [--out RESULTS.tsv] [--national places-index-FR.sqlite]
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
from voltplaces.corpus import hit, load, tags  # noqa: E402
from voltplaces.match import dist_m  # noqa: E402
from voltplaces.search import Engine  # noqa: E402


def pct(v, p):
    v = sorted(v)
    return v[min(len(v) - 1, int(round(p / 100 * (len(v) - 1))))]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("corpus")
    ap.add_argument("--core-only", action="store_true")
    ap.add_argument("--out")
    ap.add_argument("--national", help="places-index-FR.sqlite: every French commune known (as in the application)")
    ap.add_argument("--by", default="", help="comma list of note tags to break down by, e.g. dep,zone,grp,typo")
    a = ap.parse_args()
    files = sorted(glob.glob(os.path.join(a.packs, "places-*.sqlite")))
    if a.core_only:
        files = [f for f in files if "places-osm-" not in f]
    e = Engine(files, national_index=a.national)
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
        keys = [s["kind"]] + [f"{t}={tags(s).get(t, '-')}" for t in a.by.split(",") if t]
        for key in keys:
            k = by.setdefault(key, [0, 0, 0, 0])
            k[0] += 1
            k[1] += rank == 1
            k[2] += rank is not None and rank <= 5
            k[3] += rank is not None
        top = res[0] if res else None
        out.append("\t".join(str(x) for x in (s["id"], s["kind"], s["q"], rank or "-", f"{ms:.1f}",
                                              top.name if top else "-", top.sid if top else "-",
                                              f"{dist_m(top.lat, top.lon, s['elat'], s['elon']):.0f}" if top else "-",
                                              top.pack if top else "-")))
    kinds = {s["kind"] for s in rows}
    tot = [sum(v[i] for k, v in by.items() if k in kinds) for i in range(4)]
    print(f"packs: {', '.join(os.path.basename(f) for f in files)}")
    print(f"{'kind':<22} {'n':>4} {'top1':>6} {'top5':>6} {'found':>6}")
    for kind, (n, t1, t5, f) in sorted(by.items()) + [("TOTAL", tot)]:
        print(f"{kind:<22} {n:>4} {100 * t1 / n:>5.1f}% {100 * t5 / n:>5.1f}% {100 * f / n:>5.1f}%")
    print(f"latency ms: p50 {statistics.median(lat):.1f}  p95 {pct(lat, 95):.1f}  p99 {pct(lat, 99):.1f}  "
          f"max {max(lat):.1f}")
    print(f"peak RSS: {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024:.0f} MB")
    if a.out:
        with open(a.out, "w") as f:
            f.write("id\tkind\tquery\trank\tms\ttop_name\ttop_sid\ttop_dist_m\ttop_pack\n" + "\n".join(out) + "\n")


if __name__ == "__main__":
    main()
