"""Freeze meta.access_calibration from development corpus C6 only (C1-C5 entrances have no coordinates).

python3 access_calibration_build.py CORPUS6.tsv calib_*.json topo_*.json -o access_calibration.json
Inputs are the outputs of access_calibration_c6.py (q3g access table) and topo_calibration_c6.py (topology).
p = share of candidates within 30 m of a verified client entrance, on sites that have one; ci95 = Wilson.
"""
import argparse, csv, json, math, collections


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def wilson(k, n, z=1.96):
    if not n:
        return None
    p = k / n
    den = 1 + z * z / n
    mid = (p + z * z / (2 * n)) / den
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / den
    return [round(mid - h, 2), round(mid + h, 2)]


def topo_bucket(dp, restricted):
    if restricted:
        return "osm_topo_restreint"
    return "osm_topo_lt50" if dp < 50 else "osm_topo_50_100" if dp < 100 else "osm_topo_ge100"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("corpus6")
    ap.add_argument("inputs", nargs="+")
    ap.add_argument("-o", required=True)
    a = ap.parse_args()
    site = {r["id"]: (float(r["lat"]), float(r["lon"])) for r in csv.DictReader(open(a.corpus6), delimiter="\t")}
    b = collections.defaultdict(lambda: [0, 0])
    for path in a.inputs:
        for r in json.load(open(path)):
            if "cands" in r:  # topology rows (one per site)
                if r["pin_d"] is None:
                    continue
                la, lo = site[r["id"]]
                for c in r["cands"]:
                    k = topo_bucket(dist(la, lo, c["lat"], c["lon"]), c["restricted"])
                    b[k][0] += 1
                    b[k][1] += c["d"] <= 30
            else:  # q3g access table rows (one per candidate)
                k = f"osm_{r['kind']}_{r['conf']}"
                if r["d"] is None:
                    b[k]  # noqa: B018 (bucket exists, no client entrance to judge against)
                    continue
                b[k][0] += 1
                b[k][1] += r["d"] <= 30
    out = {"corpus": "C6 (dev), sites with a verified client entrance and OSM in the cloud", "criterion": "<= 30 m",
           "buckets": {k: {"n": n, "ok": ok, "p": round(ok / n, 2) if n else None, "ci95": wilson(ok, n)}
                       for k, (n, ok) in sorted(b.items())}}
    json.dump(out, open(a.o, "w"), indent=1, ensure_ascii=False)
    print(json.dumps(out["buckets"], ensure_ascii=False))


if __name__ == "__main__":
    main()
