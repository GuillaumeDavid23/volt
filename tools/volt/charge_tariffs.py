#!/usr/bin/env python3
"""Build Volt's charging-tariff pack from the QualiCharge open data (DGEC, Licence Ouverte 2.0).

Sources (https://www.data.gouv.fr/datasets/infrastructures-de-recharge-pour-vehicules-electriques-donnees-ouvertes):
  qualicharge-irve-statique.csv   id_pdc_itinerance -> id_station_itinerance, puissance_nominale
  qualicharge-irve-ocpi-tarifs.csv  OCPI Tariff objects (ad hoc prices only) and the points they apply to

Usage: python3 -I tools/volt/charge_tariffs.py statique.csv tarifs.csv \
         android/app/src/main/assets/volt/charge_tariffs.tsv.gz android/app/src/main/assets/volt/charge_points.tsv.gz

The second output maps each charge point (id_pdc_itinerance) to its station, so the app can read QualiCharge's
dynamic file (keyed by point) against the IRVE pack (keyed by station).

One row per station (id_station_itinerance), the tariff of its most powerful point, prices VAT included:
  station_id  flat_eur  per_min_eur  per_min_after_min  bands  partial
bands = "start-end:eur_per_kwh" in minutes of the day, ";"-separated. A station is left out (price unknown) when
its tariff cannot be read without guessing: no ENERGY price, another currency, or restrictions other than time of
day, all days of the week, power, and a duration window for time-based fees. Time fees limited to some hours are
left out and the row is marked partial (column 6 = 1), so the app can say the price may add occupancy fees. Congestion fees (only at high battery level
on busy stations) are not modelled; the report lists the stations that have one.

Rows starting with "=" give the usual price of an operator (first five characters of a station id), indicative:
  =operator  max_kw  eur_per_kwh  source
They come from operator_prices.tsv (the operators' own price pages) or from the median of the operator's published
tariffs, by power, when at least MIN_STATIONS are published and half of them are within MAX_SPREAD of each other.
"""

import collections
import csv
import datetime as dt
import gzip
import json
import os
import statistics
import sys

csv.field_size_limit(10**9)
DEFAULT_VAT = 20.0
DAY = 24 * 60
ALL_DAYS = {"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"}
TIME_TYPES = {"TIME", "PARKING_TIME"}


OPERATOR = 5
MIN_STATIONS = 5
MAX_SPREAD = 0.10
# AC, fast, very fast: upper power of each class.
CLASSES = (43, 149.9, 10000)
PAGES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "operator_prices.tsv")


def usual_prices(best):
    """{(operator, max_kw): (price, source)} from [best], {station: (kw, tariff)}; the dearest hour of each station."""
    found = collections.defaultdict(list)
    for station, (kw, tariff) in best.items():
        top = next(c for c in CLASSES if kw <= c)
        found[station[:OPERATOR], top].append(max(p for _, _, p in tariff[3]))
    usual = {}
    for key, prices in found.items():
        if len(prices) >= MIN_STATIONS:
            low, median, high = statistics.quantiles(prices, n=4, method="inclusive")
            if high - low <= MAX_SPREAD + 1e-9:
                usual[key] = (round(median, 2), f"mediane {len(prices)} stations")
    return usual


def page_prices():
    with open(PAGES, encoding="utf-8") as f:
        rows = [line.rstrip("\n").split("\t") for line in f if line.strip() and not line.startswith("#")]
    return {(r[0], float(r[1])): (float(r[2]), f"page du {r[3]}") for r in rows}


def minutes(hhmm):
    h, m = hhmm.split(":")[:2]
    return int(h) * 60 + int(m)


def with_vat(c):
    return c["price"] * (1 + (c.get("vat", DEFAULT_VAT) if c.get("vat") is not None else DEFAULT_VAT) / 100)


