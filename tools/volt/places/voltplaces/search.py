"""Reference search engine over places packs (core + optional places-osm layer).

The native engine (libs/search/volt) is the one that runs on the phone; this module is the reference for the
ranking rules, the benchmarks and the complementary server API. Same folding, same synonyms, same tables.

Ranking = text match (names, brand, typos) x distance decay x confidence, with hard filters from the query
intent (category, brand, open at a time, required facilities, along a route within N km / M minutes of detour).
Results never hide uncertainty: unknown hours stay unknown and are ranked after known-open places.
"""
from __future__ import annotations

import datetime as dt
import glob
import json
import math
import os
import sqlite3
import time
from dataclasses import dataclass, field

from . import hours as hours_mod
from .match import dist_m
from .nlq import Intent, parse
from .text import fold, jaro_winkler

HALF_SCORE_KM = 25.0
ROUTE_CORRIDOR_KM = 3.0
SPEED_DETOUR_KMH = 40.0   # detour estimate when no router is given: 2 x offset x 1.3 at this speed


def _one_edit(a: str, b: str) -> bool:
    """True when a and b differ by one insertion, deletion, substitution or swap of two neighbours."""
    if a == b or abs(len(a) - len(b)) > 1:
        return False
    if len(a) == len(b):
        diff = [i for i in range(len(a)) if a[i] != b[i]]
        return len(diff) == 1 or (len(diff) == 2 and diff[1] == diff[0] + 1 and a[diff[0]] == b[diff[1]]
                                  and a[diff[1]] == b[diff[0]])
    if len(a) > len(b):
        a, b = b, a
    i = 0
    while i < len(a) and a[i] == b[i]:
        i += 1
    return a[i:] == b[i + 1:]


@dataclass
class Result:
    sid: str
    name: str
    cat: str
    label: str
    lat: float
    lon: float
    address: str | None
    city: str | None
    sources: str
    flags: int
    status: str | None
    conf: float | None
    score: float = 0.0
    text_score: float = 0.0
    distance_m: float | None = None
    route_km: float | None = None        # position along the route
    detour_min: float | None = None
    detour_estimated: bool = True
    open_state: bool | None = None       # at the asked time; None = unknown
    hours: str | None = None
    access: list = field(default_factory=list)
    pack: str = ""
    brand: str | None = None


class _Pack:
    def __init__(self, path):
        self.path = path
        self.db = sqlite3.connect(f"file:{path}?mode=ro", uri=True, check_same_thread=False)
        self.meta = {k: json.loads(v) for k, v in self.db.execute("SELECT key, value FROM meta")}
        if self.meta.get("schema") not in (1, 2):
            raise ValueError(f"unsupported schema in {path}")
        self.kind = self.meta.get("kind", "places")
        self.zone = self.meta.get("region")
        self.synonyms = dict(self.db.execute("SELECT variant, canonical FROM synonym"))
        self.has_access = bool(self.db.execute(
            "SELECT 1 FROM sqlite_master WHERE name = 'access'").fetchone())


