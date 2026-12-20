"""Multi-source matching: groups observations of the same establishment.

Rules (see docs/volt/places/ARCHITECTURE.md §5):
  * candidates: records within MAX_DIST_M (SIRENE is geocoded at the address: larger radius)
  * score = name similarity, + same brand, + same phone, + same street number, - distance, - category clash
  * never merge two different brands, two different phone numbers at short distance, or two records whose names
    differ just because they share a building (a pharmacy and a bakery at the same address stay apart)
  * at most one SIRENE establishment and one fuel registry entry per group; Overture duplicates (same provider data
    seen twice) may merge with each other when names are near-identical and close
  * fuel registry entries have no name: they join the nearest fuel-category group within FUEL_DIST_M
Greedy union by decreasing score, so the best pairs win.
"""
from __future__ import annotations

import math
from collections import defaultdict

from .taxonomy import categories
from .text import core_tokens, fold, name_similarity, web_host

MAX_DIST_M = {"overture": 120.0, "sirene": 200.0, "fuel": 150.0, "annuaire": 150.0, "osm": 120.0}
FUEL_DIST_M = 150.0
THRESHOLD = 0.62
CHAIN_DIST_M = 500.0
FRANCHISE_DIST_M = 80.0
TWIN_DIST_M = 30.0
# Category groups that are often confused between sources (a bakery coded as a shop, a bar as a restaurant...).
COMPATIBLE = [{"food.restaurant", "food.fast_food", "food.cafe", "food.bar", "food.ice_cream"},
              {"food.bakery", "food.specialty", "food.cafe"},
              {"food.supermarket", "food.hypermarket", "food.convenience", "shop.discount", "food.greengrocer"},
              {"mobility.car_repair", "mobility.car_dealer", "shop.car_parts", "mobility.car_wash"},
              {"lodging.hotel", "lodging.guest_house", "lodging.camping", "lodging.caravan_site"},
              {"services.doctor", "services.hospital", "services.dentist"},
              {"shop.electronics", "shop.other", "shop.books", "shop.furniture", "shop.diy", "shop.garden"},
              {"shop.clothes", "shop.other", "shop.sports"},
              {"leisure.museum", "leisure.monument", "leisure.attraction", "leisure.tourism_info"},
              {"services.hairdresser", "services.beauty", "shop.beauty_shop"},
              {"mobility.fuel", "mobility.service_area", "mobility.car_wash", "food.convenience"}]


def dist_m(lat1, lon1, lat2, lon2) -> float:
    x = math.radians(lon2 - lon1) * math.cos(math.radians((lat1 + lat2) / 2))
    y = math.radians(lat2 - lat1)
    return 6371000.0 * math.hypot(x, y)


def cat_score(a: str | None, b: str | None) -> float:
    if not a or not b:
        return 0.0
    if a == b:
        return 0.1
    if any(a in g and b in g for g in COMPATIBLE):
        return 0.0
    cats = categories()
    if a in cats and b in cats and cats[a].group == cats[b].group:
        return -0.1
    return -0.35


def _number(street: str | None) -> str | None:
    if not street:
        return None
    t = fold(street).split()
    return t[0] if t and t[0][0].isdigit() else None


def pair_score(a: dict, b: dict) -> float | None:
    """Score of a and b being the same establishment, or None if they must never be merged."""
    d = dist_m(a["lat"], a["lon"], b["lat"], b["lon"])
    radius = max(MAX_DIST_M.get(a["src"], 120.0), MAX_DIST_M.get(b["src"], 120.0))
    if d > radius:
        return None
    if a.get("brand") and b.get("brand") and a["brand"] != b["brand"]:
        return None
    pa, pb = a.get("phone"), b.get("phone")
    if pa and pb and pa != pb and d < 30 and a["src"] == b["src"]:
        return None
    if not a.get("name") or not b.get("name"):
        return None
    sim = name_similarity(a["name"], b["name"])
    alt = max((name_similarity(x, y) for x in [a["name"], *(a.get("names_alt") or [])]
               for y in [b["name"], *(b.get("names_alt") or [])]), default=sim)
    sim = max(sim, alt - 0.03)
    s = sim
    if a.get("brand") and a.get("brand") == b.get("brand"):
        s = max(s, 0.8)
    if pa and pa == pb:
        s += 0.2
    ha, hb = web_host(a.get("website")), web_host(b.get("website"))
    if ha and ha == hb and not a.get("brand"):
        s += 0.1
    na, nb = _number(a.get("street")), _number(b.get("street"))
    if na and nb:
        s += 0.08 if na == nb else -0.05
    s += cat_score(a.get("cat"), b.get("cat"))
    s -= 0.25 * (d / radius) ** 2
    # Same building, different trades: shared words are only generic ones ("du centre", "de la gare").
    # The town name is not a shared trait either ("Agence d'Ailly-sur-Noye" vs "Mairie d'Ailly-sur-Noye").
    town = set(core_tokens(a.get("city") or "")) | set(core_tokens(b.get("city") or ""))
    ta, tb = set(core_tokens(a["name"])), set(core_tokens(b["name"]))
    if sim < 0.75 and not (ta & tb - town - {"centre", "gare", "place", "france", "picardie", "cote", "opale"}):
        return None
    if town and ta & tb and not (ta & tb - town) and cat_score(a.get("cat"), b.get("cat")) < 0:
        return None
    return s