def readable(t, kw):
    """(flat, per_min, after_min, bands, partial) for a point of [kw] nominal power, or None when it needs a guess.

    Power restrictions are resolved with the point's nominal power (OCPI: min inclusive, max exclusive). Time fees
    limited to some hours (mostly night parking) are left out and the tariff is marked partial.
    """
    if t.get("currency", "EUR") != "EUR":
        return None
    flat, per_min, after, bands, partial = 0.0, 0.0, 0.0, [], False
    for e in t.get("elements", []):
        r = dict(e.get("restrictions") or {})
        comps = e.get("price_components", [])
        types = {c["type"] for c in comps}
        if types == {"CONGESTION_TIME"}:
            continue
        lo, hi = r.pop("min_power", None), r.pop("max_power", None)
        if (lo is not None and kw < lo) or (hi is not None and kw >= hi):
            continue
        days = r.pop("day_of_week", None)
        if days is not None and set(days) != ALL_DAYS:
            return None
        start, end = r.pop("start_time", None), r.pop("end_time", None)
        min_dur = r.pop("min_duration", None)
        if types <= TIME_TYPES:
            r.pop("max_duration", None)
        if r:
            return None
        for c in comps:
            if c["type"] == "ENERGY":
                if min_dur:
                    return None
                a = minutes(start) if start else 0
                b = minutes(end) if end else DAY
                if b <= a:
                    b += DAY
                bands.append((a, b, round(with_vat(c), 4)))
            elif c["type"] == "FLAT":
                flat += with_vat(c)
            elif c["type"] in TIME_TYPES:
                if start or end:
                    partial = partial or c["price"] > 0
                    continue
                # OCPI time prices are per hour.
                rate = with_vat(c) / 60
                if rate > 0 and (per_min == 0 or (min_dur or 0) / 60 < after):
                    per_min, after = rate, (min_dur or 0) / 60
    if not bands:
        return None
    return round(flat, 2), round(per_min, 4), round(after, 1), bands, partial


def main(statique, tarifs, out, points_out=None):
    now = dt.datetime.now(dt.timezone.utc)
    station_of, power = {}, {}
    with open(statique, encoding="utf-8") as f:
        for r in csv.DictReader(f):
            p = r["id_pdc_itinerance"].strip()
            if p:
                station_of[p] = r["id_station_itinerance"].strip()
                try:
                    power[p] = float(r["puissance_nominale"] or 0)
                except ValueError:
                    power[p] = 0.0
    # Per point, the tariff in force: the latest start not in the future.
    current = {}
    seen = unreadable = congestion = 0
    with open(tarifs, encoding="utf-8") as f:
        for r in csv.DictReader(f):
            if r["end"] and dt.datetime.fromisoformat(r["end"]) <= now:
                continue
            start = dt.datetime.fromisoformat(r["start"]) if r["start"] else dt.datetime.min.replace(tzinfo=now.tzinfo)
            if start > now:
                continue
            seen += 1
            t = json.loads(r["raw"])
            if any(c["type"] == "CONGESTION_TIME" for e in t.get("elements", []) for c in e["price_components"]):
                congestion += 1
            unread = False
            for p in json.loads(r["id_pdc_itinerance"] or "[]"):
                if p not in current or start >= current[p][0]:
                    tariff = readable(t, power.get(p, 0.0))
                    unread = unread or tariff is None
                    current[p] = (start, tariff)
            unreadable += unread
    best = {}
    for p, (_, tariff) in current.items():
        s = station_of.get(p)
        if tariff is not None and s and (s not in best or power.get(p, 0) > best[s][0]):
            best[s] = (power.get(p, 0), tariff)
    with gzip.open(out, "wt", encoding="utf-8", newline="\n") as o:
        o.write("# Tarifs de recharge à l'acte, QualiCharge (DGEC), Licence Ouverte 2.0\n")
        o.write(f"# Généré le {now:%Y-%m-%d}\n")
        usual = usual_prices(best)
        pages = page_prices()
        published = {operator for operator, _ in usual}
        usual.update({k: v for k, v in pages.items() if k[0] not in published})
        for (operator, top), (price, source) in sorted(usual.items()):
            o.write(f"={operator}\t{top:g}\t{price:g}\t{source}\n")
        for s in sorted(best):
            flat, per_min, after, bands, partial = best[s][1]
            text = ";".join(f"{a}-{b}:{p:g}" for a, b, p in bands)
            o.write(f"{s}\t{flat:g}\t{per_min:g}\t{after:g}\t{text}\t{int(partial)}\n")
    if points_out:
        with gzip.open(points_out, "wt", encoding="utf-8", newline="\n") as o:
            o.write("# Points de recharge -> stations, QualiCharge (DGEC), Licence Ouverte 2.0\n")
            o.write(f"# Généré le {now:%Y-%m-%d}\n")
            for p in sorted(station_of):
                o.write(f"{p}\t{station_of[p]}\n")
    print(f"tariffs {seen}, unreadable {unreadable}, with congestion fee {congestion}, stations priced {len(best)}, "
          f"operator prices {len(usual)}")


if __name__ == "__main__":
    main(*sys.argv[1:5])
