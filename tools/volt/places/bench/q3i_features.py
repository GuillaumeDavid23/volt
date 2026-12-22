"""q3i: explainable features of each topology entrance candidate, labelled against verified client entrances.

python3 q3i_features.py SITES.tsv ENTRANCES.tsv OSM.pkl DEPS OUT.tsv [--corpus NAME]
SITES: id, dept, lat, lon (corpus*.tsv) ; ENTRANCES: id, kind, lat, lon (corpus*_entrances.tsv, development only).
One row per candidate: site, lot, features, label ok (<= 30 m of a client or client? entrance), NA when the site
has no client entrance. Measurement only.
"""
import argparse, csv, collections, math, os, pickle, sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(__file__))
from voltplaces import access as A  # noqa: E402
import topo_entrances as T  # noqa: E402


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def cross(p1, p2, q1, q2):
    def o(a, b, c):
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    return (o(p1, p2, q1) * o(p1, p2, q2) < 0) and (o(q1, q2, p1) * o(q1, q2, p2) < 0)


def area(poly):
    return abs(sum(poly[i][0] * poly[i + 1][1] - poly[i + 1][0] * poly[i][1] for i in range(len(poly) - 1))) / 2


def road_between(idx, pin, ent):
    """Does the straight line pin -> entrance cross a public road (other than at the entrance itself)?"""
    lat0 = pin[0]
    P, E = A._xy(lat0, *pin), A._xy(lat0, *ent)
    seen = set()
    n = max(2, int(dist(*pin, *ent) / 100) + 2)
    for t in range(n + 1):
        la = pin[0] + (ent[0] - pin[0]) * t / n
        lo = pin[1] + (ent[1] - pin[1]) * t / n
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for ri, k in idx.seg.get((int(la / A.CELL) + dy, int(lo / A.CELL) + dx), []):
                    if (ri, k) in seen:
                        continue
                    seen.add((ri, k))
                    r = idx.roads[ri]
                    if r["hw"] == "service":
                        continue
                    a, b = A._xy(lat0, *r["pts"][k]), A._xy(lat0, *r["pts"][k + 1])
                    if cross(P, E, a, b) and min(math.hypot(a[0] - E[0], a[1] - E[1]),
                                                 math.hypot(b[0] - E[0], b[1] - E[1]),
                                                 A._proj(E, a, b)[0]) > 3:
                        return 1
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("sites")
    ap.add_argument("entrances")
    ap.add_argument("pkl")
    ap.add_argument("deps")
    ap.add_argument("out")
    ap.add_argument("--corpus", default="")
    a = ap.parse_args()
    deps = set(a.deps.split(","))
    ent = collections.defaultdict(list)
    for r in csv.DictReader(open(a.entrances), delimiter="\t"):
        if r["lat"] and r["kind"] in ("client", "client?"):
            ent[r["id"]].append((float(r["lat"]), float(r["lon"])))
    osm = pickle.load(open(a.pkl, "rb"))
    idx = A.Index(osm)
    topo = T.Topo(idx, osm["roads"])
    del osm
    rows = []
    for s in csv.DictReader(open(a.sites), delimiter="\t"):
        if s["dept"] not in deps:
            continue
        pin = (float(s["lat"]), float(s["lon"]))
        cl = ent.get(s["id"], [])
        for d, i in idx.parkings_near(*pin)[:2]:
            pk = idx.parkings[i]
            cands = topo.entrances(i)
            ar = area(idx.poly(i)) if len(idx.poly(i)) >= 4 else 0
            for c in cands:
                dp = dist(*pin, c["lat"], c["lon"])
                dt = min((dist(c["lat"], c["lon"], *e) for e in cl), default=None)
                rows.append(dict(corpus=a.corpus, site=s["id"], dept=s["dept"], stratum=s.get("stratum", ""),
                                 lot=f"w{pk['id']}", lot_d=round(d), lot_area=round(ar), n_ent=len(cands),
                                 dist_pin=round(dp), road_between=road_between(idx, pin, (c["lat"], c["lon"])),
                                 restricted=int(c["restricted"]), dir=c["dir"], public_hw=c["public_hw"],
                                 service=c["service"], lat=c["lat"], lon=c["lon"],
                                 has_truth=int(bool(cl)), ok="" if not cl else int(dt <= 30),
                                 d_truth="" if dt is None else round(dt)))
    with open(a.out, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]), delimiter="\t")
        w.writeheader()
        w.writerows(rows)
    print(len(rows), "candidates")


if __name__ == "__main__":
    main()
