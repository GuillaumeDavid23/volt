#!/usr/bin/env python3
"""Per-query ranking dump of the reference engine, to compare line by line with the native fusion
(volt_search_bench). Never run it on a frozen corpus (holdout, indep): those stay aggregates only.

Usage: dump_ranks.py PACKS_DIR CORPUS.tsv OUT.tsv
Columns: id kind query user_lat user_lon pivot_kind pivot_lat pivot_lon city rank, then for the top 5:
sid name dist_from_pivot_m score text_score.
"""
import glob
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.corpus import hit, load  # noqa: E402
from voltplaces.search import Engine  # noqa: E402


def main():
    packs, corpus, out = sys.argv[1:4]
    if any(k in os.path.basename(corpus) for k in ("holdout", "indep")):
        sys.exit("frozen corpus: aggregates only (run_bench.py)")
    e = Engine(sorted(glob.glob(os.path.join(packs, "places-*.sqlite"))))
    head = ["id", "kind", "query", "user_lat", "user_lon", "pivot_kind", "pivot_lat", "pivot_lon", "city", "rank"]
    for i in range(1, 6):
        head += [f"t{i}_sid", f"t{i}_name", f"t{i}_dist_m", f"t{i}_score", f"t{i}_text"]
    with open(out, "w", encoding="utf-8") as f:
        f.write("\t".join(head) + "\n")
        for s in load(corpus):
            res = e.search(s["q"], s["ulat"], s["ulon"], limit=20)
            pv, pk, city = e.last_pivot
            rank = next((i + 1 for i, r in enumerate(res) if hit(r, s)), "-")
            row = [s["id"], s["kind"], s["q"], s["ulat"], s["ulon"], pk or "-", f"{pv[0]:.5f}" if pv else "-",
                   f"{pv[1]:.5f}" if pv else "-", city or "-", rank]
            for r in res[:5]:
                row += [r.sid, r.name, f"{r.distance_m:.0f}" if r.distance_m is not None else "-", r.score,
                        round(r.text_score, 3)]
            row += ["-"] * (len(head) - len(row))
            f.write("\t".join(str(x).replace("\t", " ") for x in row) + "\n")


if __name__ == "__main__":
    main()
