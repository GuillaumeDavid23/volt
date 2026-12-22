#!/usr/bin/env python3
"""OSM-INDEPENDENT test corpus for VoltNav Places (80/62). Frozen once written, like the holdout: read aggregates
only, never tune on it. Its job: measure what leaving AllThePlaces out really costs, which the OSM-drawn holdout and
dev corpora cannot show (OSM and ATP overlap with the same brands).

Usage: make_indep_corpus.py DATATOURISME_HDF.csv OBS_SIRENE.parquet SIRENE_ETAB.parquet HOLDOUT.tsv OUT.tsv [SEED]

Three families, tagged src= in the note column (run_bench.py --by src):
  dt  DATAtourisme (Licence Ouverte 2.0), tourist-office records updated since 2024: restaurants, shops, hotels,
      campings, sites. Independent of OSM and of every source of the build. Query = name, user 1-5 km away.
  sr  SIRENE establishments created since 2025-06-01 with a sign (recent shops). Independent of OSM but NOT of the
      core, which reads SIRENE: it measures freshness, and the ATP loss on it is a lower bound.
  ch  Chain stores (any sign SIRENE maps to a brand): "brand + town", any store of that brand in the town is right. Where
      ATP matters most; same SIRENE caveat.
Records near an expected place of the holdout (30 m) are left out.
"""
import csv
import math
import random
import sys
from collections import Counter, defaultdict

import duckdb

sys.path.insert(0, __file__.rsplit("/", 2)[0])
from voltplaces.match import dist_m  # noqa: E402
from voltplaces.taxonomy import brands  # noqa: E402

DT_GROUPS = [("FastFoodRestaurant", "food"), ("Restaurant", "food"), ("BarOrPub", "food"),
             ("FoodEstablishment", "food"), ("Hotel", "lodging"), ("Camping", "lodging"),
             ("CampingAndCaravanning", "lodging"), ("Store", "shop"), ("BoutiqueOrLocalShop", "shop"),
             ("Museum", "leisure"), ("Cinema", "leisure"), ("SportsAndLeisurePlace", "leisure"),
             ("CulturalSite", "leisure"), ("TouristInformationCenter", "services")]
DT_SKIP = {"RentalAccommodation", "SelfCateringAccommodation", "EntertainmentAndEvent", "Product", "Tour",
           "AccommodationProduct", "Guesthouse"}
SR_PREFIX = {"47": "shop", "56": "food", "55": "lodging", "45": "mobility", "96": "services", "93": "leisure"}


def user_near(lat, lon, rnd):
    d, a = rnd.uniform(1000, 5000), rnd.uniform(0, 2 * math.pi)
    return lat + d * math.cos(a) / 111000, lon + d * math.sin(a) / (111000 * math.cos(math.radians(lat)))


def near_holdout(lat, lon, held):
    return any(abs(lat - h[0]) < 0.001 and dist_m(lat, lon, *h) < 30 for h in held)


