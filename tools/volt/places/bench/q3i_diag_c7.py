"""Data-side diagnosis of C7 (development corpus since 22/12): why good accesses are not retained, what is missing
where no good access exists, and per-site pin-reliability inputs for the comparative approach of Maps.

python3 q3i_diag_c7.py SCORES_LODO.tsv LOT_ACCESS.tsv PLACE_LOT.tsv CORPUS7.tsv ENTRANCES.tsv CONFIDENCE.tsv OSM.pkl OUT.tsv
SCORES_LODO = scores_access_good_lodo.tsv (p_lodo, routed label good, pin_A). Reads C7 ground truth: C7 only, never C8.
"""
import collections, csv, json, math, os, pickle, sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from voltplaces import access as A  # noqa: E402


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def tsv(p):
    return list(csv.DictReader((x for x in open(p, encoding="utf-8") if not x.startswith("#")), delimiter="\t"))


def main():
    sc_p, acc_p, pl_p, sites_p, ent_p, conf_p, pkl, out = sys.argv[1:9]
    acc = {r["aid"]: r for r in tsv(acc_p)}
    by = collections.defaultdict(list)
    for r in tsv(sc_p):
        by[r["sid"]].append(r)
    in_lot = {r["sid"] for r in tsv(pl_p) if r["role"] == "contient_lieu"}
    n_lot = collections.Counter(r["sid"] for r in tsv(pl_p))
    sites = {r["id"]: r for r in tsv(sites_p)}
    conf = {r["sid"]: r for r in tsv(conf_p)}
    ent = collections.defaultdict(list)
    for r in tsv(ent_p):
        if r["kind"].startswith("client"):
            ent[r["id"]].append((float(r["lat"]), float(r["lon"])))
    osm = pickle.load(open(pkl, "rb"))
    idx = A.Index(osm)
    del osm
    rep = collections.defaultdict(collections.Counter)
    with open(out, "w") as f:
        cols = ["sid", "dept", "stratum", "category", "density", "n_src", "n_pos", "spread_m", "pin", "pin_on_road",
                "pin_road_m", "in_lot", "n_lot", "n_access", "best_p", "best_dist_pin_m", "pin_A", "has_good", "case"]
        f.write("\t".join(cols) + "\n")
        for s, v in by.items():
            st, c = sites[s], conf.get(s, {})
            v.sort(key=lambda x: -float(x["p_lodo"]))
            pin = (float(st["lat"]), float(st["lon"]))
            rr = idx.nearest_roads(*pin, radius_m=300, k=1)
            good = [x for x in v if x["good"] == "1"]
            case = "pin_ok" if v[0]["pin_A"] == "1" else ("good_first" if v[0]["good"] == "1" else
                                                          "good_not_first" if good else "no_good")
            rep["case"][case] += 1
            if case == "good_not_first":
                g, b = acc[good[0]["aid"]], acc[v[0]["aid"]]
                rep[case]["good farther from pin" if int(g["dist_pin_m"]) > int(b["dist_pin_m"]) else
                          "good closer to pin"] += 1
                rep[case]["same bucket" if g["conf_bucket"] == b["conf_bucket"] else "bucket " + b["conf_bucket"]
                          + " above " + g["conf_bucket"]] += 1
            if case == "no_good":
                E = ent.get(s)
                if not E:
                    rep[case]["no client entrance surveyed"] += 1
                else:
                    na = min(dist(*e, float(acc[x["aid"]]["lat"]), float(acc[x["aid"]]["lon"])) for e in E for x in v)
                    nr = min((idx.nearest_roads(*e, radius_m=300, k=1) or [(999,)])[0][0] for e in E)
                    rep[case]["nearest candidate " + ("< 30" if na < 30 else "30-100" if na < 100 else ">= 100")
                              + " m from entrance"] += 1
                    rep[case]["OSM road < 15 m from entrance" if nr < 15 else "no OSM road < 15 m"] += 1
                    rep[case]["stratum " + st["stratum"]] += 1
            row = [s, st["dept"], st["stratum"], st["category"], st["density"], c.get("n_src", ""), c.get("n_pos", ""),
                   c.get("spread_m", ""), c.get("pin", ""), c.get("pin_on_road", ""), round(rr[0][0]) if rr else 300,
                   int(s in in_lot), n_lot[s], len(v), v[0]["p_lodo"], acc[v[0]["aid"]]["dist_pin_m"], v[0]["pin_A"],
                   int(bool(good)), case]
            f.write("\t".join(map(str, row)) + "\n")
    print(json.dumps({k: dict(c.most_common()) for k, c in rep.items()}, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
