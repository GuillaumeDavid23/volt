#!/usr/bin/env python3
"""Builds the national fuel-prices file (docs/volt/places/FUEL_DATA.md) from the official prix-carburants flow.

    fuel_prices.py FLUX.json OUT.json.gz [--fetched=ISO8601]

FLUX.json is the "Prix des carburants en France - Flux instantané - v2" export of data.economie.gouv.fr
(JSON, gzip accepted). Licence Ouverte 2.0, Ministère de l'Économie (DGCCRF). Nothing is invented: a price
keeps the date the station declared, a station without coordinates or prices is kept only if it has
something true to say (a rupture), an unknown value stays absent.
"""

from __future__ import annotations

import argparse
import datetime as dt
import gzip
import json
import os
import statistics
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from voltplaces import hours as hours_mod  # noqa: E402

SCHEMA = 1
# Codes of the flow -> neutral codes of the file (EN 228 / EN 590 / EN 589 labels shown at the pump).
FUELS = {
    "gazole": "diesel",  # B7
    "sp95": "sp95",  # E5
    "e10": "e10",
    "sp98": "sp98",  # E5
    "e85": "e85",
    "gplc": "lpg",
}
SERVICES = {
    "Toilettes publiques": "toilets", "Boutique alimentaire": "shop_food", "Boutique non alimentaire": "shop",
    "Restauration à emporter": "takeaway", "Restauration sur place": "restaurant", "Bornes électriques": "ev_charging",
    "DAB (Distributeur automatique de billets)": "atm", "Station de gonflage": "air", "Lavage automatique": "car_wash",
    "Lavage manuel": "car_wash_manual", "Douches": "showers", "Piste poids lourds": "hgv", "Espace bébé": "baby_changing",
    "Automate CB 24/24": "card_24_7", "Aire de camping-cars": "motorhome", "Wifi": "wifi",
}
LICENSE = "etalab-2.0"
ATTRIBUTION = "Ministère de l'Économie, prix des carburants (prix-carburants.gouv.fr), Licence Ouverte 2.0"
SOURCE = "https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree"


def _local(s: str | None) -> str | None:
    """'2026-12-18T10:08:17+00:00' -> '2026-12-18T10:08:17'. The flow labels as UTC the clock time the station
    declared (same digits as the '@maj' field): kept without zone rather than claiming one."""
    if not s:
        return None
    return str(s).replace(" ", "T")[:19]


def _decimals(v: float) -> int:
    s = repr(float(v))
    return len(s.split(".")[1].rstrip("0")) if "." in s else 0


def _precision_m(lat: float, lon: float) -> int:
    """Grid step of the published coordinates: 3 decimals is about 100 m, too coarse to tell motorway sides."""
    d = min(_decimals(lat), _decimals(lon))
    return {0: 100000, 1: 10000, 2: 1000, 3: 100, 4: 10}.get(d, 1)


def _list(raw, key: str) -> list:
    if not raw:
        return []
    v = json.loads(raw) if isinstance(raw, str) else raw
    v = v.get(key, []) if isinstance(v, dict) else v
    return [v] if isinstance(v, (dict, str)) else list(v)


def station(d: dict) -> dict | None:
    g = d.get("geom") or {}
    if g.get("lat") is None or g.get("lon") is None:
        return None
    lat, lon = float(g["lat"]), float(g["lon"])
    prices, ruptures = {}, {}
    for code, out in FUELS.items():
        p, maj = d.get(code + "_prix"), _local(d.get(code + "_maj"))
        if p is not None and maj:
            prices[out] = {"eur_l": round(float(p), 3), "updated": maj}
        rtype = d.get(code + "_rupture_type")
        if rtype in ("temporaire", "definitive"):
            ruptures[out] = {"type": "temporary" if rtype == "temporaire" else "permanent",
                             "since": _local(d.get(code + "_rupture_debut"))}
    if not prices and not ruptures:
        return None
    s = {
        "id": int(d["id"]),
        "lat": lat, "lon": lon, "pos_m": _precision_m(lat, lon),
        "motorway": d.get("pop") == "A",
        "postcode": str(d.get("cp") or ""),
        "city": d.get("ville") or "",
        "address": d.get("adresse") or "",
        "prices": prices,
    }
    if ruptures:
        s["ruptures"] = ruptures
    oh = hours_mod.from_prix_carburants(d.get("horaires"))
    if oh:
        s["opening_hours"] = oh
    if d.get("horaires_automate_24_24") == "Oui":
        s["pay_at_pump_24_7"] = True
    services = sorted({SERVICES[x] for x in _list(d.get("services"), "service") if x in SERVICES})
    if services:
        s["services"] = services
    return s


def build(flow: list[dict], fetched: str) -> dict:
    stations = [s for s in (station(d) for d in flow) if s]
    stations.sort(key=lambda s: s["id"])
    medians = {}
    for code in FUELS.values():
        vals = [s["prices"][code]["eur_l"] for s in stations if code in s["prices"]]
        if vals:
            medians[code] = {"eur_l": round(statistics.median(vals), 3), "stations": len(vals)}
    return {
        "kind": "fuel-prices", "schema": SCHEMA, "zone": "FR",
        "fetched": fetched, "source": SOURCE, "license": LICENSE, "attribution": ATTRIBUTION,
        "national_median": medians,
        "stations": stations,
    }


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("flow")
    ap.add_argument("out")
    ap.add_argument("--fetched", help="UTC time of the download, ISO 8601 (default: the file's mtime)")
    a = ap.parse_args(argv)
    opener = gzip.open if open(a.flow, "rb").read(2) == b"\x1f\x8b" else open
    with opener(a.flow, "rt", encoding="utf-8") as f:
        flow = json.load(f)
    fetched = a.fetched or dt.datetime.fromtimestamp(os.path.getmtime(a.flow), dt.timezone.utc).strftime(
        "%Y-%m-%dT%H:%M:%SZ")
    out = build(flow, fetched)
    data = json.dumps(out, ensure_ascii=False, separators=(",", ":")).encode()
    with gzip.GzipFile(a.out, "wb", mtime=0) as f:
        f.write(data)
    print(json.dumps({"stations": len(out["stations"]), "flow": len(flow), "bytes_json": len(data),
                      "bytes_gz": os.path.getsize(a.out), "national_median": out["national_median"]},
                     ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
