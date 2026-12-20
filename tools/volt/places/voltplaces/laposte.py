"""La Poste opening hours (ODbL 1.0, data.laposte.fr): weekly hours derived from the day-by-day calendar of the
next 3 months, kept only in the separate ODbL layer (places-osm-FR-xx), never in the core.

Rule (nothing is guessed): for each weekday, the value seen on most of its calendar dates becomes the regular
value, only if it holds on at least MIN_SHARE of them and on at least MIN_DAYS dates; otherwise the point gets no
weekly hours. Dates that differ from the regular week are kept as exceptions; the hours expire at the last date
of the calendar (`hours_valid_until`). Sources:
  * calendar  https://data.laposte.fr/data-fair/api/v1/datasets/laposte-ouvertur/raw   (ODbL, daily)
  * points    https://data.laposte.fr/data-fair/api/v1/datasets/laposte-poincont2/lines (Licence Ouverte; positions)
"""
from __future__ import annotations

import csv
import json
import re
from collections import Counter, defaultdict
from datetime import date

from . import hours as hours_mod

MIN_SHARE = 0.6
MIN_DAYS = 3
DAYS = ["Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"]
SPAN = re.compile(r"^\d{2}:\d{2}-\d{2}:\d{2}$")
LICENSE = "odbl-1.0"
ATTRIBUTION = "Horaires : La Poste, ODbL (data.laposte.fr)"
_KIND = {"Bureau de Poste": "bureau", "Agence postale communale": "agence", "Agence postale intercommunale": "agence",
         "Relais poste": "relais", "Point partenaire": "partenaire"}


def _day_value(spans: list[str]) -> str | None:
    """'off', 'HH:MM-HH:MM,…', or None when the row is not readable."""
    vals = [s.strip() for s in spans if s and s.strip()]
    if not vals or vals == ["FERME"]:
        return "off"
    if not all(SPAN.match(v) for v in vals):
        return None
    return ",".join(sorted(vals))


def weekly(calendar: dict[date, str | None], today: date) -> tuple[str | None, list[dict], str | None]:
    """(opening_hours, exceptions [{date, hours}], valid_until) from {date: day value}."""
    days = {d: v for d, v in calendar.items() if d >= today}
    if not days:
        return None, [], None
    by_wd = defaultdict(list)
    for d, v in days.items():
        by_wd[d.weekday()].append(v)
    regular = {}
    for wd in range(7):
        vals = by_wd.get(wd, [])
        if len(vals) < MIN_DAYS:
            return None, [], None
        v, n = Counter(vals).most_common(1)[0]
        if v is None or n / len(vals) < MIN_SHARE:
            return None, [], None
        regular[wd] = v
    rules, i = [], 0
    while i < 7:
        j = i
        while j + 1 < 7 and regular[j + 1] == regular[i]:
            j += 1
        rules.append(f"{DAYS[i] if i == j else DAYS[i] + '-' + DAYS[j]} {regular[i]}")
        i = j + 1
    oh = "; ".join(rules)
    if all(v == "off" for v in regular.values()):
        return None, [], None
    try:
        hours_mod.parse(oh)
    except hours_mod.Unsupported:
        return None, [], None
    exc = [{"date": d.isoformat(), "hours": v} for d, v in sorted(days.items()) if v is not None and v != regular[d.weekday()]]
    return oh, exc, max(days).isoformat()


def load(points_json: str, calendar_csv: str, deps: list[str], today: date) -> tuple[list[dict], dict]:
    """Observations (src 'laposte') for the points of `deps` with derived hours."""
    pts = {r["identifiant_a"]: r for r in json.load(open(points_json, encoding="utf-8"))
           if str(r.get("code_insee") or r.get("code_postal") or "")[:2] in deps and r.get("latitude")}
    cal = defaultdict(dict)
    with open(calendar_csv, encoding="latin-1", newline="") as f:
        rd = csv.reader(f, delimiter=";")
        next(rd)
        for r in rd:
            if r[0] not in pts:
                continue
            dd, mm, yy = r[3].split("/")
            cal[r[0]][date(int(yy), int(mm), int(dd))] = _day_value(r[4:11])
    stats = Counter(points=len(pts))
    out = []
    for pid, p in pts.items():
        oh, exc, until = weekly(cal.get(pid, {}), today)
        stats["with_hours" if oh else "no_regular_week"] += 1
        kind = _KIND.get(p.get("caracteristique_du_site"), "autre")
        attrs = {"postal_point": kind}
        if oh:
            attrs.update(opening_hours=oh, hours_exceptions=exc, hours_valid_until=until,
                         hours_source="La Poste " + today.isoformat())
        town = re.sub(r"\s+(BP|AP|RP|API)$", "", p["libelle_du_site"].strip()).title()
        out.append(dict(src="laposte", src_id=f"laposte:{pid}", license=LICENSE,
                        name=("La Poste " if kind in ("bureau", "agence") else "Relais Poste ") + town,
                        brand="la poste", cat="services.post_office", lat=float(p["latitude"]),
                        lon=float(p["longitude"]), street=p.get("adresse"), postcode=p.get("code_postal"),
                        city=p.get("localite"), citycode=p.get("code_insee"), kind=kind, attrs=json.dumps(attrs)))
    return out, dict(stats)
