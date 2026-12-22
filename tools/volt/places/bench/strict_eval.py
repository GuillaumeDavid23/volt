#!/usr/bin/env python3
"""Common strict judge for the Python reference engine and the C++ engine (volt_search_bench), so that both are
scored with the same rule. Development corpora only: refuses the frozen holdout / independent corpora.

Correct = the first result is the expected establishment's brand AND lies in the expected commune.
  brand: the brand key the packs give to that place (--packs; else the one detected in its name) is the expected
         key or one of its family ("carrefour" accepts Carrefour Market) ; without any key, the result's words
         start with all the expected words ("Leroy Merlin" never matches "Leroy Pascal", "Proxi" never "Proxilys");
  commune: folded commune name equal (a store in the neighbouring commune is wrong).
Rows flagged ambiguous (the typed word is itself a real French commune, e.g. "hordain") are reported apart.

Usage: strict_eval.py CORPUS.tsv RESULTS [--cpp] [--packs DIR] [--wrong]
  CORPUS : id, query, brand, expected_city, ambiguous (0/1), tab-separated, '#' comments
  RESULTS: id <TAB> top1 name <TAB> top1 commune, or with --cpp the output of volt_search_bench (top results column)
"""
import csv
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from voltplaces.taxonomy import detect_brand  # noqa: E402
from voltplaces.text import fold  # noqa: E402

FROZEN = ("holdout", "indep")


def family(result_key: str | None, expected_key: str | None) -> bool:
    """'carrefour' accepts Carrefour Market / City / Contact / Express (one family), never another brand."""
    return bool(result_key and expected_key) and (result_key == expected_key or result_key.startswith(expected_key + " "))


def brand_ok(name: str, expected: str, pack_brands: set | None = None) -> bool:
    """pack_brands: brand keys the packs give to a place of that name in that commune (exact, from the data); a
    map feature or an unknown name falls back on the brand detected in its name."""
    b = detect_brand(expected)
    keys = set(pack_brands or ()) | ({detect_brand(name)} - {None})
    if b and keys:
        return any(family(k, b) for k in keys)
    n, e = fold(name).split(), fold(expected).split()
    if len(n) >= len(e) and n[:len(e)] == e:
        return True
    # A multi-word brand named inside the result ("Boulangerie Marie Blachère", "Csse Loc Credit Agricole de
    # Flixecourt") when no brand is known for either; never a single word ("Action" in "Centre communal d'action").
    if len(e) < 2 or e[0] in ("la", "le", "les", "l"):
        return False
    return any(n[i:i + len(e)] == e for i in range(len(n) - len(e) + 1))


def pack_index(packs_dir: str) -> dict:
    import glob
    import sqlite3
    idx = {}
    for f in glob.glob(os.path.join(packs_dir, "places-FR-*.sqlite")):
        for name, city, brand in sqlite3.connect(f).execute("SELECT name, city, brand FROM place WHERE brand IS NOT NULL"):
            idx.setdefault((fold(name), fold(city or "")), set()).add(brand)
    return idx


def parse_cpp(path: str) -> dict:
    """volt_search_bench rows: id, kind, query, rank, ms, 'top1 | top2 | ...'. A place reads 'Name, street, CP Town,
    Town'; a map feature 'Name, Town, Region, France'."""
    out = {}
    for line in open(path, encoding="utf-8"):
        p = line.rstrip("\n").split("\t")
        if len(p) < 6 or p[0] == "id" or not p[5].strip():
            if len(p) >= 6 and p[0] != "id":
                out[p[0]] = ("", "")
            continue
        f = [x.strip() for x in p[5].split(" | ")[0].split(",")]
        city = f[-3] if len(f) >= 3 and f[-1] == "France" else (f[-1] if len(f) > 1 else "")
        out[p[0]] = (f[0], city)
    return out


def parse_tsv(path: str) -> dict:
    out = {}
    for p in csv.reader((ln for ln in open(path, encoding="utf-8") if not ln.startswith("#")), delimiter="\t"):
        if len(p) >= 3:
            out[p[0]] = (p[1], p[2])
    return out


def judge(corpus: str, results: dict, packs: dict | None = None) -> dict:
    if any(k in os.path.basename(corpus) for k in FROZEN):
        sys.exit("corpus gelé : agrégats seulement, pas de jugement ligne à ligne")
    stats = {"clear": [0, 0], "ambiguous": [0, 0]}
    wrong = []
    for r in csv.DictReader((ln for ln in open(corpus, encoding="utf-8") if not ln.startswith("#")), delimiter="\t"):
        name, city = results.get(r["id"], ("", ""))
        pb = (packs or {}).get((fold(name), fold(city)))
        ok = bool(name) and brand_ok(name, r["brand"], pb) and fold(city) == fold(r["expected_city"])
        k = "ambiguous" if r["ambiguous"] == "1" else "clear"
        stats[k][0] += ok
        stats[k][1] += 1
        if not ok:
            wrong.append((r["id"], r["query"], name, city, k))
    return {"stats": stats, "wrong": wrong}


def main():
    res = parse_cpp(sys.argv[2]) if "--cpp" in sys.argv else parse_tsv(sys.argv[2])
    packs = pack_index(sys.argv[sys.argv.index("--packs") + 1]) if "--packs" in sys.argv else None
    j = judge(sys.argv[1], res, packs)
    for k, (ok, n) in j["stats"].items():
        print(f"{k}: {ok}/{n}" + (f" ({100 * ok / n:.1f} %)" if n else ""))
    if "--wrong" in sys.argv:
        for w in j["wrong"]:
            print("\t".join(w))


if __name__ == "__main__":
    main()
