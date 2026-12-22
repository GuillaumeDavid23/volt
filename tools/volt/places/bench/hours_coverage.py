"""Opening hours coverage per category: core pack (official sources) and core + OSM layer.
Counts real values only: a place without hours is counted as without, nothing is estimated."""
import argparse
import glob
import os
import sqlite3
from collections import Counter

FOCUS = ["mobility.rest_area", "food.fast_food", "food.restaurant", "food.supermarket", "food.hypermarket", "food.convenience",
         "food.bakery", "services.pharmacy", "mobility.fuel", "mobility.car_repair", "mobility.car_dealer",
         "shop.car_parts", "mobility.car_wash", "services.bank", "services.post_office", "services.townhall",
         "services.public_service", "shop.diy", "shop.clothes", "lodging.hotel"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("--md", help="write a markdown table here")
    a = ap.parse_args()
    tot, core, full, brand_tot, brand_full = Counter(), Counter(), Counter(), Counter(), Counter()
    for osm in sorted(glob.glob(os.path.join(a.packs, "places-osm-FR-*.sqlite"))):
        c = sqlite3.connect(osm)
        c.execute("attach ? as core", (osm.replace("places-osm-", "places-"),))
        osm_h = {s for (s,) in c.execute("select sid from attr where key='opening_hours'")}
        near = {s for (s,) in c.execute("select distinct p.sid from core.charger_link l join core.place p on p.id = l.place")}
        for sid, cat, hours, brand in c.execute("select sid, cat, hours, brand from core.place"):
            keys = [cat, cat.split(".")[0] + ".*", "ALL"] + (["≤ 400 m d'une borne"] if sid in near else [])
            for k in keys:
                tot[k] += 1
                core[k] += bool(hours)
                full[k] += bool(hours) or sid in osm_h
                if brand:
                    brand_tot[k] += 1
                    brand_full[k] += bool(hours) or sid in osm_h
    lines = ["| Catégorie | Lieux | Horaires sources officielles | + couche OSM | Enseignes : + OSM |",
             "|---|---:|---:|---:|---:|"]
    keys = ["ALL", "≤ 400 m d'une borne"] + sorted(k for k in tot if k.endswith(".*")) + [k for k in FOCUS if k in tot]
    for k in keys:
        pct = lambda n, d: f"{100 * n / d:.1f} %" if d else "–"
        lines.append(f"| {k} | {tot[k]} | {pct(core[k], tot[k])} | {pct(full[k], tot[k])} | "
                     f"{pct(brand_full[k], brand_tot[k])} ({brand_tot[k]}) |")
    out = "\n".join(lines)
    print(out)
    if a.md:
        open(a.md, "w").write(out + "\n")


if __name__ == "__main__":
    main()