class _DSU:
    def __init__(self, n):
        self.p = list(range(n))
        self.members = {i: [i] for i in range(n)}

    def find(self, x):
        while self.p[x] != x:
            self.p[x] = self.p[self.p[x]]
            x = self.p[x]
        return x

    def union(self, a, b):
        ra, rb = self.find(a), self.find(b)
        if ra == rb:
            return
        if len(self.members[ra]) < len(self.members[rb]):
            ra, rb = rb, ra
        self.p[rb] = ra
        self.members[ra] += self.members.pop(rb)


def _grid(records, cell_deg=0.002):
    g = defaultdict(list)
    for i, r in enumerate(records):
        g[(int(r["lat"] / cell_deg), int(r["lon"] / cell_deg))].append(i)
    return g


def _overture_pair_ok(a: dict, b: dict) -> bool:
    d = dist_m(a["lat"], a["lon"], b["lat"], b["lon"])
    if a.get("brand") and a["brand"] == b.get("brand") and a["cat"] == b["cat"] and d <= CHAIN_DIST_M:
        return True
    s = pair_score(a, b)
    return s is not None and name_similarity(a["name"], b["name"]) >= 0.9 and d <= 60


def cluster(records: list[dict]) -> list[list[int]]:
    """Groups of record indexes. Records: dicts with src, name, brand, cat, lat, lon, phone, website, street."""
    named = [i for i, r in enumerate(records) if r["src"] != "fuel"]
    sub = [records[i] for i in named]
    g = _grid(sub)
    pairs = []
    for (cy, cx), idx in g.items():
        neigh = [j for dy in (-1, 0, 1) for dx in (-1, 0, 1) for j in g.get((cy + dy, cx + dx), [])]
        for i in idx:
            for j in neigh:
                if j <= i:
                    continue
                a, b = sub[i], sub[j]
                if a["src"] == b["src"] and a["src"] in ("sirene", "annuaire"):
                    continue
                s = pair_score(a, b)
                if s is None and not (a["src"] == b["src"] == "overture"):
                    continue
                if a["src"] == b["src"] == "overture":
                    d = dist_m(a["lat"], a["lon"], b["lat"], b["lon"])
                    chain = a.get("brand") and a["brand"] == b.get("brand") and a["cat"] == b["cat"]
                    if chain and d <= CHAIN_DIST_M:
                        # Two pins of one chain store (providers disagree on the position by a few hundred
                        # metres). Ranked below register-confirmed pairs: two stores each confirmed by
                        # their own SIRET never merge (one SIRENE per group).
                        s = max(s or 0.0, THRESHOLD + 0.03)
                    elif s is None or name_similarity(a["name"], b["name"]) < 0.9 or d > 60:
                        continue
                if s >= THRESHOLD:
                    pairs.append((s, named[i], named[j]))
    # Chain pins further apart than the grid neighbourhood: compare records of one brand directly.
    by_brand = defaultdict(list)
    for i, r in enumerate(records):
        if r["src"] == "overture" and r.get("brand"):
            by_brand[(r["brand"], r["cat"])].append(i)
    for idx in by_brand.values():
        bg = _grid([records[i] for i in idx], cell_deg=0.01)
        for (cy, cx), cell in bg.items():
            neigh = [idx[k] for dy in (-1, 0, 1) for dx in (-1, 0, 1) for k in bg.get((cy + dy, cx + dx), [])]
            for k in cell:
                i = idx[k]
                for j in neigh:
                    if j > i and 120 < dist_m(records[i]["lat"], records[i]["lon"], records[j]["lat"],
                                              records[j]["lon"]) <= CHAIN_DIST_M:
                        pairs.append((THRESHOLD + 0.03, i, j))
    pairs.sort(reverse=True)
    dsu = _DSU(len(records))

    def count(root, src):
        return sum(1 for m in dsu.members[root] if records[m]["src"] == src)

    for s, i, j in pairs:
        ri, rj = dsu.find(i), dsu.find(j)
        if ri == rj:
            continue
        if count(ri, "sirene") + count(rj, "sirene") > 1:
            continue
        # Every member of one group must be compatible with every member of the other (no chaining A~B~C).
        ok = True
        for m in dsu.members[ri]:
            for n in dsu.members[rj]:
                a, b = records[m], records[n]
                if a["src"] == b["src"] == "overture":
                    # Two Overture pins may only end up together if they could have been paired directly:
                    # otherwise a register record in the middle chains two shops of one building.
                    if not _overture_pair_ok(a, b):
                        ok = False
                        break
                    continue
                if pair_score(a, b) is None and not (
                        a.get("brand") and a["brand"] == b.get("brand") and cat_score(a["cat"], b["cat"]) >= 0
                        and dist_m(a["lat"], a["lon"], b["lat"], b["lon"]) <= CHAIN_DIST_M):
                    ok = False
                    break
            if not ok:
                break
        if ok:
            dsu.union(ri, rj)
    # Register twins: the same shop sign at the same spot registered twice (successor company whose predecessor is
    # still listed open, or a pin of another source left alone). A group of a single record whose name is the
    # same as a group within TWIN_DIST_M, with a compatible category, joins it: one shop for the user.
    same_name = defaultdict(list)
    for i, r in enumerate(sub):
        if r["name"]:
            same_name[fold(r["name"])].append(i)
    for idx in same_name.values():
        if len(idx) < 2:
            continue
        idx = sorted(idx, key=lambda i: sub[i]["lat"])
        for k, i in enumerate(idx):
            for j in idx[k + 1:]:
                a, b = sub[i], sub[j]
                if (b["lat"] - a["lat"]) * 111320 > TWIN_DIST_M:
                    break
                ri, rj = dsu.find(named[i]), dsu.find(named[j])
                if ri == rj or min(len(dsu.members[ri]), len(dsu.members[rj])) != 1:
                    continue
                if (not a["name"] or not b["name"] or name_similarity(a["name"], b["name"]) < 0.97
                        or cat_score(a["cat"], b["cat"]) < 0
                        or dist_m(a["lat"], a["lon"], b["lat"], b["lon"]) > TWIN_DIST_M):
                    continue
                single = records[dsu.members[ri][0]] if len(dsu.members[ri]) == 1 else records[dsu.members[rj][0]]
                other = rj if len(dsu.members[ri]) == 1 else ri
                if single["src"] == "overture" and not all(
                        _overture_pair_ok(single, records[m]) for m in dsu.members[other]
                        if records[m]["src"] == "overture"):
                    continue
                if single["src"] == "sirene":
                    reg = [records[m] for m in dsu.members[other] if records[m]["src"] == "sirene"]
                    # Two registrations: only at the very same street number (else two shops, e.g. two units of
                    # one chain in a mall).
                    if reg and not all(_number(single.get("street")) and
                                       _number(single.get("street")) == _number(r.get("street")) for r in reg):
                        continue
                dsu.union(ri, rj)
    # Franchises: a chain store is often registered under its operating company's name ("Amirest657" runs the
    # Quick of Abbeville). A brand group with no SIRENE takes the closest still-alone SIRENE establishment of the
    # same category within FRANCHISE_DIST_M, if that establishment carries no other brand.
    alone = [i for i, r in enumerate(records) if r["src"] == "sirene" and len(dsu.members[dsu.find(i)]) == 1
             and not r.get("brand") and r.get("status") == "open"]
    ag = _grid([records[i] for i in alone])
    taken = set()
    for root in list(dsu.members):
        mem = dsu.members.get(root)
        if not mem or count(root, "sirene"):
            continue
        b = next((records[m] for m in mem if records[m].get("brand") and records[m]["src"] == "overture"), None)
        if b is None:
            continue
        cy, cx = int(b["lat"] / 0.002), int(b["lon"] / 0.002)
        best, bd = None, FRANCHISE_DIST_M
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for k in ag.get((cy + dy, cx + dx), []):
                    i = alone[k]
                    r = records[i]
                    if i in taken or r["cat"] != b["cat"]:
                        continue
                    d = dist_m(b["lat"], b["lon"], r["lat"], r["lon"])
                    if d < bd:
                        best, bd = i, d
        if best is not None:
            taken.add(best)
            records[best]["franchise_of"] = b["brand"]
            dsu.union(root, best)
    # Fuel registry: nearest fuel group.
    fuel_groups = defaultdict(list)
    for root, mem in dsu.members.items():
        if any(records[m]["cat"] in ("mobility.fuel", "mobility.service_area") for m in mem):
            r = records[mem[0]]
            fuel_groups[(int(r["lat"] / 0.002), int(r["lon"] / 0.002))].append(root)
    for i, r in enumerate(records):
        if r["src"] != "fuel":
            continue
        best, bd = None, FUEL_DIST_M
        cy, cx = int(r["lat"] / 0.002), int(r["lon"] / 0.002)
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for root in fuel_groups.get((cy + dy, cx + dx), []):
                    root = dsu.find(root)
                    if count(root, "fuel"):
                        continue
                    for m in dsu.members[root]:
                        d = dist_m(r["lat"], r["lon"], records[m]["lat"], records[m]["lon"])
                        if d < bd:
                            best, bd = root, d
        if best is not None:
            dsu.union(best, i)
    return list(dsu.members.values())
