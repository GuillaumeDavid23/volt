"""Brand of a fuel station from neighbouring shops (places-brands-<CC>.sqlite, FUEL_DATA.md §3.6, rule 2).

The official flows carry no brand. A station takes the brand of a known shop of an oil brand within 100 m, or else
of a supermarket brand within 150 m when no other supermarket group is within 300 m. Nationally (22/12, 400
stations outside 80/62, against the brands' own locators): oil 87 % right, supermarket 92 %, so both are LOW. The
OpenStreetMap tags of the station come first (fuel_brands.py); this rule also confirms them for HIGH.
"""

from __future__ import annotations

import math
import os
import sqlite3
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brand_names  # noqa: E402

OIL = {"total", "esso", "bp", "shell", "avia", "agip", "dyneff", "elan"}
SUPERMARKETS = {"auchan", "auchan supermarche", "carrefour", "carrefour market", "carrefour contact", "casino",
                "e leclerc", "intermarche", "netto", "super u", "systeme u", "hyper u", "u express"}
OIL_KM = 0.1
SUPERMARKET_KM = 0.15
ALONE_KM = 0.3

def _group(b: str) -> str:
    return "u" if b in ("super u", "systeme u", "hyper u", "u express") else b.split()[0]


def _km(la1, lo1, la2, lo2):
    return math.hypot((lo2 - lo1) * math.cos(math.radians((la1 + la2) / 2)), la2 - la1) * 111.32


class Brands:
    def __init__(self, path: str):
        con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
        self.grid: dict[tuple[int, int], list] = {}
        for b, lat, lon in con.execute("SELECT brand, lat, lon FROM brand_place"):
            if b in OIL or b in SUPERMARKETS:
                la, lo = lat / 1e5, lon / 1e5
                self.grid.setdefault((int(la * 100), int(lo * 100)), []).append((b, la, lo))
        con.close()

    def of(self, lat: float, lon: float) -> tuple[str, str, bool] | None:
        """(display brand, confidence, supermarket) or None. Never HIGH: a neighbouring shop is not the station."""
        near = []
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for b, la, lo in self.grid.get((int(lat * 100) + dy, int(lon * 100) + dx), []):
                    d = _km(lat, lon, la, lo)
                    if d <= ALONE_KM:
                        near.append((d, b))
        near.sort()
        oil = [b for d, b in near if b in OIL and d <= OIL_KM]
        if oil:
            # MEDIUM was set before measuring; 87 % right nationally (FUEL_DATA.md §3.6.1), under 90 %: LOW.
            return brand_names.lookup(oil[0])[0], "LOW", False
        sup = [(d, b) for d, b in near if b in SUPERMARKETS]
        if sup and sup[0][0] <= SUPERMARKET_KM and len({_group(b) for _, b in sup}) == 1:
            return brand_names.lookup(sup[0][1])[0], "LOW", True
        return None