def main():
    dt_csv, obs, etab, holdout, out = sys.argv[1:6]
    rnd = random.Random(int(sys.argv[6]) if len(sys.argv) > 6 else 31415)
    held = [(float(r[6]), float(r[7])) for r in csv.reader(open(holdout, encoding="utf-8"), delimiter="\t")
            if r and not r[0].startswith("#")]
    rows = []

    def add(kind, q, ulat, ulon, name, lat, lon, tags, alts=()):
        note = " ".join(f"{k}={v}" for k, v in tags.items())
        note += "".join(f" alt:{a[0]:.6f},{a[1]:.6f}" for a in alts)
        rows.append([f"I{len(rows) + 1:04d}", kind, q, f"{ulat:.5f}", f"{ulon:.5f}", name, f"{lat:.6f}", f"{lon:.6f}",
                     "250", note, "-"])

    # dt: one record per (name, position); positions shared by 3+ records are town centroids, not places.
    recs = [x for x in csv.DictReader(open(dt_csv, encoding="utf-8"))
            if x["Code_postal_et_commune"][:2] in ("80", "62") and x["Date_de_mise_a_jour"][:4] >= "2024"]
    pos = Counter((x["Latitude"][:8], x["Longitude"][:7]) for x in recs)
    by_grp = defaultdict(list)
    seen = set()
    for x in recs:
        cats = {u.rsplit("#", 1)[-1] for u in x["Categories_de_POI"].split("|") if "datatourisme" in u}
        if cats & DT_SKIP or "PlaceOfInterest" not in cats:
            continue
        grp = next((g for c, g in DT_GROUPS if c in cats), None)
        name = x["Nom_du_POI"].strip()
        try:
            lat, lon = float(x["Latitude"]), float(x["Longitude"])
        except ValueError:
            continue
        if not grp or len(name) < 4 or pos[(x["Latitude"][:8], x["Longitude"][:7])] > 2:
            continue
        key = (name.lower(), round(lat, 3), round(lon, 3))
        if key in seen or near_holdout(lat, lon, held):
            continue
        seen.add(key)
        by_grp[grp].append((name, lat, lon, x["Code_postal_et_commune"][:2], x["Date_de_mise_a_jour"][:4]))
    quota = {"food": 110, "shop": 60, "lodging": 60, "leisure": 50, "services": 20}
    for grp, n in quota.items():
        for name, lat, lon, dep, year in rnd.sample(by_grp[grp], min(n, len(by_grp[grp]))):
            add("nom", name, *user_near(lat, lon, rnd), name, lat, lon, dict(src="dt", dep=dep, grp=grp, maj=year))

    con = duckdb.connect()
    sr = con.execute(f"""
        SELECT o.name, o.brand, o.lat, o.lon, o.city, o.citycode, e.activitePrincipaleEtablissement AS naf,
               e.dateCreationEtablissement AS created
        FROM '{obs}' o JOIN '{etab}' e ON e.siret = substr(o.src_id, 7)
        WHERE substr(o.citycode, 1, 2) IN ('80', '62') AND o.lat IS NOT NULL""").fetchall()
    recent = defaultdict(list)
    for name, brand, lat, lon, city, cc, naf, created in sr:
        grp = SR_PREFIX.get((naf or "")[:2])
        if grp and created and str(created) >= "2025-06-01" and not brand and len(name or "") >= 4 \
                and not near_holdout(lat, lon, held):
            recent[grp].append((name, lat, lon, cc[:2], str(created)[:7]))
    quota = {"shop": 70, "food": 70, "services": 30, "mobility": 20, "lodging": 10}
    for grp, n in quota.items():
        for name, lat, lon, dep, month in rnd.sample(recent[grp], min(n, len(recent[grp]))):
            add("nom", name, *user_near(lat, lon, rnd), name, lat, lon, dict(src="sr", dep=dep, grp=grp, cree=month))

    chains = defaultdict(list)
    for name, brand, lat, lon, city, cc, naf, created in sr:
        if brand in brands():
            chains[(brand, cc, city)].append((name, lat, lon))
    keys = sorted(k for k, v in chains.items() if not any(near_holdout(la, lo, held) for _, la, lo in v))
    for brand, cc, city in rnd.sample(keys, min(150, len(keys))):
        stores = chains[(brand, cc, city)]
        name, lat, lon = stores[0]
        cla, clo = sum(s[1] for s in stores) / len(stores), sum(s[2] for s in stores) / len(stores)
        add("enseigne", f"{brands()[brand].display} {city.title()}", cla, clo, name, lat, lon,
            dict(src="ch", dep=cc[:2], brand=brand.replace(" ", "_")), alts=[(s[1], s[2]) for s in stores[1:]])

    with open(out, "w", encoding="utf-8") as f:
        f.write("# id\tkind\tquery\tuser_lat\tuser_lon\texpected_name\texpected_lat\texpected_lon\tradius_m\tnote\t"
                "expected_cat\n")
        f.write(f"# INDÉPENDANT D'OSM, gelé ({len(rows)} recherches, graine fixe, make_indep_corpus.py) : agrégats "
                "seulement, ne jamais régler dessus. src=dt DATAtourisme (Licence Ouverte), src=sr SIRENE créés depuis "
                "06/2025, src=ch enseignes SIRENE.\n")
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(len(rows), Counter(r[9].split()[0] for r in rows))


if __name__ == "__main__":
    main()
