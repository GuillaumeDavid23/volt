"""Deterministic interpretation of natural-language place queries (French first, no AI service).

"mcdo sur mon trajet"                     brand mcdonald s, along the route
"burger king dans 100 km"                 brand, along the route, within the next 100 km
"restaurant ouvert à mon arrivée"         category, open at the arrival time
"lidl avec parking"                       brand, requires parking
"boulangerie à moins de 5 minutes de détour"  category, along the route, detour <= 5 min
"toilettes sur les 30 prochains kilomètres"   category, along the route, next 30 km
"aire de repos avec recharge"             category, requires charging
"restaurant accessible à pied depuis une borne" category, walkable from a charger
"hôtel avec recharge électrique"          category, requires charging
"supermarché proche de ma prochaine recharge"  category, near the next charging stop
Whatever is not understood stays as free text for the name search.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field

from .taxonomy import brand_aliases, category_words
from .text import fold


@dataclass
class Intent:
    text: str = ""                    # folded free text left for name search
    categories: list = field(default_factory=list)
    brand: str | None = None
    along_route: bool = False
    within_km: float | None = None    # along the route (next N km) or around the pivot
    max_detour_min: float | None = None
    open_now: bool = False
    open_at_arrival: bool = False
    open_at: str | None = None        # "HH:MM" given explicitly
    requires: list = field(default_factory=list)   # parking, ev_charging, toilets, wheelchair, drive_through...
    near_charger: bool = False        # walkable from a charging station
    near_next_charge: bool = False
    near_destination: bool = False
    city: str | None = None
    text_is_category: bool = False    # the free text only names categories ("boulangerie"): no name filter
    raw: str = ""                     # folded words left after the intent phrases, stop words kept


_ROUTE = [r"\bsur (?:mon|le|la|ma) (?:trajet|route|itineraire|chemin)\b", r"\ben route\b", r"\bsur la route\b",
          r"\bsur l autoroute\b", r"\ble long (?:du|de mon) (?:trajet|itineraire|parcours)\b"]
_REQ = [(r"\bavec (?:un )?parking\b|\bparking gratuit\b", "parking"),
        (r"\bavec (?:une )?(?:borne|bornes|recharge|recharge electrique|borne de recharge|superchargeur)\b", "ev_charging"),
        (r"\bavec (?:des )?(?:toilettes|wc)\b", "toilets"),
        (r"\b(?:accessible (?:pmr|fauteuil|handicape)s?|pmr|acces handicape)\b", "wheelchair"),
        (r"\b(?:avec )?drive\b|\bau volant\b", "drive_through"),
        (r"\bavec (?:une )?terrasse\b", "outdoor_seating"),
        (r"\bavec (?:une )?aire de jeux\b|\bpour (?:les )?enfants\b", "playground"),
        (r"\b(?:table a langer|espace bebe)\b", "changing_table"),
        (r"\b(?:chien|chiens) (?:accepte|acceptes|admis)\b|\bavec (?:mon )?chien\b", "dog")]


def parse(q: str) -> Intent:
    f = " " + fold(q) + " "
    it = Intent()

    def take(pattern):
        nonlocal f
        m = re.search(pattern, f)
        if m:
            f = f[:m.start()] + " " + f[m.end():]
        return m

    for p in _ROUTE:
        if take(p):
            it.along_route = True
    if m := take(r"\bsur les? (\d+) (?:prochains? )?(?:km|kilometres?)\b"):
        it.along_route, it.within_km = True, float(m.group(1))
    if m := take(r"\b(?:dans|d ici|a moins de|sous) (\d+) ?(?:km|kilometres?)\b"):
        it.within_km = float(m.group(1))
    if m := take(r"\ba moins de (\d+) ?(?:min|mn|minutes?) (?:de )?detour\b|\b(\d+) ?(?:min|minutes?) de detour\b"):
        it.along_route, it.max_detour_min = True, float(m.group(1) or m.group(2))
    if take(r"\bsans (?:faire de )?detour\b|\bpeu de detour\b"):
        it.along_route, it.max_detour_min = True, 3.0
    if take(r"\bouverts? a (?:mon|l) arrivee\b|\bouverts? quand j arrive\b"):
        it.open_at_arrival = True
    if m := take(r"\bouverts? (?:a|vers) (\d{1,2}) ?h ?(\d{2})?\b"):
        it.open_at = f"{int(m.group(1)):02d}:{m.group(2) or '00'}"
    if take(r"\bouverts?(?: maintenant)?\b|\ben ce moment\b"):
        it.open_now = True
    if take(r"\b(?:accessibles? )?a pied (?:depuis|d) (?:une|la|ma) (?:borne|recharge)\b|\bpendant (?:la|ma) recharge\b"):
        it.near_charger = True
    if take(r"\b(?:proches? de|pres de|autour de|a cote de) (?:ma|la) prochaine (?:recharge|borne|charge)\b"):
        it.near_next_charge = True
    if take(r"\b(?:a|pres de|autour de) (?:ma|la) destination\b|\ba l arrivee\b"):
        it.near_destination = True
    for p, req in _REQ:
        if take(p):
            it.requires.append(req)
    if m := take(r"\b(?:a|au|aux|pres de|autour de|vers) ([a-z][a-z ]+?)\s*$"):
        it.city = m.group(1).strip()
    words = f.split()
    it.raw = " ".join(words)
    # brand: longest alias first
    al = brand_aliases()
    for n in (4, 3, 2, 1):
        for i in range(len(words) - n + 1):
            ph = " ".join(words[i:i + n])
            if ph in al and not it.brand and (n > 1 or len(ph) >= 2):
                it.brand = al[ph]
                words = words[:i] + words[i + n:]
                break
    cw = category_words()
    covered = [False] * len(words)
    for n in (4, 3, 2, 1):
        for i in range(len(words) - n + 1):
            ph = " ".join(words[i:i + n])
            key = ph if ph in cw else (ph[:-1] if ph.endswith("s") and ph[:-1] in cw else None)
            if key and not any(covered[i:i + n]):
                it.categories += [c for c in cw[key] if c not in it.categories]
                for k in range(i, i + n):
                    covered[k] = True
    # plural forms ("restaurants", "toilettes" already plural in labels)
    rest, rest_cov = [], []
    for w, cov in zip(words, covered):
        if w not in ("un", "une", "des", "le", "la", "les", "de", "du", "d", "l", "mon", "ma", "mes", "je", "veux",
                       "cherche", "trouve", "trouver", "y", "a", "il", "pour", "manger", "proche", "pres", "le",
                       "plus", "prochain", "prochaine"):
            rest.append(w)
            rest_cov.append(cov)
    if "manger" in fold(q).split() and not it.categories and not it.brand:
        it.categories = ["food.restaurant", "food.fast_food"]
    it.text = " ".join(rest)
    it.text_is_category = bool(rest) and all(rest_cov)
    return it
