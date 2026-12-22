"""Classify IRVE stations by kind of car destination (study « destinations automobiles », Guillaume §5, 21/12).

python3 charger_classes.py IRVE_CSV DEPS OSM_EXTRA.json OUT.tsv --packs DIR [DIR...] --osm-pkl PKL [PKL...]

Deterministic, explainable rules; a station may carry several classes. Every class records its evidence and its
source (IRVE / Places core: Licence Ouverte ; OSM: ODbL). Nothing is a certainty: the display label is
« à confirmer » unless two independent sources agree. Measurement only: nothing written to a pack.
"""
import argparse, collections, csv, json, math, pickle, re, sqlite3

CELL = 0.005
TEXT_UNDER = re.compile(r"sous[- ]sol|souterrain|niveau\s*-\s*\d|\bn-\d|parking couvert|\b-\d\b", re.I)
ALWAYS = re.compile(r"^\s*(24/7|mo-su\s*00:00-(23:5\d|24:00|00:00))\s*$", re.I)
HEIGHT = re.compile(r"\d[.,]\d+\s*m\b|\b\d{3}\s*cm\b", re.I)
GATES = {"lift_gate", "gate", "swing_gate", "sliding_gate", "toll_booth", "full-height_turnstile", "chain"}


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def inside(lat, lon, pts):
    ins, j = False, len(pts) - 1
    for i in range(len(pts)):
        yi, xi, yj, xj = pts[i][0], pts[i][1], pts[j][0], pts[j][1]
        if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi + 1e-15) + xi:
            ins = not ins
        j = i
    return ins


