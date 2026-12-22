"""France: « Prix des carburants en France - Flux instantané - v2 », Ministère de l'Économie (DGCCRF).

Licence Ouverte 2.0. The flow is refreshed every 10 minutes. Its price times carry a « +00:00 » suffix but are
the Paris clock: on 22/12 at 17:55 UTC the latest price was stamped 18:18 (checked in FUEL_DATA.md §2).
"""

from __future__ import annotations

import datetime as dt
import json
import os
import sys
from zoneinfo import ZoneInfo

# fuel/ runs alone on the server: hours.py is a copy of voltplaces/hours.py (a test keeps them identical).
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import hours as hours_mod  # noqa: E402

COUNTRY = "FR"
CURRENCY = "EUR"
LICENSE = "etalab-2.0"
ATTRIBUTION = "Ministère de l'Économie, prix des carburants (prix-carburants.gouv.fr), Licence Ouverte 2.0"
SOURCE_PAGE = "https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree"
DOWNLOAD_URL = ("https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/"
                "prix-des-carburants-en-france-flux-instantane-v2/exports/json")
# A flow with fewer stations is a broken export, not France (9 850 on 22/12).
MIN_STATIONS = 8000
PARIS = ZoneInfo("Europe/Paris")

# Flow fields -> common fuel codes (EN 16942 labels at the pump).
FUELS = {"gazole": "B7", "sp95": "E5_95", "e10": "E10", "sp98": "E5_98", "e85": "E85", "gplc": "LPG"}
SERVICES = {
    "Toilettes publiques": "toilets", "Boutique alimentaire": "shop_food", "Boutique non alimentaire": "shop",
    "Restauration à emporter": "takeaway", "Restauration sur place": "restaurant", "Bornes électriques": "ev_charging",
    "DAB (Distributeur automatique de billets)": "atm", "Station de gonflage": "air", "Lavage automatique": "car_wash",
    "Lavage manuel": "car_wash_manual", "Douches": "showers", "Piste poids lourds": "hgv", "Espace bébé": "baby_changing",
    "Automate CB 24/24": "card_24_7", "Aire de camping-cars": "motorhome", "Wifi": "wifi",
}


def utc_epoch(paris_clock: str | None) -> int | None:
    """'2026-12-18T10:08:17+00:00' (Paris clock despite the suffix) -> UTC epoch seconds."""
    if not paris_clock:
        return None
    local = dt.datetime.fromisoformat(str(paris_clock).replace(" ", "T")[:19]).replace(tzinfo=PARIS)
    return int(local.timestamp())


def _list(raw, key):
    if not raw:
        return []
    v = json.loads(raw) if isinstance(raw, str) else raw
    v = v.get(key, []) if isinstance(v, dict) else v
    return [v] if isinstance(v, (dict, str)) else list(v)


def _hours(raw) -> str:
    """Opening hours, or "" when unknown. 1 148 stations of 22/12 declare every day closed while their prices are
    current (895 of them with a 24/7 card pump): that reads as a wrong declaration, so it is kept as unknown."""
    oh = hours_mod.from_prix_carburants(raw) or ""
    return "" if oh == "Mo-Su off" else oh


def row(d: dict) -> dict | None:
    g = d.get("geom") or {}
    if g.get("lat") is None or g.get("lon") is None:
        return None
    prices, ruptures = {}, {}
    for field, code in FUELS.items():
        p, at = d.get(field + "_prix"), utc_epoch(d.get(field + "_maj"))
        if p is not None and at:
            prices[code] = (round(float(p), 3), at)
        rtype = d.get(field + "_rupture_type")
        if rtype in ("temporaire", "definitive"):
            ruptures[code] = ("T" if rtype == "temporaire" else "P", utc_epoch(d.get(field + "_rupture_debut")))
    if not prices and not ruptures:
        return None
    return {
        "id": f"fr:{int(d['id'])}",
        "lat": float(g["lat"]), "lon": float(g["lon"]),
        "motorway": d.get("pop") == "A",
        "pay_24_7": d.get("horaires_automate_24_24") == "Oui",
        "prices": prices, "ruptures": ruptures,
        "opening_hours": _hours(d.get("horaires")),
        "services": sorted({SERVICES[x] for x in _list(d.get("services"), "service") if x in SERVICES}),
        "postcode": str(d.get("cp") or ""), "city": d.get("ville") or "",
    }


def parse(raw: bytes) -> list[dict]:
    flow = json.loads(raw.decode("utf-8"))
    return [r for r in (row(d) for d in flow) if r]
