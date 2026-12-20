"""Opening hours: a deliberately small, strict subset of the OSM opening_hours syntax.

Supported: "24/7"; rules "<days> <spans>" separated by ';' where days are Mo..Su, ranges (Mo-Fr), lists (Mo,We)
and PH (French public holidays); spans are HH:MM-HH:MM lists (past midnight allowed, 24:00 allowed) or "off" /
"closed". Anything else (months, weeks, sunrise, comments, "open end"...) makes the value unparseable: is_open()
then answers None (unknown), never a guess. Later rules override earlier ones for the days they name (OSM rule).
"""
from __future__ import annotations

import datetime as dt
import json
import re

DAYS = ["Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"]
_SPAN = re.compile(r"^(\d{1,2}):(\d{2})-(\d{1,2}):(\d{2})$")


class Unsupported(ValueError):
    pass


def _days(spec: str) -> set:
    out = set()
    for part in spec.split(","):
        part = part.strip()
        if part == "PH":
            out.add("PH")
        elif "-" in part:
            a, b = part.split("-", 1)
            if a not in DAYS or b not in DAYS:
                raise Unsupported(part)
            i, j = DAYS.index(a), DAYS.index(b)
            k = i
            while True:
                out.add(k)
                if k == j:
                    break
                k = (k + 1) % 7
        elif part in DAYS:
            out.add(DAYS.index(part))
        else:
            raise Unsupported(part)
    return out


def parse(value: str) -> dict:
    """{day index or 'PH': [(start_min, end_min), ...]} ; end may exceed 1440 (past midnight)."""
    v = (value or "").strip()
    if not v:
        raise Unsupported("empty")
    if v == "24/7":
        return {d: [(0, 1440)] for d in range(7)}
    table: dict = {}
    for rule in [r.strip() for r in v.split(";") if r.strip()]:
        m = re.match(r"^((?:Mo|Tu|We|Th|Fr|Sa|Su|PH)(?:\s*[-,]\s*(?:Mo|Tu|We|Th|Fr|Sa|Su|PH))*)\s+(.+)$", rule)
        if not m:
            raise Unsupported(rule)
        days = _days(m.group(1).replace(" ", ""))
        spec = m.group(2).strip()
        if spec in ("off", "closed"):
            spans = []
        else:
            spans = []
            for s in spec.split(","):
                sm = _SPAN.match(s.strip())
                if not sm:
                    raise Unsupported(s)
                h1, m1, h2, m2 = map(int, sm.groups())
                a, b = h1 * 60 + m1, h2 * 60 + m2
                if a > 1440 or b > 1440 or m1 > 59 or m2 > 59:
                    raise Unsupported(s)
                if b <= a:
                    b += 1440
                spans.append((a, b))
        for d in days:
            table[d] = spans
    return table


def easter(y: int) -> dt.date:
    a, b, c = y % 19, y // 100, y % 100
    d, e = b // 4, b % 4
    g = (8 * b + 13) // 25
    h = (19 * a + b - d - g + 15) % 30
    j, k = c // 4, c % 4
    m = (a + 11 * h) // 319
    r = (2 * e + 2 * j - k - h + m + 32) % 7
    n = (h - m + r + 90) // 25
    p = (h - m + r + n + 19) % 32
    return dt.date(y, n, p)


def french_holidays(y: int) -> set:
    e = easter(y)
    return {dt.date(y, 1, 1), e + dt.timedelta(days=1), dt.date(y, 5, 1), dt.date(y, 5, 8),
            e + dt.timedelta(days=39), e + dt.timedelta(days=50), dt.date(y, 7, 14), dt.date(y, 8, 15),
            dt.date(y, 11, 1), dt.date(y, 11, 11), dt.date(y, 12, 25)}


def is_open(value: str | None, when: dt.datetime) -> bool | None:
    """True/False when the value is understood, None when unknown or unsupported. `when` is local time."""
    if not value:
        return None
    try:
        t = parse(value)
    except Unsupported:
        return None
    minute = when.hour * 60 + when.minute
    for back, offset in ((0, 0), (1, 1440)):  # today, then yesterday's spans running past midnight
        day = when.date() - dt.timedelta(days=back)
        key = "PH" if ("PH" in t and day in french_holidays(day.year)) else day.weekday()
        for a, b in t.get(key, []):
            if a <= minute + offset < b:
                return True
    return False  # OSM semantics: a day no rule names is closed


def from_prix_carburants(raw: str | None) -> str | None:
    """Converts the 'horaires' JSON of the prix-carburants flow into the subset above, or None if absent/odd."""
    if not raw:
        return None
    try:
        h = json.loads(raw)
    except ValueError:
        return None
    jours = h.get("jour") or []
    if isinstance(jours, dict):
        jours = [jours]
    per_day = {}
    for j in jours:
        i = int(j.get("@id", 0)) - 1
        if not 0 <= i < 7:
            return None
        if j.get("@ferme") == "1":
            per_day[i] = "off"
            continue
        hs = j.get("horaire")
        if not hs:
            continue  # day listed without hours: unknown, not closed
        if isinstance(hs, dict):
            hs = [hs]
        spans = []
        for s in hs:
            a, b = (s.get("@ouverture") or "").replace(".", ":"), (s.get("@fermeture") or "").replace(".", ":")
            if not re.match(r"^\d{2}:\d{2}$", a) or not re.match(r"^\d{2}:\d{2}$", b):
                return None
            if a == b:
                continue
            spans.append(f"{a}-{'24:00' if b == '00:00' else b}")
        if spans:
            per_day[i] = ",".join(spans)
    if len(per_day) < 7:
        return None  # a day without information would read as "closed": unknown instead
    if len(per_day) == 7 and all(v in ("00:00-24:00", "00:00-23:59") for v in per_day.values()):
        return "24/7"
    rules, i = [], 0
    while i < 7:
        if i not in per_day:
            i += 1
            continue
        j = i
        while j + 1 < 7 and per_day.get(j + 1) == per_day[i]:
            j += 1
        days = DAYS[i] if i == j else f"{DAYS[i]}-{DAYS[j]}"
        rules.append(f"{days} {per_day[i]}")
        i = j + 1
    out = "; ".join(rules)
    try:
        parse(out)
    except Unsupported:
        return None
    return out
