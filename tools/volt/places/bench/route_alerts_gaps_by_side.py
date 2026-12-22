"""Gaps between stops per direction of travel, using the access computed by Maps on the routing graph (22/12).

python3 route_alerts_gaps_by_side.py ACCESS.tsv STOPS.tsv OUT.json REFS file.osm.pbf [...]
ACCESS = acces_par_sens_*.tsv of Maps (one line per stop and nearby carriageway, bearing, class direct/court/long).
STOPS = --stops export of route_alerts_coverage.py (power and CCS of IRVE stations).
A stop counts for a direction only when Maps classed it direct or court from a carriageway whose bearing matches that
direction (within 45 degrees). Chainage = projection on the reconstructed carriageway of that direction.
"""
import collections, csv, json, math, os, sys

sys.path.insert(0, os.path.dirname(__file__))
from route_alerts_coverage import H, chains, xy  # noqa: E402

LAT0 = 50.0


def bearing(x1, y1, x2, y2):
    return math.degrees(math.atan2(x2 - x1, y2 - y1)) % 360


def project(P, x, y):
    best, acc = None, 0.0
    for (x1, y1), (x2, y2) in zip(P, P[1:]):
        l = math.hypot(x2 - x1, y2 - y1)
        u = 0 if l == 0 else max(0, min(1, ((x - x1) * (x2 - x1) + (y - y1) * (y2 - y1)) / (l * l)))
        d = math.hypot(x - (x1 + u * (x2 - x1)), y - (y1 + u * (y2 - y1)))
        if best is None or d < best[0]:
            best = (d, acc + u * l, bearing(x1, y1, x2, y2))
        acc += l
    return best


def tsv(p):
    return list(csv.DictReader((x for x in open(p, encoding="utf-8") if not x.startswith("#")), delimiter="\t"))


def main():
    acc_p, stops_p, out_p, refs = sys.argv[1:5]
    refs = refs.split(",")
    h = H(set(refs))
    for f in sys.argv[5:]:
        h.apply_file(f, locations=True, idx="flex_mem")
    power = {(r["group"], r["source_id"], r["lat"], r["lon"]): r for r in tsv(stops_p)}
    rows = tsv(acc_p)
    res = {}
    for ref in refs:
        cs = sorted(chains([w for w in h.ways if w[0] == ref and w[3]]), key=len, reverse=True)
        dirs = []
        for pts in cs:
            P = [xy(a, b, LAT0) for a, b in pts]
            L = sum(math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(P, P[1:]))
            if L >= 50000:
                dirs.append((P, L))
        dirs = dirs[:2]
        out = []
        for P, L in dirs:
            ops = collections.defaultdict(set)
            for r in rows:
                if r["axis"] != ref or r["class"] not in ("direct", "court") or not r["bearing"]:
                    continue
                x, y = xy(float(r["lat"]), float(r["lon"]), LAT0)
                d, km, b = project(P, x, y)
                if d > 1000 or abs((float(r["bearing"]) - b + 180) % 360 - 180) > 45:
                    continue
                k = r["kind"]
                st = power.get((r["group"], r["source_id"], r["lat"], r["lon"]), {})
                kw = float(st.get("kw") or 0)
                ccs = st.get("ccs") == "True"
                pos = round(km / 1000, 1)
                if k.startswith("fuel_") or k == "osm_fuel":
                    ops["carburant"].add(pos)
                    if r["class"] == "direct":
                        ops["carburant_direct"].add(pos)
                if k == "irve" and ccs and kw >= 50:
                    ops["borne_ccs_50"].add(pos)
                if k == "irve" and ccs and kw >= 150:
                    ops["borne_ccs_150"].add(pos)
                    if r["class"] == "direct":
                        ops["borne_ccs_150_direct"].add(pos)
                if k in ("osm_toilets",) or "Toilettes" in st.get("services", ""):
                    ops["toilettes"].add(pos)
            s = {"length_km": round(L / 1000, 1)}
            for k in ("carburant", "carburant_direct", "borne_ccs_50", "borne_ccs_150", "borne_ccs_150_direct",
                      "toilettes"):
                c = sorted(ops[k])
                g = [b - a for a, b in zip(c, c[1:])]
                s[k] = {"n": len(c), "max_gap_km": round(max(g), 1) if g else None, "positions_km": c}
            out.append(s)
        res[ref] = out
    json.dump(res, open(out_p, "w"), ensure_ascii=False, indent=1)
    for ref, out in res.items():
        for s in out:
            print(ref, s["length_km"], {k: (v["n"], v["max_gap_km"]) for k, v in s.items() if isinstance(v, dict)})


if __name__ == "__main__":
    main()
