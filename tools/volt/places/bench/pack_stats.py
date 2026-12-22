#!/usr/bin/env python3
"""Measured content of a set of packs: provenance, fields filled, categories, access points.

Usage: pack_stats.py PACKS_DIR
"""
import glob
import os
import sqlite3
import sys
from collections import Counter


def pct(a, b):
    return f"{100 * a / b:.1f} %" if b else "-"


def main():
    d = sys.argv[1]
    for f in sorted(glob.glob(os.path.join(d, "places-*.sqlite"))):
        db = sqlite3.connect(f"file:{f}?mode=ro", uri=True)
        n = db.execute("SELECT count(*) FROM place").fetchone()[0]
        print(f"## {os.path.basename(f)}  {n} lieux, {os.path.getsize(f) / 1e6:.1f} Mo")
        q = lambda sql: db.execute(sql).fetchone()[0]  # noqa: E731
        kinds = Counter()
        for (srcs,) in db.execute("SELECT group_concat(DISTINCT ns) FROM ref GROUP BY place"):
            kinds[",".join(sorted(srcs.split(",")))] += 1
        print("  provenance :", ", ".join(f"{k} {v} ({pct(v, n)})" for k, v in kinds.most_common(8)))
        for col in ("phone", "website", "brand", "hours", "address"):
            print(f"  {col:<8}: {pct(q(f'SELECT count(*) FROM place WHERE {col} IS NOT NULL'), n)}")
        print("  flags    :", ", ".join(f"{b}={pct(q(f'SELECT count(*) FROM place WHERE flags & {b}'), n)}"
                                       for b in (2, 4, 8, 16, 32, 64, 128, 256)))
        print("  statut   :", dict(db.execute("SELECT status, count(*) FROM place GROUP BY 1").fetchall()))
        print("  groupes  :", dict(db.execute("SELECT grp, count(*) FROM place GROUP BY 1 ORDER BY 2 DESC")))
        print("  attr     :", dict(db.execute("SELECT key, count(DISTINCT sid) FROM attr GROUP BY 1 ORDER BY 2 DESC "
                                              "LIMIT 12")))
        if "access" in {r[0] for r in db.execute("SELECT name FROM sqlite_master")}:
            ac = q("SELECT count(DISTINCT sid) FROM access")
            print("  accès    :", ac, "lieux ;", dict(db.execute(
                "SELECT kind, count(*) FROM access GROUP BY 1")), "; meilleur candidat :", dict(db.execute(
                    "SELECT kind, count(*) FROM (SELECT sid, kind, max(conf) FROM access GROUP BY sid) GROUP BY 1")))
        else:
            print("  bornes   :", q("SELECT count(DISTINCT place) FROM charger_link"), "lieux à < 400 m d'une station IRVE")
        db.close()


if __name__ == "__main__":
    main()
