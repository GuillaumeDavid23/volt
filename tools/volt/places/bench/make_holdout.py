#!/usr/bin/env python3
"""Independent HOLDOUT corpus (≥ 500 searches) for VoltNav Places. Never used to tune the pipeline or the engine:
generate it once, freeze it (SHA-256 in the header), and only measure with it.

Usage: make_holdout.py OSM_PKL COMMUNES.parquet OUT.tsv [SEED]

Independence from the code under test: the expected places and positions come from OpenStreetMap (absent from the
core pack); the query words come from OSM tags (name, brand) and from a fixed list of everyday category words
written here, not from the VoltNav taxonomy or brand tables. Stratified by département (80/62), commune size
(urbain ≥ 10 000 inhabitants, intermediaire 2 000-10 000, rural < 2 000), category group and query kind:
  nom          exact OSM name, user 1-5 km away, no town
  nom_faute    the same with one typing error
  enseigne     OSM brand + town, user in the town centre; any store of that brand in the commune is right
  categorie    everyday word + town; any place of that kind within (nearest + 1 km) is right
Extra tags in the note column: dep= zone= grp= typo= (read by run_bench.py --by).
"""
import hashlib
import pickle
import random
import sys
from collections import defaultdict

import duckdb

sys.path.insert(0, __file__.rsplit("/", 2)[0])
from voltplaces.match import dist_m  # noqa: E402

# Everyday words (fixed list, not the pipeline's taxonomy) -> OSM tag that defines the right answer.
CATEGORY_WORDS = [
    ("boulangerie", "shop", "bakery"), ("pharmacie", "amenity", "pharmacy"), ("supermarché", "shop", "supermarket"),
    ("station essence", "amenity", "fuel"), ("restaurant", "amenity", "restaurant"), ("hôtel", "tourism", "hotel"),
    ("banque", "amenity", "bank"), ("coiffeur", "shop", "hairdresser"), ("garage", "shop", "car_repair"),
    ("boucherie", "shop", "butcher"), ("tabac", "shop", "tobacco"), ("fleuriste", "shop", "florist"),
    ("bar", "amenity", "bar"), ("café", "amenity", "cafe"), ("médecin", "amenity", "doctors"),
    ("poste", "amenity", "post_office"), ("mairie", "amenity", "townhall"), ("camping", "tourism", "camp_site"),
    ("fast food", "amenity", "fast_food"), ("borne de recharge", "amenity", "charging_station"),
]
GROUP_OF = {"amenity=restaurant": "food", "amenity=fast_food": "food", "amenity=cafe": "food", "amenity=bar": "food",
            "shop=bakery": "food", "shop=supermarket": "food", "shop=butcher": "food", "shop=convenience": "food",
            "amenity=fuel": "mobility", "amenity=charging_station": "mobility", "shop=car_repair": "mobility",
            "amenity=parking": "mobility", "tourism=hotel": "lodging", "tourism=camp_site": "lodging",
            "tourism=guest_house": "lodging", "amenity=pharmacy": "services", "amenity=bank": "services",
            "amenity=post_office": "services", "amenity=townhall": "services", "amenity=doctors": "services",
            "shop=hairdresser": "services", "tourism=museum": "leisure", "tourism=attraction": "leisure",
            "leisure=sports_centre": "leisure", "amenity=cinema": "leisure"}
KEYS = ("amenity", "shop", "tourism", "leisure", "craft", "office")


def tag_of(t):
    for k in KEYS:
        if k in t:
            return f"{k}={t[k]}"
    return None


def group_of(t):
    tg = tag_of(t)
    if tg in GROUP_OF:
        return GROUP_OF[tg]
    return "shop" if "shop" in t else ("leisure" if "leisure" in t or "tourism" in t else "services")


def zone_of(pop):
    return "urbain" if pop >= 10000 else ("intermediaire" if pop >= 2000 else "rural")


KEYBOARD = "azertyuiopqsdfghjklmwxcvbn"


def typo(s, rnd):
    w = s.split()
    long = [i for i, x in enumerate(w) if len(x) >= 5 and x.isalpha()]
    if not long:
        return None
    i = rnd.choice(long)
    x = w[i]
    k = rnd.randrange(1, len(x) - 1)
    op = rnd.choice(["swap", "drop", "double", "near"])
    if op == "swap" and k < len(x) - 1:
        x = x[:k] + x[k + 1] + x[k] + x[k + 2:]
    elif op == "drop":
        x = x[:k] + x[k + 1:]
    elif op == "double":
        x = x[:k] + x[k] + x[k:]
    else:
        c = x[k].lower()
        j = KEYBOARD.find(c)
        x = x[:k] + (KEYBOARD[(j + 1) % len(KEYBOARD)] if j >= 0 else c) + x[k + 1:]
    w[i] = x
    out = " ".join(w)
    return out if out != s else None


