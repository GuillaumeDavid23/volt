"""Canonical fuel station brands: display name, group and whether the group is a supermarket chain.

One table for both brand sources (OSM tags in fuel_brands.py, neighbouring shops in brands.py), so the app sees the
same names whatever the source. A string that matches no entry is not a known brand.
"""

from __future__ import annotations

import re
import unicodedata

# key (folded) -> (display, group, supermarket)
BRANDS: dict[str, tuple[str, str, bool]] = {}


def _add(display: str, group: str, supermarket: bool, *keys: str) -> None:
    for k in (display, *keys):
        BRANDS[fold(k)] = (display, group, supermarket)


def fold(s: str) -> str:
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return " ".join(re.sub(r"[^a-z0-9]+", " ", s).split())


_add("TotalEnergies", "totalenergies", False, "total", "totalenergies access", "total energies", "station total")
_add("Total Access", "totalenergies", False, "totalenergies access", "total access")
_add("Elan", "totalenergies", False)
_add("Esso", "esso", False, "esso express")
_add("BP", "bp", False, "bp express")
_add("Shell", "shell", False)
_add("Avia", "avia", False)
_add("Agip", "eni", False, "eni")
_add("Dyneff", "dyneff", False)
_add("Vito", "vito", False)
_add("Gulf", "gulf", False)
_add("Q8", "q8", False)
_add("Texaco", "texaco", False)
_add("AS24", "as24", False, "as 24")
_add("E.Leclerc", "leclerc", True, "leclerc", "e leclerc", "centre e leclerc", "e leclerc drive")
_add("Intermarché", "intermarche", True, "intermarche", "intermarche super", "intermarche hyper",
     "intermarche contact", "intermarche express")
_add("Carrefour", "carrefour", True, "carrefour market", "carrefour contact", "carrefour express")
_add("Super U", "u", True, "systeme u", "hyper u", "u express", "station u", "u", "magasins u")
_add("Auchan", "auchan", True, "auchan supermarche", "auchan hypermarche")
_add("Casino", "casino", True, "geant casino", "geant", "supercasino")
# Carrefour bought Cora and Match in 2024 and rebranded every Cora in France from 1 October 2024.
_add("Cora", "carrefour", True)
_add("Netto", "netto", True)
_add("Leader Price", "leader price", True)
_add("Match", "carrefour", True, "supermarche match")
_add("Spar", "spar", True)


def lookup(s: str | None) -> tuple[str, str, bool] | None:
    if not s:
        return None
    for part in s.split(";"):
        hit = BRANDS.get(fold(part))
        if hit:
            return hit
    return None


def in_name(name: str | None) -> tuple[str, str, bool] | None:
    """A known brand written at the start of a station name ("Total Access Amiens", "Super U Rue")."""
    if not name:
        return None
    words = fold(name).split()
    for n in (3, 2, 1):
        hit = BRANDS.get(" ".join(words[:n]))
        if hit and (n > 1 or len(words[0]) > 2):
            return hit
    return None
