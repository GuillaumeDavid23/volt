#!/usr/bin/env python3
"""Top result of the reference engine for each query of a strict corpus (strict_eval.py format), user at Amiens.

Usage: town_typo_run.py PACKS_DIR CORPUS.tsv OUT.tsv [--national places-index-FR.sqlite]"""
import csv
import glob
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.search import Engine  # noqa: E402


def main():
    packs, corpus, out = sys.argv[1:4]
    nat = sys.argv[sys.argv.index("--national") + 1] if "--national" in sys.argv else None
    e = Engine(sorted(glob.glob(os.path.join(packs, "places-*.sqlite"))), national_index=nat)
    with open(out, "w", encoding="utf-8") as f:
        for r in csv.DictReader((ln for ln in open(corpus, encoding="utf-8") if not ln.startswith("#")),
                                delimiter="\t"):
            res = e.search(r["query"], 49.894, 2.296, limit=1)
            f.write("\t".join([r["id"], res[0].name if res else "", (res[0].city or "") if res else ""]) + "\n")


if __name__ == "__main__":
    main()
