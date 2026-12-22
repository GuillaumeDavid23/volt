"""Apply the frozen q3i access model to every access of a site list (valid or not). No ground truth read.

python3 q3i_score.py MODEL.json LOT_ACCESS.tsv PLACE_LOT.tsv SITES.tsv CONFIDENCE.tsv OSM.pkl OUT.tsv
Writes sid, aid, p for each access. Rule R (Maps): accesses with p >= 0.8, highest p then fastest, else the pin.
"""
import csv, json, math, os, pickle, sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(__file__))
from voltplaces import access as A  # noqa: E402
from q3i_features import road_between  # noqa: E402
from q3i_gain import features  # noqa: E402


def main():
    model_p, acc_p, plot_p, sites_p, conf_p, pkl, out = sys.argv[1:8]
    m = json.load(open(model_p))
    sites = {r["id"]: r for r in csv.DictReader(open(sites_p), delimiter="\t")}
    npos = {}
    for line in open(conf_p, encoding="utf-8"):
        if not line.startswith(("#", "sid\t")):
            f = line.rstrip("\n").split("\t")
            npos[f[0]] = int(f[4] or 0)
    in_lot = {r["sid"] for r in csv.DictReader(open(plot_p), delimiter="\t") if r["role"] == "contient_lieu"}
    osm = pickle.load(open(pkl, "rb"))
    idx = A.Index(osm)
    del osm
    pin_road = {}
    with open(out, "w") as f:
        f.write("sid\taid\tp\n")
        for r in csv.DictReader(open(acc_p), delimiter="\t"):
            s = r["sid"]
            if s not in sites:
                continue
            pin = (float(sites[s]["lat"]), float(sites[s]["lon"]))
            if s not in pin_road:
                rr = idx.nearest_roads(*pin, radius_m=300, k=1)
                pin_road[s] = rr[0][0] if rr else 300
            x = features(r, sites[s], pin_road[s], s in in_lot, npos.get(s, 1) <= 1,
                         road_between(idx, pin, (float(r["lat"]), float(r["lon"]))))
            z = m["intercept"] + sum(c * v for c, v in zip(m["coef"], x))
            f.write(f"{s}\t{r['aid']}\t{1 / (1 + math.exp(-z)):.3f}\n")


if __name__ == "__main__":
    main()