class Engine:
    def __init__(self, paths: list[str], national_index: str | None = None):
        self.packs = [_Pack(p) for p in paths]
        self.core = [p for p in self.packs if p.kind == "places"]
        self.osm = [p for p in self.packs if p.kind == "places-osm"]
        self.synonyms = {}
        for p in self.packs:
            self.synonyms.update(p.synonyms)
        self.communes = {}  # folded name -> (lat, lon, population), largest first
        self.commune_names = {}  # folded name -> name as written (installed packs)
        self.last_suggestion = None
        for p in self.core:
            try:
                for f, nm, la, lo, pop in p.db.execute("SELECT folded, name, lat, lon, population FROM commune"):
                    if f not in self.communes or (pop or 0) > (self.communes[f][2] or 0):
                        self.communes[f] = (la, lo, pop)
                        self.commune_names[f] = nm
            except sqlite3.OperationalError:
                pass
        self.local_communes = set(self.communes)  # communes of the installed packs
        if national_index:
            # Every French commune, not only those of the installed packs: a real commune that looks like a typo of
            # a bigger town ("hordain" / Houdain, "clais" / Calais) is never corrected, and a commune without an
            # installed pack becomes the pivot (results there or nothing, never the look-alike town).
            db = sqlite3.connect(f"file:{national_index}?mode=ro", uri=True)
            for f, la, lo, pop in db.execute("""SELECT n.folded, a.lat, a.lon, a.population FROM area_name n
                                                JOIN area a ON a.code = n.code WHERE a.level = 'commune'"""):
                if f not in self.communes:
                    self.communes[f] = (la, lo, pop)
            db.close()

    def _split_city(self, text: str, whole: bool = False) -> tuple[str, tuple | None, str | None]:
        """'lidl hesdin' -> ('lidl', commune centre, 'hesdin'). Trailing then leading words, longest first.
        whole: the brand or category was already taken out of the query, so the rest may be only the town."""
        w = text.split()
        for n in (4, 3, 2, 1):
            if len(w) > n or (whole and len(w) == n):
                tail = " ".join(w[-n:])
                if tail in self.local_communes:
                    return " ".join(w[:-n]), self.communes[tail][:2], tail
                head = " ".join(w[:n])
                if head in self.local_communes:
                    return " ".join(w[n:]), self.communes[head][:2], head
        # A commune known only from the national index counts at the end of the query, never at its start: the
        # first words are the shop's name far more often ("marie blachere ..." is not the town of Marie, 06).
        for n in (4, 3, 2, 1):
            if len(w) > n or (whole and len(w) == n):
                tail = " ".join(w[-n:])
                if tail in self.communes:
                    return " ".join(w[:-n]), self.communes[tail][:2], tail
        # One typo in a town name ("leclerc abeville"): last or first word, 6+ letters, towns of 2 000+ people,
        # and only when a single town is one edit away (or a single one among the installed packs). A word that is
        # itself a commune is never corrected.
        if len(w) > 1 or whole:
            for word, rest in ((w[-1], w[:-1]), (w[0], w[1:])):
                if len(word) >= 6 and word not in self.communes:
                    hits = [c for c in self._big_towns.get(len(word), []) + self._big_towns.get(len(word) - 1, [])
                            + self._big_towns.get(len(word) + 1, []) if _one_edit(word, c)]
                    if len(hits) == 1:
                        return " ".join(rest), self.communes[hits[0]][:2], hits[0]
        return text, None, None

    def _alternative(self, typed: str | None, raw: str) -> dict | None:
        """A real commune typed by the user that is also one letter away from a single installed town of 2 000+
        people ("calas" / Calais): the search keeps the typed commune; this is only offered to the user as an
        explicit alternative, never substituted. None when the typed word is not a commune as typed."""
        f = fold(typed or "")
        words = fold(raw).split()
        if not f or " " in f or f not in self.communes or f not in words or len(f) < 5:
            return None
        hits = [c for n in (len(f) - 1, len(f), len(f) + 1) for c in self._big_towns.get(n, [])
                if c != f and _one_edit(f, c)]
        if len(hits) != 1:
            return None
        i = len(words) - 1 - words[::-1].index(f)
        query = " ".join(words[:i] + [hits[0]] + words[i + 1:])
        return {"kind": "commune", "typed": typed, "proposed": self.commune_names.get(hits[0], hits[0]),
                "query": query}

    @property
    def _big_towns(self) -> dict:
        if not hasattr(self, "_big_towns_cache"):
            by_len = {}
            # Installed communes only: a typo is corrected towards the user's data, never towards a far town
            # ("maison" is not Manson, 63); the national index only stops real communes from being corrected.
            for f in self.local_communes:
                pop = self.communes[f][2]
                if (pop or 0) >= 2000 and " " not in f:
                    by_len.setdefault(len(f), []).append(f)
            self._big_towns_cache = by_len
        return self._big_towns_cache

    @classmethod
    def from_dir(cls, d: str) -> "Engine":
        return cls(sorted(glob.glob(os.path.join(d, "places-*.sqlite"))))

    # ---------------------------------------------------------------------------------------------- retrieval
    def _fts_ids(self, pack, text: str, limit: int) -> set:
        toks = text.split()
        if not toks:
            return set()
        variants = {text}
        if text in self.synonyms:
            variants.add(self.synonyms[text])
        for t in toks:
            if t in self.synonyms:
                variants.add(text.replace(t, self.synonyms[t]))
        ids = set()
        for v in variants:
            vt = v.split()
            expr = " ".join(f'"{t}"' for t in vt[:-1]) + (f' "{vt[-1]}"*' if len(vt[-1]) >= 2 else f' "{vt[-1]}"')
            try:
                ids |= {r[0] for r in pack.db.execute(
                    "SELECT rowid FROM fts WHERE fts MATCH ? ORDER BY rank LIMIT ?", (f"{{names city}} : {expr}", limit))}
                # names only, any order, OR of tokens: tolerant when the city is not in the names
                ids |= {r[0] for r in pack.db.execute(
                    "SELECT rowid FROM fts WHERE fts MATCH ? ORDER BY rank LIMIT ?",
                    ("names : (" + " OR ".join(f'"{t}"*' for t in vt if len(t) >= 2) + ")", limit))}
            except sqlite3.OperationalError:
                pass
        # typos: trigram index, each token of 4+ letters
        if len(ids) < 10:
            tri = [t for t in toks if len(t) >= 4]
            for t in tri:
                grams = [t[i:i + 3] for i in range(len(t) - 2)]
                expr = " OR ".join(f'"{g}"' for g in grams)
                try:
                    ids |= {r[0] for r in pack.db.execute(
                        "SELECT rowid FROM tri WHERE tri MATCH ? ORDER BY rank LIMIT ?", (expr, limit))}
                except sqlite3.OperationalError:
                    pass
        return ids

    def _bbox_ids(self, pack, cats, lat, lon, radius_km, limit=4000) -> set:
        dlat = radius_km / 111.0
        dlon = radius_km / (111.0 * max(0.2, math.cos(math.radians(lat))))
        q = "SELECT g.id FROM geo g JOIN place p ON p.id = g.id WHERE g.minlat >= ? AND g.maxlat <= ? AND g.minlon >= ? AND g.maxlon <= ?"
        args = [lat - dlat, lat + dlat, lon - dlon, lon + dlon]
        if cats:
            q += f" AND p.cat IN ({','.join('?' * len(cats))})"
            args += cats
        return {r[0] for r in pack.db.execute(q + " LIMIT ?", (*args, limit))}

    def _route_ids(self, pack, cats, brand, route, upto_km) -> set:
        ids = set()
        acc = 0.0
        step = []
        for i in range(len(route) - 1):
            acc += dist_m(*route[i], *route[i + 1]) / 1000
            step.append(route[i])
            if upto_km is not None and acc > upto_km:
                break
        step.append(route[min(len(route) - 1, len(step))])
        # sample every ~5 km to keep the R-tree queries small
        samples, last = [], None
        for p in step:
            if last is None or dist_m(*last, *p) > 5000:
                samples.append(p)
                last = p
        samples.append(step[-1])
        for la, lo in samples:
            ids |= self._bbox_ids(pack, cats, la, lo, ROUTE_CORRIDOR_KM + 3.0, limit=2000)
        if brand:
            ids = {i for i in ids if pack.db.execute("SELECT brand FROM place WHERE id = ?", (i,)).fetchone()[0] == brand}
        return ids

    # ---------------------------------------------------------------------------------------------- scoring
    @staticmethod
    def _text_score(qtoks: list[str], names: list[str]) -> float:
        best = 0.0
        for n in names:
            nt = fold(n).split()
            if not nt:
                continue
            got = 0.0
            for i, q in enumerate(qtoks):
                last = i == len(qtoks) - 1
                s = 0.0
                for t in nt:
                    if t == q:
                        s = 1.0
                        break
                    if last and len(q) >= 2 and t.startswith(q):
                        s = max(s, 0.9)
                    elif len(q) >= 4:
                        jw = jaro_winkler(q, t)
                        if jw >= 0.88:
                            s = max(s, jw * 0.9)
                got += s
            cov = got / len(qtoks)
            extra = max(0, len(nt) - len(qtoks)) * 0.03
            best = max(best, cov - extra)
        return max(0.0, best)

    def search(self, q: str, lat: float | None = None, lon: float | None = None, limit: int = 20,
               now: dt.datetime | None = None, route: list | None = None, arrival: dt.datetime | None = None,
               detour_fn=None, intent: Intent | None = None) -> list[Result]:
        """q: user text. lat/lon: pivot (position or map centre). route: [(lat, lon), ...] from the current
        position. arrival: ETA at destination (for "ouvert à mon arrivée"). detour_fn(lat, lon) -> minutes, from
        the router; without it detours are estimated from the straight offset and flagged as estimates."""
        it = intent or parse(q)
        now = now or dt.datetime.now()
        open_at = None
        if it.open_now:
            open_at = now
        if it.open_at:
            h, m = map(int, it.open_at.split(":"))
            open_at = now.replace(hour=h, minute=m, second=0, microsecond=0)
        if it.open_at_arrival:
            open_at = arrival or now
        text = it.text
        brand_text = it.brand
        pivot = (lat, lon) if lat is not None else None
        city_pivot = None
        name_only_split = None
        unsplit = None
        explicit_far = None
        if it.city and fold(it.city) in self.local_communes:
            city_pivot = self.communes[fold(it.city)][:2]
        elif it.raw:
            if it.city and fold(it.city) in self.communes:
                explicit_far = it.city  # "à hordain": a commune known only from the national index
            unsplit = (text, brand_text, it.brand, it.categories, it.text_is_category)
            # Town split on the words as typed ("aire de jeux dourges", "jardin public fouquieres les lens"): the
            # stop words belong to both category phrases and town names. The rest is read again on its own.
            rest, cp, cname = self._split_city(it.raw, whole=True)
            if cp and rest:
                sub = parse(rest)
                if sub.text or sub.brand or sub.categories:
                    if not (sub.brand or sub.categories or brand_text or it.categories):
                        # A pure name may end with a town name ("agence de l etoile"): also try it unsplit.
                        name_only_split = (text, pivot)
                    text, city_pivot, it.city = sub.text, cp, cname
                    it.brand = brand_text = sub.brand or brand_text
                    it.categories = sub.categories or it.categories
                    it.text_is_category = sub.text_is_category
        town_words = far_town = None
        self.last_suggestion = self._alternative(explicit_far or it.city, it.raw or q)
        if explicit_far and not city_pivot:
            self.last_pivot = (self.communes[fold(explicit_far)][:2], "hors_donnees", explicit_far)
            return []
        if city_pivot and it.city and fold(it.city) not in self.local_communes:
            # A commune of the national index whose pack is not installed ("leroy merlin clais", Clais 76): nothing
            # installed is in that town, and the nearby stores would answer another question; the application
            # offers that department's download. The words may also end a local name ("pharmacie royer"): the
            # query is read unsplit.
            self.last_pivot, far_town = (city_pivot, "hors_donnees", it.city), it.city
            if unsplit is None:  # town given explicitly ("à hordain")
                return []
            # Filter only a brand query ("subway calas" must not answer with the Subway of Amiens); a category or a
            # name read unsplit keeps its usual results ("pharmacie de l hotel de ville", Ville 60).
            town_words = fold(it.city).split() if brand_text else None
            text, brand_text, it.brand, it.categories, it.text_is_category = unsplit
            city_pivot, name_only_split, it.city = None, None, None
        if city_pivot:
            pivot = city_pivot
        if it.near_destination and route:
            pivot = route[-1]
        self.last_pivot = (pivot, "commune" if city_pivot else ("utilisateur" if pivot else None), it.city)
        if far_town:
            self.last_pivot = (pivot, "hors_donnees", far_town)
        cands = []
        radius = it.within_km or (8.0 if city_pivot else 15.0)
        for _ in range(2):  # a category in a small town: widen once if nothing is that close
            self._gather(it, text, brand_text, city_pivot, pivot, route, radius, cands)
            if cands or it.within_km or not it.categories:
                break
            radius = 40.0
        keep = limit * 5 if town_words else limit  # filtered on the town words below
        res = self._rank(q, it, text, pivot, city_pivot, cands, route, open_at, detour_fn, keep)
        if name_only_split:
            text0, pivot0 = name_only_split
            it.city, cands0 = None, []
            self._gather(it, text0, None, None, pivot0, route, radius, cands0)
            best = {r.sid: r for r in res}
            for r in self._rank(q, it, text0, pivot0, None, cands0, route, open_at, detour_fn, limit):
                if r.sid not in best or best[r.sid].score < r.score:
                    best[r.sid] = r
            res = sorted(best.values(), key=lambda r: (-r.score, r.distance_m or 0, r.sid))[:limit]
        if town_words:
            res = [r for r in res if all(w in fold(r.name).split() for w in town_words)][:limit]
        return res

    def _gather(self, it, text, brand_text, city_pivot, pivot, route, radius, cands):
        for pack in self.core + self.osm:
            ids = set()
            cats = it.categories if (it.text_is_category or not text) else []
            if it.along_route and route:
                ids = self._route_ids(pack, it.categories if (cats or not text) else [], it.brand, route, it.within_km)
            elif text and not it.text_is_category:
                ids = self._fts_ids(pack, text if not brand_text else f"{brand_text} {text}", 400)
                if it.city:
                    ids |= self._fts_ids(pack, f"{text} {it.city}", 200)
            elif brand_text:
                ids = self._fts_ids(pack, brand_text, 400)
                if city_pivot:
                    ids |= {i for i in self._bbox_ids(pack, [], *city_pivot, 8.0)
                            if pack.db.execute("SELECT brand FROM place WHERE id = ?", (i,)).fetchone()[0] == brand_text}
            elif cats and pivot:
                ids = self._bbox_ids(pack, cats, *pivot, radius)
            elif cats:
                ids = {r[0] for r in pack.db.execute(
                    f"SELECT id FROM place WHERE cat IN ({','.join('?' * len(cats))}) LIMIT 500", cats)}
            if brand_text and text and not it.along_route:
                ids |= self._fts_ids(pack, brand_text, 400)
            if not ids:
                continue
            rows = pack.db.execute(
                f"""SELECT p.id, p.sid, p.name, p.cat, p.label, p.lat, p.lon, p.address, p.city, p.sources, p.flags,
                           p.status, p.conf, p.brand, p.hours,
                           (SELECT group_concat(n.name, char(31)) FROM name n WHERE n.place = p.id)
                    FROM place p WHERE p.id IN ({','.join(map(str, ids))})""").fetchall()
            for r in rows:
                cands.append((pack, r))

    def _rank(self, q, it, text, pivot, city_pivot, cands, route, open_at, detour_fn, limit):
        out = {}
        qtoks = (text or "").split()
        city_f = None
        for pack, (pid, sid, name, cat, label, plat, plon, addr, city, srcs, flags, status, conf, brand, hrs,
                   names) in cands:
            if it.brand and brand != it.brand and not (fold(name).startswith(it.brand)):
                continue
            if it.categories and (it.text_is_category or not text or it.along_route) and cat not in it.categories:
                continue
            res = Result(sid, name, cat, label, plat, plon, addr, city, srcs or "", flags or 0, status, conf,
                         pack=os.path.basename(pack.path), brand=brand, hours=hrs)
            nm = (names or name).split("\x1f")
            if qtoks and not it.text_is_category:
                res.text_score = self._text_score(qtoks if not city_f else qtoks, nm + ([f"{n} {city}" for n in nm]
                                                                                       if city else []))
                if res.text_score < 0.5:
                    continue
            else:
                res.text_score = 1.0
            score = res.text_score
            if pivot:
                res.distance_m = dist_m(pivot[0], pivot[1], plat, plon)
                half = 4.0 if city_pivot else HALF_SCORE_KM  # "lidl hesdin": the town decides, not the user
                score *= 1.0 / (1.0 + (res.distance_m / 1000.0) / half)
            if route and it.along_route:
                km, off = _along(route, plat, plon)
                if off > ROUTE_CORRIDOR_KM * 1000 or (it.within_km is not None and km > it.within_km):
                    continue
                res.route_km = round(km, 1)
                if detour_fn:
                    res.detour_min, res.detour_estimated = detour_fn(plat, plon), False
                else:
                    res.detour_min = round(2 * off / 1000 * 1.3 / SPEED_DETOUR_KMH * 60, 1)
                if it.max_detour_min is not None and res.detour_min > it.max_detour_min:
                    continue
                score = res.text_score / (1.0 + res.detour_min / 10.0) / (1.0 + km / 200.0)
            if open_at is not None:
                hv = hrs or self._osm_attr(sid, "opening_hours")
                res.hours = hv
                res.open_state = hours_mod.is_open(hv, open_at)
                if res.open_state is False:
                    continue
                if res.open_state is None:
                    score *= 0.6
            for req in it.requires:
                if not self._has(pack, pid, sid, req):
                    score = -1
                    break
            if score < 0:
                continue
            if it.near_charger:
                d = self._charger_dist(pack, pid)
                if d is None or d > 400:
                    continue
                score *= 1.0 / (1.0 + d / 300.0)
            conf_f = 0.85 + 0.15 * (conf if conf is not None else 0.6)
            if res.flags & 16:
                conf_f *= 0.7
            if status == "moved":  # the successor is another result; keep the old address findable only
                conf_f *= 0.3
            if res.flags & 64:
                conf_f *= 0.8
            res.score = round(score * conf_f, 4)
            if self.osm and pack.kind == "places":
                res.access = self._access(sid)
            if sid not in out or out[sid].score < res.score:
                out[sid] = res
        return sorted(out.values(), key=lambda r: (-r.score, r.distance_m or 0, r.sid))[:limit]

    # ---------------------------------------------------------------------------------------------- facts
    def _osm_attr(self, sid, key):
        for p in self.osm:
            r = p.db.execute("SELECT value FROM attr WHERE sid = ? AND key = ?", (sid, key)).fetchone()
            if r:
                return r[0]
        return None

    def _attrs(self, sid) -> dict:
        out = {}
        for p in self.core + self.osm:
            for k, v, s in p.db.execute("SELECT key, value, src FROM attr WHERE sid = ?", (sid,)):
                out.setdefault(k, (v, s))
        return out

    def _has(self, pack, pid, sid, req) -> bool:
        a = self._attrs(sid)
        if req == "parking":
            return bool(self._access(sid)) and any(c["kind"].startswith("parking") for c in self._access(sid))
        if req == "ev_charging":
            return "ev_charging_nearby" in a or ("services" in a and "ev_charging" in a["services"][0])
        if req == "toilets":
            return a.get("toilets", ("",))[0] in ("yes", "customers") or "toilets" in a.get("services", ("",))[0]
        if req == "wheelchair":
            return a.get("wheelchair", ("",))[0] == "yes"
        if req == "drive_through":
            return a.get("drive_through", ("",))[0] == "yes"
        if req == "changing_table":
            return a.get("changing_table", ("",))[0] == "yes" or "baby_changing" in a.get("services", ("",))[0]
        if req == "dog":
            return a.get("dog", ("",))[0] in ("yes", "leashed")
        return False

    def _charger_dist(self, pack, pid):
        if pack.kind != "places":
            return None
        r = pack.db.execute("SELECT min(dist_m) FROM charger_link WHERE place = ?", (pid,)).fetchone()
        return r[0] if r else None

    def _access(self, sid) -> list:
        out = []
        for p in self.osm:
            if p.has_access:
                out += [dict(kind=k, lat=la, lon=lo, conf=c, note=n) for k, la, lo, c, n in p.db.execute(
                    "SELECT kind, lat, lon, conf, note FROM access WHERE sid = ? ORDER BY conf DESC", (sid,))]
        return out


