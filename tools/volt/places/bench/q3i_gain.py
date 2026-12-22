"""q3i: probability that replacing the pin by an access is a GAIN (routed strict arrival and pin failing).

python3 q3i_gain.py LOT_ACCESS.tsv PLACE_LOT.tsv CORPUS7.tsv DECOMP.tsv GOOD.tsv CONFIDENCE.tsv OSM.pkl OUT_DIR
Labels from the Maps routed bench (corpus 7, now development): good = access with a strict routed arrival from at
least one direction; pin_A = the pin already succeeds. Features use only data available without ground truth.
Leave-one-department-out; selection = best access per site, acted on only if P(gain) >= threshold.
"""
import collections, csv, json, math, os, pickle, sys
import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import roc_auc_score

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(__file__))
from voltplaces import access as A  # noqa: E402
from q3i_features import road_between  # noqa: E402

INVALID = {"pin_faux", "non_identifie", "pas_client"}
# Category families known at run time (the corpus strata are sampling labels and are not used as features).
FAMILIES = [("irve:",), ("shop.mall",), ("food.hypermarket", "food.supermarket"), ("mobility.fuel",),
            ("shop.diy", "shop.furniture", "shop.garden", "shop.sports"), ("food.restaurant", "food.fast_food")]
BUCKETS = ["osm_topo_lt50", "osm_topo_50_100", "osm_topo_ge100", "osm_topo_restreint", "osm_parking_0.6",
           "osm_parking_0.7", "osm_road_0.4", "osm_road_0.3"]


def wil(k, n, z=1.96):
    if not n:
        return (0, 0)
    p = k / n
    den = 1 + z * z / n
    mid = (p + z * z / (2 * n)) / den
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / den
    return (round(mid - h, 2), round(mid + h, 2))


def features(r, site, pin_road_m, in_lot, single_source, rb):
    """Feature vector of one access (order = FEATURE_NAMES); only data available without ground truth."""
    return [float(v) for v in [r["conf_bucket"] == b for b in BUCKETS] + [rb, r["use"] == "restreint",
            r["dir"] == "sortie"] + [site["category"].startswith(f) for f in FAMILIES] + [
            site.get("density") == "urbain", site.get("density") == "rural", in_lot, min(pin_road_m, 300) / 100,
            single_source, min(int(r["dist_pin_m"]), 400) / 100]]


def main():
    acc_p, plot_p, sites_p, decomp_p, good_p, conf_p, pkl, out = sys.argv[1:9]
    os.makedirs(out, exist_ok=True)
    sites = {r["id"]: r for r in csv.DictReader(open(sites_p), delimiter="\t")}
    dec = {r["id"]: r for r in csv.DictReader(open(decomp_p), delimiter="\t")}
    good = {r["good_aid"] for r in csv.DictReader(open(good_p), delimiter="\t")}
    npos = {}
    for line in open(conf_p, encoding="utf-8"):
        if line.startswith("#") or line.startswith("sid\t"):
            continue
        f = line.rstrip("\n").split("\t")
        npos[f[0]] = int(f[4] or 0)
    in_lot = {r["sid"] for r in csv.DictReader(open(plot_p), delimiter="\t") if r["role"] == "contient_lieu"}
    osm = pickle.load(open(pkl, "rb"))
    idx = A.Index(osm)
    del osm
    valid = [s for s, d in dec.items() if d["status"] not in INVALID and d["A"] != ""]
    pin_road = {}
    for s in valid:
        la, lo = float(sites[s]["lat"]), float(sites[s]["lon"])
        rr = idx.nearest_roads(la, lo, radius_m=300, k=1)
        pin_road[s] = rr[0][0] if rr else 300
    rows = []
    for r in csv.DictReader(open(acc_p), delimiter="\t"):
        s = r["sid"]
        if s not in valid:
            continue
        pin = (float(sites[s]["lat"]), float(sites[s]["lon"]))
        g = r["aid"] in good
        pa = dec[s]["A"] == "1"
        rb = road_between(idx, pin, (float(r["lat"]), float(r["lon"])))
        x = features(r, sites[s], pin_road[s], s in in_lot, npos.get(s, 1) <= 1, rb)
        rows.append(dict(sid=s, dept=sites[s]["dept"], aid=r["aid"], good=int(g), pin_A=int(pa),
                         gain=int(g and not pa), x=x))
    X = np.array([r["x"] for r in rows])
    yg = np.array([r["gain"] for r in rows])
    yc = np.array([r["good"] for r in rows])
    per_site = collections.Counter(r["sid"] for r in rows)
    w = np.array([1 / per_site[r["sid"]] for r in rows])  # one site = one observation
    deps = sorted({r["dept"] for r in rows})
    res = {"features": BUCKETS + ["road_between", "restricted", "exit_only"] + ["|".join(f) for f in FAMILIES] +
           ["urbain", "rural", "pin_in_lot", "pin_road_100m", "single_source", "dist_pin_100m"],
           "sites_valid": len(valid), "sites_with_access": len(per_site), "accesses": len(rows),
           "pin_ok": sum(dec[s]["A"] == "1" for s in valid)}
    for target, y in (("gain", yg), ("access_good", yc)):
        p = np.zeros(len(rows))
        for d in deps:
            tr = np.array([r["dept"] != d for r in rows])
            m = LogisticRegression(max_iter=2000).fit(X[tr], y[tr], sample_weight=w[tr])
            p[~tr] = m.predict_proba(X[~tr])[:, 1]
        res[target] = {"auc": round(roc_auc_score(y, p, sample_weight=w), 3),
                       "brier": round(float(np.average((p - y) ** 2, weights=w)), 3), "select": {}}
        for t in (0.3, 0.5, 0.6, 0.7, 0.8, 0.9):
            best = {}
            for r, pp in zip(rows, p):
                if pp >= t and (r["sid"] not in best or pp > best[r["sid"]][0]):
                    best[r["sid"]] = (pp, r)
            gains = sum(1 for _, r in best.values() if r["good"] and not r["pin_A"])
            losses = sum(1 for _, r in best.values() if not r["good"] and r["pin_A"])
            res[target]["select"][t] = {"changed": len(best), "gains": gains, "losses": losses,
                                        "net": gains - losses, "precision_gain": wil(gains, len(best))}
        bins = []
        for lo, hi in ((0, .1), (.1, .3), (.3, .5), (.5, .7), (.7, .8), (.8, 1.01)):
            s = (p >= lo) & (p < hi)
            if s.sum():
                bins.append([lo, hi, int(s.sum()), round(float(w[s].sum()), 1),
                             round(float((y[s] * w[s]).sum() / w[s].sum()), 2), round(float(p[s].mean()), 2)])
        res[target]["bins"] = bins
        with open(f"{out}/scores_{target}_lodo.tsv", "w") as f:
            f.write("sid\taid\tdept\tp_lodo\tgood\tpin_A\n")
            for r, pp in zip(rows, p):
                f.write(f"{r['sid']}\t{r['aid']}\t{r['dept']}\t{pp:.3f}\t{r['good']}\t{r['pin_A']}\n")
        full = LogisticRegression(max_iter=2000).fit(X, y, sample_weight=w)
        res[target]["model_all_c7"] = {"intercept": round(float(full.intercept_[0]), 3),
                                       "coef": [round(float(c), 3) for c in full.coef_[0]]}
    json.dump(res, open(f"{out}/q3i_gain.json", "w"), indent=1)
    print(json.dumps(res, indent=1))


if __name__ == "__main__":
    main()
