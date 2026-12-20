"""Text normalisation shared by the pipeline, the packs and the reference search engine.

fold() must stay identical to search::volt::FoldForSearch (libs/search/volt/places.cpp): the packs store folded
strings and the phone folds the query the same way.
"""
from __future__ import annotations

import functools
import re
import unicodedata

_SAINT = {"st": "saint", "ste": "sainte"}
SMALL = {"de", "du", "des", "la", "le", "les", "et", "a", "au", "aux", "en", "l", "d", "sur", "sous"}
STOP = SMALL | {"the", "chez", "s"}
LEGAL = re.compile(r"\b(SARL|SAS|SASU|EURL|SA|SNC|SELARL|SELAS|SCI|SCM|SCP|EARL|ETS|ETABLISSEMENTS|GIE|SC)\b\.?", re.I)


@functools.lru_cache(maxsize=1 << 20)
def fold(s: str | None) -> str:
    """Lower case, no diacritics, ligatures unfolded, punctuation to spaces, st/ste -> saint/sainte."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.replace("œ", "oe").replace("æ", "ae").replace("ß", "ss").replace("'", " ").replace("’", " ")
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    return " ".join(_SAINT.get(t, t) for t in s.split())


def tokens(s: str) -> list[str]:
    return fold(s).split()


@functools.lru_cache(maxsize=1 << 20)
def core_tokens(s: str) -> tuple[str, ...]:
    """Folded tokens without stop words and legal forms, for name comparison."""
    return tuple(t for t in fold(LEGAL.sub(" ", s or "")).split() if t not in STOP)


def nice(s: str | None) -> str:
    """Display form of an upper-case registry name: legal forms dropped, title case."""
    s = LEGAL.sub(" ", s or "").strip(" -.,")
    s = re.sub(r"\s+", " ", s)
    if s != s.upper():
        return s
    words = re.split(r"(\s+|-|')", s.lower())
    out = [w if (w in SMALL and i) else w[:1].upper() + w[1:] for i, w in enumerate(words)]
    return "".join(out).strip()


def phone_e164(p: str | None, country: str = "33") -> str | None:
    """French numbers to E.164 (+33...). Returns None when the number is not plausible."""
    if not p:
        return None
    d = re.sub(r"[^\d+]", "", p)
    if d.startswith("00"):
        d = "+" + d[2:]
    if d.startswith("+"):
        return d if 8 <= len(d) <= 16 else None
    if d.startswith("0") and len(d) == 10:
        return f"+{country}{d[1:]}"
    return None


def web_host(url: str | None) -> str | None:
    """Registrable-ish host of a website (www. dropped), for matching only."""
    if not url:
        return None
    m = re.match(r"^(?:[a-z]+://)?([^/?#:]+)", url.strip().lower())
    if not m:
        return None
    h = m.group(1)
    return h[4:] if h.startswith("www.") else h


def jaro_winkler(a: str, b: str) -> float:
    if a == b:
        return 1.0
    la, lb = len(a), len(b)
    if not la or not lb:
        return 0.0
    rng = max(la, lb) // 2 - 1
    ma, mb = [False] * la, [False] * lb
    m = 0
    for i, ca in enumerate(a):
        for j in range(max(0, i - rng), min(lb, i + rng + 1)):
            if not mb[j] and b[j] == ca:
                ma[i] = mb[j] = True
                m += 1
                break
    if not m:
        return 0.0
    t, k = 0, 0
    for i in range(la):
        if ma[i]:
            while not mb[k]:
                k += 1
            if a[i] != b[k]:
                t += 1
            k += 1
    j = (m / la + m / lb + (m - t / 2) / m) / 3
    p = 0
    for x, y in zip(a[:4], b[:4]):
        if x != y:
            break
        p += 1
    return j + p * 0.1 * (1 - j)


@functools.lru_cache(maxsize=1 << 21)
def name_similarity(a: str, b: str) -> float:
    """0..1 similarity of two place names (folded, stop words and legal forms removed)."""
    ta, tb = core_tokens(a), core_tokens(b)
    if not ta or not tb:
        return 0.0
    ja, jb = " ".join(ta), " ".join(tb)
    if ja == jb:
        return 1.0
    ca, cb = ja.replace(" ", ""), jb.replace(" ", "")
    if ca == cb:
        return 0.97
    if len(ca) >= 4 and len(cb) >= 4 and (ca in cb or cb in ca):
        return 0.9
    sa, sb = set(ta), set(tb)
    inter = len(sa & sb)
    jacc = inter / len(sa | sb)
    return max(jacc, jaro_winkler(ja, jb) * (0.95 if inter else 0.85))