class Grid:
    def __init__(self, items, key=lambda x: (x[0], x[1])):
        self.g = collections.defaultdict(list)
        for it in items:
            la, lo = key(it)
            self.g[(int(la / CELL), int(lo / CELL))].append(it)
        self.key = key

    def near(self, lat, lon, r):
        n = int(r / (CELL * 70000)) + 1
        cy, cx = int(lat / CELL), int(lon / CELL)
        for dy in range(-n, n + 1):
            for dx in range(-n, n + 1):
                for it in self.g.get((cy + dy, cx + dx), []):
                    la, lo = self.key(it)
                    d = dist(lat, lon, la, lo)
                    if d <= r:
                        yield d, it


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("irve")
    ap.add_argument("deps")
    ap.add_argument("osm_extra")
    ap.add_argument("out")
    ap.add_argument("--packs", nargs="+", required=True)
    ap.add_argument("--osm-pkl", nargs="+", required=True)
    a = ap.parse_args()
    deps = tuple(a.deps.split(","))
    st = {}
    for r in csv.DictReader(open(a.irve, encoding="utf-8")):
        if not r["code_insee_commune"].startswith(deps) or r["id_station_itinerance"] in st:
            continue
        try:
            la, lo = float(r["consolidated_latitude"]), float(r["consolidated_longitude"])
        except ValueError:
            continue
        st[r["id_station_itinerance"]] = dict(lat=la, lon=lo, imp=r["implantation_station"], cond=r["condition_acces"],
                                              hours=r["horaires"], gab=r["restriction_gabarit"],
                                              text=" ".join([r["nom_station"], r["adresse_station"], r["observations"]]))
    places = []
    for d in a.packs:
        import glob
        for f in glob.glob(f"{d}/places-FR-*.sqlite"):
            db = sqlite3.connect(f"file:{f}?mode=ro", uri=True)
            places += db.execute("SELECT lat, lon, cat FROM place WHERE cat IN ('mobility.fuel','lodging.hotel',"
                                 "'lodging.guest_house','lodging.camping','shop.mall','food.hypermarket',"
                                 "'food.supermarket')").fetchall()
    pg = Grid(places)
    parks = []
    for pk in a.osm_pkl:
        o = pickle.load(open(pk, "rb"))
        parks += [p for p in o["parkings"] if len(p["pts"]) >= 4]
        del o
    kg = Grid(parks, key=lambda p: (p["lat"], p["lon"]))
    extra = json.load(open(a.osm_extra))
    bg = Grid([b for b in extra["barriers"] if b[2] in GATES])
    areas = extra["areas"]
    ag = Grid(areas)
    og = Grid(extra["chargers"])
    rows, counts = [], collections.Counter()
    for sid, s in st.items():
        la, lo = s["lat"], s["lon"]
        cls, ev = [], []
        for d, ar in ag.near(la, lo, 1500):
            if inside(la, lo, ar[4]) or d < 150:
                cls.append("autoroute")
                ev.append(f"osm:{ar[2]}")
                break
        cats = {it[2]: d for d, it in pg.near(la, lo, 200)}
        if any(c == "mobility.fuel" and d <= 80 for c, d in cats.items()):
            cls.append("station_service"), ev.append("places:fuel<=80m")
        if any(c in ("shop.mall", "food.hypermarket") for c in cats):
            cls.append("centre_commercial"), ev.append("places:mall/hyper<=200m")
        if "centre_commercial" not in cls and any(c == "food.supermarket" and d <= 100 for c, d in cats.items()):
            cls.append("supermarche"), ev.append("places:supermarket<=100m")
        if any(c.startswith("lodging.") and d <= 60 for c, d in cats.items()) or \
                s["imp"] == "Parking privé réservé à la clientèle":
            cls.append("hotel_prive"), ev.append("irve:clientele" if s["imp"].endswith("clientèle") else "places:lodging<=60m")
        lot = None
        for d, p in kg.near(la, lo, 400):
            if inside(la, lo, p["pts"]):
                lot = p
                break
        under = []
        if lot and lot.get("parking") in ("underground", "multi-storey"):
            under.append(f"osm:parking={lot['parking']}")
        if TEXT_UNDER.search(s["text"]):
            under.append("irve:texte")
        for d, c in og.near(la, lo, 40):
            if (c[5] and c[5].startswith("-")) or c[6] == "underground":
                under.append("osm:level<0")
                break
        if under:
            cls.append("souterrain"), ev.extend(under)
        cond = []
        if s["cond"] == "Accès réservé":
            cond.append("irve:acces_reserve")
        if s["hours"] and not ALWAYS.match(s["hours"]):
            cond.append("irve:horaires")
        if s["gab"] and HEIGHT.search(s["gab"]):  # the field is mostly free text (« inconnu », « xx »...)
            cond.append("irve:gabarit")
        if cond:
            cls.append("sous_conditions"), ev.extend(cond)
        if lot:
            for d, b in bg.near(la, lo, 300):
                if inside(b[0], b[1], lot["pts"]) or any(dist(b[0], b[1], q[0], q[1]) < 15 for q in lot["pts"]):
                    cls.append("derriere_barriere"), ev.append(f"osm:barrier={b[2]}")
                    break
        if not cls:
            cls.append("voirie_ou_autre" if s["imp"] == "Voirie" else "non_classe")
        n_src = len({e.split(":")[0] for e in ev})
        label = ("Parking souterrain" if "souterrain" in cls else
                 "Accès réservé aux clients" if "hotel_prive" in cls or s["cond"] == "Accès réservé" else
                 "Accès à confirmer" if "derriere_barriere" in cls or "sous_conditions" in cls else "")
        for c in cls:
            counts[c] += 1
        counts["stations"] += 1
        rows.append(dict(station=sid, lat=la, lon=lo, implantation=s["imp"], condition=s["cond"], classes=";".join(cls),
                         evidence=";".join(ev), independent_sources=n_src, label_candidate=label,
                         label_certain=bool(label) and n_src >= 2))
    with open(a.out, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]), delimiter="\t")
        w.writeheader()
        w.writerows(rows)
    print(dict(counts))
    imp = collections.Counter((r["implantation"], c) for r in rows for c in r["classes"].split(";"))
    for k, v in sorted(imp.items(), key=lambda x: -x[1])[:25]:
        print(v, k)
    print("label candidates", collections.Counter(r["label_candidate"] for r in rows),
          "with 2 independent sources", sum(r["label_certain"] for r in rows))


if __name__ == "__main__":
    main()
