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


def _targets(s: dict) -> list[tuple[float, float]]:
    out = [(s["elat"], s["elon"])]
    for w in s["note"].split():
        if w.startswith("alt:"):
            out += [tuple(map(float, x.split(","))) for x in w[4:].split("|")]
    return out


def hit(r, s: dict) -> bool:
    """Right place: within radius of the expected position, or of an equally right alternative (another store
    of the same brand in the town the user named)."""
    if all(dist_m(r.lat, r.lon, la, lo) > s["radius"] for la, lo in _targets(s)):
        return False
    if s["kind"] in ("categorie", "autour") and s["ecat"] != "-":
        if s["ecat"].startswith("osm:"):  # holdout: the right kind is an OSM tag, mapped once here
            from .taxonomy import osm_category  # noqa: PLC0415
            k, _, v = s["ecat"][4:].partition("=")
            return r.cat == osm_category({k: v})
        return r.cat == s["ecat"]
    return True


def tags(s: dict) -> dict:
    """key=value words of the note column (holdout strata)."""
    return dict(w.split("=", 1) for w in s["note"].split() if "=" in w and not w.startswith("alt:"))