def _along(route, lat, lon) -> tuple[float, float]:
    """(km along the route of the closest point, offset in metres)."""
    best_off, best_km, acc = float("inf"), 0.0, 0.0
    k = math.cos(math.radians(lat))
    px, py = math.radians(lon) * k * 6371000, math.radians(lat) * 6371000
    for i in range(len(route) - 1):
        (la1, lo1), (la2, lo2) = route[i], route[i + 1]
        ax, ay = math.radians(lo1) * k * 6371000, math.radians(la1) * 6371000
        bx, by = math.radians(lo2) * k * 6371000, math.radians(la2) * 6371000
        dx, dy = bx - ax, by - ay
        L = dx * dx + dy * dy
        t = 0.0 if L == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / L))
        off = math.hypot(px - (ax + t * dx), py - (ay + t * dy))
        seg = math.sqrt(L)
        if off < best_off:
            best_off, best_km = off, (acc + t * seg) / 1000
        acc += seg
    return best_km, best_off


def main():
    import argparse
    ap = argparse.ArgumentParser(description="Search VoltNav Places packs")
    ap.add_argument("packs_dir")
    ap.add_argument("query")
    ap.add_argument("--at", help="lat,lon")
    ap.add_argument("--n", type=int, default=10)
    a = ap.parse_args()
    e = Engine.from_dir(a.packs_dir)
    lat, lon = map(float, a.at.split(",")) if a.at else (None, None)
    t = time.perf_counter()
    rs = e.search(a.query, lat, lon, limit=a.n)
    ms = (time.perf_counter() - t) * 1000
    print(parse(a.query))
    for r in rs:
        d = f"{r.distance_m / 1000:.1f} km" if r.distance_m is not None else ""
        print(f"{r.score:.3f}  {r.name} [{r.label}] {r.city or ''} {d}  {r.sid}  {r.sources}  acc={len(r.access)}")
    print(f"{ms:.1f} ms")


if __name__ == "__main__":
    main()
