"""VoltNav categories, source category mappings and brands (data/*.tsv)."""
from __future__ import annotations

import functools
import os
from dataclasses import dataclass, field

from .text import fold

DATA = os.path.join(os.path.dirname(__file__), "data")
LANGS = ("fr", "en", "de", "nl", "es", "it")


def _rows(name: str):
    with open(os.path.join(DATA, name), encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            yield line.rstrip("\n").split("\t")


@dataclass(frozen=True)
class Category:
    id: str
    group: str
    labels: dict
    flags: str
    synonyms: tuple

    @property
    def driver(self) -> bool:
        return "d" in self.flags

    @property
    def ev_break(self) -> bool:
        return "e" in self.flags


@dataclass(frozen=True)
class Brand:
    key: str
    display: str
    category: str
    aliases: tuple = field(default=())


@functools.cache
def categories() -> dict[str, Category]:
    rows = list(_rows("categories.tsv"))
    header = rows[0]
    out = {}
    for r in rows[1:]:
        r += [""] * (len(header) - len(r))
        d = dict(zip(header, r))
        out[d["id"]] = Category(d["id"], d["group"], {l: d[l] for l in LANGS}, d["flags"],
                                tuple(s for s in d["syn_fr"].split("|") if s))
    return out


@functools.cache
def overture_map() -> dict[str, str]:
    return {r[0]: r[1] for r in _rows("map_overture.tsv")}


@functools.cache
def osm_map() -> list[tuple[str, str, str]]:
    return [(*r[0].split("=", 1), r[1]) for r in _rows("map_osm.tsv")]


@functools.cache
def naf_map() -> list[tuple[str, str, bool]]:
    rows = [(r[0], r[1], len(r) > 2 and r[2] == "sign") for r in _rows("map_naf.tsv")]
    return sorted(rows, key=lambda r: -len(r[0]))


@functools.cache
def brands() -> dict[str, Brand]:
    out = {}
    for r in _rows("brands.tsv"):
        r += [""] * (4 - len(r))
        out[r[0]] = Brand(r[0], r[1], r[2], tuple(fold(a) for a in r[3].split("|") if a))
    return out


@functools.cache
def brand_aliases() -> dict[str, str]:
    """Folded alias or key -> brand key. Used both to detect brands in names and to expand queries."""
    out = {}
    for b in brands().values():
        out.setdefault(b.key, b.key)
        for a in b.aliases:
            out.setdefault(a, b.key)
    return out


def overture_category(primary: str | None, hierarchy: list | None) -> str | None:
    m = overture_map()
    for c in [primary, *reversed(hierarchy or [])]:
        if c and c in m:
            return m[c]
    return None


def brand_within(legal_name: str | None, category: str | None) -> str | None:
    """Brand named anywhere in a company's legal name ("CAISSE REGIONALE DU CREDIT MUTUEL NORD EUROPE"), for
    establishments of large companies that carry no sign of their own. Multi-word forms only, same group."""
    f = f" {fold(legal_name)} "
    if not f.strip() or category is None:
        return None
    for alias, k in sorted(brand_aliases().items(), key=lambda a: -len(a[0])):
        if " " in alias and f" {alias} " in f and brands()[k].category.split(".")[0] == category.split(".")[0]:
            return k
    return None


def osm_category(tags: dict) -> str | None:
    for k, v, cat in osm_map():
        if tags.get(k) == v:
            return cat
    return None


def naf_category(naf: str | None) -> tuple[str | None, bool]:
    if not naf:
        return None, False
    for p, cat, sign in naf_map():
        if naf.startswith(p):
            return cat, sign
    return None, False


def detect_brand(name: str | None, brand_hint: str | None = None, category: str | None = None) -> str | None:
    """Brand key for a place name: exact brand or alias, or a name starting with the brand ("Lidl Hesdin").

    A one-word prefix ("Paul ...") only counts when the place category is in the brand's group."""
    al = brand_aliases()
    for cand in (brand_hint, name):
        f = fold(cand)
        if not f:
            continue
        if f in al:
            return al[f]
        words = f.split()
        for n in (4, 3, 2, 1):
            if len(words) > n and " ".join(words[:n]) in al:
                k = al[" ".join(words[:n])]
                # one-word aliases at the start of a longer name are too ambiguous unless they are the brand key
                same_group = category is not None and category.split(".")[0] == brands()[k].category.split(".")[0]
                if n > 1 or same_group:
                    return k
    return None


def category_words() -> dict[str, list[str]]:
    """Folded word or phrase -> category ids (labels in all languages and French synonyms)."""
    out: dict[str, list[str]] = {}
    for c in categories().values():
        for w in [*c.labels.values(), *c.synonyms]:
            for part in w.split(","):
                f = fold(part)
                if f:
                    out.setdefault(f, [])
                    if c.id not in out[f]:
                        out[f].append(c.id)
    return out
