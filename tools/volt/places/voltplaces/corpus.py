"""Search corpus format (tools/volt/search_bench/scenarios.tsv columns + optional expected_cat)."""
from __future__ import annotations

from .match import dist_m


def load(path: str) -> list[dict]:
    rows = []
    for line in open(path, encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        c = line.rstrip("\n").split("\t")
        c += ["-"] * (11 - len(c))
        rows.append(dict(id=c[0], kind=c[1], q=c[2], ulat=float(c[3]), ulon=float(c[4]), ename=c[5],
                         elat=float(c[6]), elon=float(c[7]), radius=float(c[8]), note=c[9], ecat=c[10]))
    return rows


def hit(r, s: dict) -> bool:
    if dist_m(r.lat, r.lon, s["elat"], s["elon"]) > s["radius"]:
        return False
    if s["kind"] == "categorie" and s["ecat"] != "-":
        return r.cat == s["ecat"]
    return True
