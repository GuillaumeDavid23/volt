#!/usr/bin/env python3
"""Decomposes destination failures on surveyed access corpora (diagnostic only, nothing is activated).

  decompose.py --cand cand.jsonl --pins pins_pin.tsv --context ctx.pkl --entrances corpus_entrances.tsv \
      --verified corpus_verified.tsv [--corpus corpus.tsv] --label c6 --out decomp-c6.tsv

--cand holds, for every site, the --reach runs of the Places pin (kind pin), of data-derived accesses
(kind gate: OSM parking gates) and of the surveyed customer accesses (kind survey), all from the same
four starts. Variants, per direction:
  A  pin alone;
  B  fastest arrival among pin and data-derived accesses;
  C  fastest arrival among pin and surveyed accesses;
  D  any computed candidate whose arrival is at the entrance (oracle, diagnostic only);
  Dd the same oracle restricted to the pin and data-derived accesses.
A site succeeds when at least 3 directions arrive and every arriving direction meets the strict criterion
of campaign2.py (30 m from a surveyed customer/street entrance, or through a customer entrance into the
parking, never across the opposite carriageway).

Functional criterion (independent of the 30 m threshold): a direction succeeds when the arrival meets the
strict criterion, or when the legal route to a surveyed customer access from the same start passes within
15 m of the arrival, ends at that access, and carries no barrier, private road or wrong-way segment in
its last metres: the driver arriving there only has to carry on along the road to reach the entrance.

Failure causes (variant A and B, exclusive, in this order):
  selection      a pin or data-derived candidate reaches the entrance (oracle Dd), the variant did not pick it;
  no_data_candidate  only a surveyed access reaches the entrance (no good candidate from data);
  graph          no car road open to the public within 15 m of every surveyed customer entrance in OSM,
                 or the route to the surveyed access is not found;
  restriction    the route to the surveyed access ends through a barrier, a private road or a one-way;
  segment        a car road exists at the entrance but the router stops on another segment (projection).
Each failure also carries `uncertain` when the survey confidence is low or only `client?` accesses exist."""

import argparse
import collections
import csv
import json
import os
import pickle
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import WEAK_ROADS, Checker, dist, no_access, seg_point_dist, xy  # noqa: E402

RESTRICTION = ("tail_private_or_delivery", "tail_against_oneway")