def main():
    pkl, communes, out = sys.argv[1:4]
    rnd = random.Random(int(sys.argv[4]) if len(sys.argv) > 4 else 20261220)
    pois = [p for p in pickle.load(open(pkl, "rb"))["pois"] if tag_of(p["tags"])]
    con = duckdb.connect()
    con.execute("INSTALL spatial; LOAD spatial")
    con.execute(f"CREATE TABLE c AS SELECT code_insee, nom, dep, population, ST_GeomFromWKB(wkb) g FROM '{communes}' "
                "WHERE dep IN ('80', '62')")
    con.execute("CREATE TABLE p (i INTEGER, lat DOUBLE, lon DOUBLE)")
    con.executemany("INSERT INTO p VALUES (?,?,?)", [(i, p["lat"], p["lon"]) for i, p in enumerate(pois)])
    where = {i: (code, nom, dep, pop) for i, code, nom, dep, pop in con.execute(
        "SELECT p.i, c.code_insee, c.nom, c.dep, c.population FROM p JOIN c ON ST_Contains(c.g, ST_Point(p.lon, p.lat))"
    ).fetchall()}
    centre = {code: (lat, lon) for code, lat, lon in con.execute(
        "SELECT code_insee, ST_Y(ST_PointOnSurface(g)), ST_X(ST_PointOnSurface(g)) FROM c").fetchall()}
    strata = defaultdict(list)
    for i, p in enumerate(pois):
        if i in where:
            code, nom, dep, pop = where[i]
            strata[(dep, zone_of(pop or 0))].append(i)
    rows, used = [], set()

    def add(kind, q, ulat, ulon, p, radius, tags, ecat="-", alts=()):
        note = " ".join(f"{k}={v}" for k, v in tags.items())
        if alts:
            note += " alt:" + "|".join(f"{a['lat']:.6f},{a['lon']:.6f}" for a in alts)
        rows.append([f"H{len(rows) + 1:04d}", kind, q, f"{ulat:.5f}", f"{ulon:.5f}", p["tags"].get("name", "-"),
                     f"{p['lat']:.6f}", f"{p['lon']:.6f}", str(radius), note, ecat])

    per_stratum = {"nom": 28, "nom_faute": 28, "enseigne": 16, "categorie": 20}
    for (dep, zone), idx in sorted(strata.items()):
        idx = sorted(idx)
        rnd.shuffle(idx)
        named = [i for i in idx if pois[i]["tags"].get("name") and not pois[i]["tags"].get("brand")]
        # nom / nom_faute: independent places spread over groups (round robin over groups)
        by_grp = defaultdict(list)
        for i in named:
            by_grp[group_of(pois[i]["tags"])].append(i)
        order = [i for tup in zip(*[v for _, v in sorted(by_grp.items())]) for i in tup] + named
        for kind in ("nom", "nom_faute"):
            k = 0
            for i in order:
                if k >= per_stratum[kind]:
                    break
                if i in used:
                    continue
                p = pois[i]
                name = p["tags"]["name"]
                q = name if kind == "nom" else typo(name, rnd)
                if not q or len(name) < 4:
                    continue
                d, a = rnd.uniform(1000, 5000), rnd.uniform(0, 6.283)
                import math
                ulat = p["lat"] + d * math.cos(a) / 111000
                ulon = p["lon"] + d * math.sin(a) / (111000 * math.cos(math.radians(p["lat"])))
                add(kind, q, ulat, ulon, p, 250, dict(dep=dep, zone=zone, grp=group_of(p["tags"]),
                                                       typo=int(kind == "nom_faute")))
                used.add(i)
                k += 1
        # enseigne: brand + town
        k, seen = 0, set()
        for i in idx:
            p = pois[i]
            b = p["tags"].get("brand")
            code = where[i][0]
            if not b or (b, code) in seen or k >= per_stratum["enseigne"]:
                continue
            seen.add((b, code))
            same = [j for j in idx if where[j][0] == code and pois[j]["tags"].get("brand") == b and j != i]
            ulat, ulon = centre[code]
            add("enseigne", f"{b} {where[i][1]}", ulat, ulon, p, 250,
                dict(dep=dep, zone=zone, grp=group_of(p["tags"]), typo=0), alts=[pois[j] for j in same])
            k += 1
        # categorie: everyday word + town
        k = 0
        towns = sorted({where[i][0] for i in idx})
        rnd.shuffle(towns)
        for code in towns:
            if k >= per_stratum["categorie"]:
                break
            word, key, val = CATEGORY_WORDS[rnd.randrange(len(CATEGORY_WORDS))]
            ulat, ulon = centre[code]
            cands = sorted(((dist_m(ulat, ulon, p["lat"], p["lon"]), p) for p in pois if p["tags"].get(key) == val), key=lambda c: c[0])
            cands = [c for c in cands if c[0] < 15000]
            if not cands:
                continue
            p = cands[0][1]
            nom = con.execute("SELECT nom FROM c WHERE code_insee = ?", [code]).fetchone()[0]
            add("categorie", f"{word} {nom}", ulat, ulon, p, round(cands[0][0] + 1000),
                dict(dep=dep, zone=zone, grp=group_of(p["tags"]), typo=0), ecat=f"osm:{key}={val}")
            k += 1
    body = "\n".join("\t".join(r) for r in rows) + "\n"
    sha = hashlib.sha256(body.encode()).hexdigest()
    head = ("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote\t"
            "expected_cat\n"
            f"# HOLDOUT VoltNav Places, {len(rows)} recherches, générées par make_holdout.py (graine fixe). NE JAMAIS\n"
            "# utiliser pour régler la chaîne ou le moteur : mesurer seulement. Positions attendues : OpenStreetMap\n"
            f"# (ODbL). sha256 du corps : {sha}\n")
    open(out, "w", encoding="utf-8").write(head + body)
    kinds = defaultdict(int)
    for r in rows:
        kinds[r[1]] += 1
    print(len(rows), dict(kinds), sha[:12])


if __name__ == "__main__":
    main()