def status_of(entrances):
    if ":" not in entrances:
        return entrances
    kinds = {x.split(":")[0] for x in entrances.split(";")}
    return "entree" if kinds & {"client", "client?", "urbain"} else "autre"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cand", required=True)
    ap.add_argument("--pins", required=True)
    ap.add_argument("--context", required=True)
    ap.add_argument("--entrances", required=True)
    ap.add_argument("--verified", required=True)
    ap.add_argument("--corpus")
    ap.add_argument("--label", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--aisle_counts_as_parking", action="store_true")
    a = ap.parse_args()

    chk = Checker(pickle.load(open(a.context, "rb")))
    pins = {r["id"]: (float(r["lat"]), float(r["lon"])) for r in csv.DictReader(open(a.pins), delimiter="\t")}
    ent = collections.defaultdict(list)
    for r in csv.DictReader(open(a.entrances), delimiter="\t"):
        if r["lat"]:
            ent[r["id"]].append((r["kind"], (float(r["lat"]), float(r["lon"]))))
    ver = {r["id"]: r for r in csv.DictReader(open(a.verified), delimiter="\t")}
    strat = {}
    if a.corpus:
        for r in csv.DictReader(open(a.corpus), delimiter="\t"):
            strat[r["id"]] = r.get("stratum") or r.get("group") or r.get("category", "")
    runs = collections.defaultdict(list)
    for line in open(a.cand):
        try:
            r = json.loads(line)
        except json.JSONDecodeError:
            continue
        runs[r["id"]].append(r)

    place_ctx = {}

    def judge(sid, arr):
        """Strict criterion for one arrival: (ok, findings, entrance distance)."""
        if arr.get("status") != "Ok" or not arr.get("proj"):
            return None
        pin = pins[sid]
        if sid not in place_ctx:
            place_ctx[sid] = chk.place(pin)
        f = chk.arrival(pin, arr, place_ctx[sid])
        e = [dist(arr["proj"], p) for k, p in ent[sid] if k in ("client", "client?", "urbain")]
        T = [xy(*q) for q in arr.get("tail") or []]
        through = any(seg_point_dist(xy(*p), T[i], T[i + 1])[0] <= 15
                      for k, p in ent[sid] if k in ("client", "client?") for i in range(len(T) - 1))
        in_site = "parking_reached" in f or (a.aisle_counts_as_parking and arr.get("road") == "service-parking_aisle")
        ok = bool(e) and "crosses_opposite_carriageway" not in f and (min(e) <= 30 or (through and in_site))
        return ok, f, (min(e) if e else None)

    def on_way(arr, route):
        """Arrival lies on the last metres of the route to a surveyed access."""
        A = xy(*arr["proj"])
        T = [xy(*q) for q in route.get("tail") or []]
        return any(seg_point_dist(A, T[i], T[i + 1])[0] <= 15 for i in range(len(T) - 1))

    def car_road_near(p, r=15):
        d, road, _ = chk.roads.closest(xy(*p), r, lambda x: x["tags"].get("highway") not in WEAK_ROADS
                                       and not no_access(x["tags"]))
        return road is not None and d <= r

    rows = []
    for sid, L in runs.items():
        if sid not in pins or sid not in ver:
            continue
        v = ver[sid]
        st = status_of(v["entrances"])
        kinds = [k for k, _ in ent[sid]]
        pin = next(r for r in L if r["kind"] == "pin")
        n = len(pin["arrivals"])
        J = {}  # (candidate index, direction) -> judgement
        for ci, r in enumerate(L):
            for j, arr in enumerate(r["arrivals"]):
                J[(ci, j)] = judge(sid, arr) if st == "entree" else None
        kind = [r["kind"] for r in L]

        def pick(allowed, j):
            best = None
            for ci, r in enumerate(L):
                if kind[ci] in allowed and j < len(r["arrivals"]) and r["arrivals"][j].get("status") == "Ok":
                    if best is None or r["arrivals"][j]["time_s"] < L[best]["arrivals"][j]["time_s"]:
                        best = ci
            return best if best is not None else 0

        res = {}
        func = {}
        for var, allowed in (("A", ("pin",)), ("B", ("pin", "gate")), ("C", ("pin", "survey"))):
            oks, fok, arrived = [], [], 0
            for j in range(n):
                ci = pick(allowed, j)
                jd = J.get((ci, j))
                if jd is None:
                    continue
                arrived += 1
                oks.append(jd[0])
                arr = L[ci]["arrivals"][j]
                good = jd[0]
                if not good:
                    for si, r in enumerate(L):
                        if kind[si] != "survey" or j >= len(r["arrivals"]):
                            continue
                        sj = J.get((si, j))
                        if sj and sj[0] and not any(x.startswith("tail_barrier_") or x in RESTRICTION
                                                    for x in sj[1]) and on_way(arr, r["arrivals"][j]):
                            good = True
                            break
                fok.append(good)
            res[var] = st == "entree" and arrived >= 3 and all(oks)
            func[var] = st == "entree" and arrived >= 3 and all(fok)
        for var, allowed in (("D", ("pin", "gate", "survey")), ("Dd", ("pin", "gate"))):
            d_ok, arrived = [], 0
            for j in range(n):
                js = [J.get((ci, j)) for ci in range(len(L)) if kind[ci] in allowed]
                js = [x for x in js if x is not None]
                if not js:
                    continue
                arrived += 1
                d_ok.append(any(x[0] for x in js))
            res[var] = st == "entree" and arrived >= 3 and all(d_ok)

        arr_pin = [x for x in pin["arrivals"] if x.get("status") == "Ok" and x.get("proj")]
        spread = max((dist(x["proj"], y["proj"]) for x in arr_pin for y in arr_pin), default=0)
        jp = [J.get((0, j)) for j in range(n)]
        jp = [x for x in jp if x]
        pin_f = sorted({f for x in jp for f in x[1]})
        ent_m = min((x[2] for x in jp if x[2] is not None), default=None)
        clients = [p for k, p in ent[sid] if k in ("client", "client?", "urbain")]
        road_at_entrance = any(car_road_near(p) for p in clients)
        surv = [(ci, j) for ci in range(len(L)) if kind[ci] == "survey" for j in range(n)]
        surv_found = any(L[ci]["arrivals"][j].get("status") == "Ok" for ci, j in surv if j < len(L[ci]["arrivals"]))
        surv_restr = any(J.get((ci, j)) and any(x.startswith("tail_barrier_") or x in RESTRICTION
                                                 for x in J[(ci, j)][1]) for ci, j in surv)

        def cause(var):
            if st != "entree" or res[var]:
                return ""
            if res["Dd"]:
                return "selection"
            if res["D"]:
                return "no_data_candidate"
            if not road_at_entrance or (surv and not surv_found):
                return "graph"
            if surv_restr:
                return "restriction"
            return "segment"

        conf = v.get("confidence", "")
        uncertain = conf == "basse" or (bool(kinds) and all(k in ("client?", "livraison") for k in kinds))
        only_urbain = bool(kinds) and not any(k in ("client", "client?") for k in kinds)
        rows.append({
            "id": sid, "stratum": strat.get(sid, ""), "status": st, "confidence": conf,
            "access": "urbain" if only_urbain else ("client?" if not any(k == "client" for k in kinds) else "client")
            if st == "entree" else "",
            "A": int(res["A"]), "B": int(res["B"]), "C": int(res["C"]), "D": int(res["D"]), "Dd": int(res["Dd"]),
            "fA": int(func["A"]), "fB": int(func["B"]), "fC": int(func["C"]),
            "causeA": cause("A"), "causeB": cause("B"), "uncertain": int(uncertain and st == "entree"),
            "same_arrival": int(len(arr_pin) >= 3 and spread <= 5), "pin_entrance_m": "" if ent_m is None else
            f"{ent_m:.0f}", "pin_road": ";".join(sorted({x.get("road", "") for x in arr_pin})),
            "road_at_entrance": int(road_at_entrance), "pin_findings": ",".join(pin_f)})

    cols = list(rows[0].keys())
    with open(a.out, "w") as f:
        f.write("\t".join(cols) + "\n")
        for r in rows:
            f.write("\t".join(str(r[c]) for c in cols) + "\n")
    valid = [r for r in rows if r["status"] == "entree"]
    print(f"{a.label}: {len(rows)} sites, {len(valid)} valid, statuses "
          f"{dict(collections.Counter(r['status'] for r in rows))}")
    print("  strict    " + " ".join(f"{v} {sum(r[v] for r in valid)}" for v in ("A", "B", "C", "Dd", "D")))
    print("  functional " + " ".join(f"{v} {sum(r['f' + v] for r in valid)}" for v in "ABC"))
    for v in "AB":
        c = collections.Counter(r["cause" + v] for r in valid if r["cause" + v])
        u = sum(r["uncertain"] for r in valid if r["cause" + v])
        print(f"  causes {v}: {dict(c)}, of which uncertain survey {u}")


if __name__ == "__main__":
    main()
