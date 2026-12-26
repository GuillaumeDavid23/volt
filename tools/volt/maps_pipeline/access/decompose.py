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
  Dd the same oracle restricted to the pin and data-derived accesses;
  R  pre-registered rule on data-derived accesses: keep accesses with confidence >= --tau, drop those whose arrival
     from this direction is not found or critical, take the fastest of the rest; the pin when none is left;
  Rs the same rule on the surveyed accesses (diagnostic of the rule with good accesses).
Directions: a direction is "not computable" when no candidate at all arrives from that start (start-side
failure, documented per site in `dirs`); a chosen candidate that does not arrive is a failure. A site succeeds
with at least 3 computable directions, all at the entrance (historical campaign2.py rule); `s4*` columns give
the stricter 4/4 directions result.
Critical arrivals (counted per direction, all sites): fast road, across the opposite carriageway, wrong-way,
private or delivery road, barrier in the last metres, at a surveyed delivery entrance. `reg*` counts the
directions where a variant is critical while the pin is not.
A site succeeds when at least 3 directions arrive and every arriving direction meets the strict criterion
of campaign2.py (30 m from a surveyed customer/street entrance, or through a customer entrance into the
parking, never across the opposite carriageway).

Functional criterion (independent of the 30 m threshold): a direction succeeds when the arrival meets the
strict criterion, or when the legal route to a surveyed customer access from the same start passes within
15 m of the arrival, ends at that access, and carries no barrier, private road or wrong-way segment in
its last metres: the driver arriving there only has to carry on along the road to reach the entrance.

`sel_reasonR` says why rule R missed a good data candidate (below_tau, critical, not_fastest).
Failure causes (variants A, B and R, exclusive, in this order):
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
from campaign2 import WEAK_ROADS, BandedChecker, Checker, dist, no_access, seg_point_dist, xy  # noqa: E402

RESTRICTION = ("tail_private_or_delivery", "tail_against_oneway")
CRITICAL = {"arrival_fast_road", "crosses_opposite_carriageway", "tail_against_oneway", "arrival_private_or_delivery",
            "tail_private_or_delivery"}
VARIANTS = ("A", "B", "C", "R", "Rs")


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
    ap.add_argument("--data_kinds", default="gate", help="candidate kinds derived from data (variants B, R, Dd)")
    ap.add_argument("--tau", type=float, default=0.8, help="rule R: minimum access confidence")
    ap.add_argument("--tail_match", choices=("followed", "nearby"), default="followed",
                    help="ways checked in the last metres: followed by the route (default) or nearby (corpora 1-7)")
    ap.add_argument("--labels_out", help="TSV, one line per candidate and direction: arrival judgement and "
                    "critical findings (all sites, valid or not)")
    ap.add_argument("--r_select", choices=("fastest", "confidence"), default="fastest",
                    help="rule R among the kept accesses: fastest (corpus 7 PREREG) or highest confidence, then fastest")
    ap.add_argument("--kind_conf", default="", help="confidence per candidate kind, e.g. gate=0.48,survey=0.9 "
                    "(default: the run's confidence column)")
    a = ap.parse_args()

    data_kinds = tuple(a.data_kinds.split(","))
    kconf = dict((k, float(x)) for k, x in (p.split("=") for p in a.kind_conf.split(",") if p))

    def conf_of(run):
        return kconf.get(run["kind"], float(run.get("confidence") or 0))

    Checker.tail_match = a.tail_match
    banded = BandedChecker(pickle.load(open(a.context, "rb")))
    pins = {r["id"]: (float(r["lat"]), float(r["lon"])) for r in csv.DictReader(open(a.pins), delimiter="\t")}
    ent = collections.defaultdict(list)
    for r in csv.DictReader(open(a.entrances), delimiter="\t"):
        if r["lat"]:
            ent[r["id"]].append((r["kind"], (float(r["lat"]), float(r["lon"]))))
    ver = {r["id"]: r for r in csv.DictReader(open(a.verified), delimiter="\t")}
    strat, meta = {}, {}
    if a.corpus:
        for r in csv.DictReader(open(a.corpus), delimiter="\t"):
            strat[r["id"]] = r.get("stratum") or r.get("group") or r.get("category", "")
            meta[r["id"]] = (r.get("group", ""), r.get("dept", ""), r.get("density", ""))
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
    lab = open(a.labels_out, "w") if a.labels_out else None
    if lab:
        lab.write("id\tstatus\tkind\trank\tconfidence\tdir\tarrived\tstrict_ok\tentrance_m\troad\tcritical\tfindings\n")
    for sid, L in runs.items():
        if sid not in pins or sid not in ver:
            continue
        chk = banded.for_lat(pins[sid][0])
        place_ctx.clear()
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

        def okarr(ci, j):
            return j < len(L[ci]["arrivals"]) and L[ci]["arrivals"][j].get("status") == "Ok" \
                and bool(L[ci]["arrivals"][j].get("proj"))

        def critical(ci, j):
            """Critical findings of one arrival (unsafe or illegal), also for sites without a survey."""
            arr = L[ci]["arrivals"][j]
            if (ci, j) not in F:
                if sid not in place_ctx:
                    place_ctx[sid] = chk.place(pins[sid])
                F[(ci, j)] = chk.arrival(pins[sid], arr, place_ctx[sid])
            out = [x for x in F[(ci, j)] if x in CRITICAL or x.startswith("tail_barrier_")]
            liv = [dist(arr["proj"], p) for k, p in ent[sid] if k == "livraison"]
            cli = [dist(arr["proj"], p) for k, p in ent[sid] if k in ("client", "client?", "urbain")]
            if liv and min(liv) <= 30 and (not cli or min(cli) > 30):
                out.append("at_delivery_entrance")
            return out

        F = {}
        # A direction is not computable when no candidate at all arrives from that start (start-side failure).
        computable = [j for j in range(n) if any(okarr(ci, j) for ci in range(len(L)))]

        def choose(var, j):
            if var == "A":
                return 0
            if var in ("B", "C"):
                allowed = ("pin",) + data_kinds if var == "B" else ("pin", "survey")
                c = [ci for ci in range(len(L)) if kind[ci] in allowed and okarr(ci, j)]
                return min(c, key=lambda ci: L[ci]["arrivals"][j]["time_s"]) if c else 0
            # Pre-registered rule: reliability, then accessibility, then travel time; the pin otherwise.
            allowed = data_kinds if var == "R" else ("survey",)
            c = [ci for ci in range(len(L)) if kind[ci] in allowed and conf_of(L[ci]) >= a.tau
                 and okarr(ci, j) and not critical(ci, j)]
            if not c:
                return 0
            if a.r_select == "confidence":
                return max(c, key=lambda ci: (conf_of(L[ci]), -L[ci]["arrivals"][j]["time_s"]))
            return min(c, key=lambda ci: L[ci]["arrivals"][j]["time_s"])

        res, func, res4, crit, creg = {}, {}, {}, {}, {}
        for var in VARIANTS:
            oks, fok, arrived, all4, ncrit, nreg = [], [], 0, True, 0, 0
            for j in computable:
                ci = choose(var, j)
                if not okarr(ci, j):
                    oks.append(False)
                    fok.append(False)
                    all4 = False
                    continue
                cr = critical(ci, j)
                ncrit += bool(cr)
                if var != "A" and cr and okarr(0, j) and not critical(0, j):
                    nreg += 1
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
            res4[var] = res[var] and arrived == n and all4
            crit[var], creg[var] = ncrit, nreg
        for var, allowed in (("D", ("pin", "survey") + data_kinds), ("Dd", ("pin",) + data_kinds)):
            d_ok, arrived = [], 0
            for j in computable:
                js = [J.get((ci, j)) for ci in range(len(L)) if kind[ci] in allowed]
                js = [x for x in js if x is not None]
                if not js:
                    d_ok.append(False)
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

        # Why a good data candidate was not taken by rule R: confidence under --tau, critical arrival, or slower.
        good_data = [ci for ci in range(len(L)) if kind[ci] in data_kinds
                     and any(J.get((ci, j)) and J[(ci, j)][0] for j in computable)]
        sel_reason = ""
        if st == "entree" and res["Dd"] and not res["R"] and good_data:
            if all(conf_of(L[ci]) < a.tau for ci in good_data):
                sel_reason = "below_tau"
            elif all(any(critical(ci, j) for j in computable if okarr(ci, j)) for ci in good_data):
                sel_reason = "critical"
            else:
                sel_reason = "not_fastest"
        best_conf = max((conf_of(L[ci]) for ci in good_data), default="")

        conf = v.get("confidence", "")
        uncertain = conf == "basse" or (bool(kinds) and all(k in ("client?", "livraison") for k in kinds))
        only_urbain = bool(kinds) and not any(k in ("client", "client?") for k in kinds)
        if lab:
            for ci, r in enumerate(L):
                for j in range(n):
                    arrived = okarr(ci, j)
                    jd = J.get((ci, j))
                    arr = L[ci]["arrivals"][j] if j < len(L[ci]["arrivals"]) else {}
                    fs = chk.arrival(pins[sid], arr, place_ctx.setdefault(sid, chk.place(pins[sid]))) if arrived else []
                    em = "" if not jd or jd[2] is None else f"{jd[2]:.0f}"
                    lab.write(f"{sid}\t{st}\t{r['kind']}\t{r.get('rank', '')}\t{r.get('confidence', '')}\t{j}\t"
                              f"{int(arrived)}\t{'' if not jd else int(jd[0])}\t{em}\t{arr.get('road', '')}\t"
                              f"{','.join(critical(ci, j)) if arrived else ''}\t{','.join(fs)}\n")
        rows.append({
            "id": sid, "stratum": strat.get(sid, ""), "group": meta.get(sid, ("", "", ""))[0],
            "dept": meta.get(sid, ("", "", ""))[1], "density": meta.get(sid, ("", "", ""))[2], "status": st, "confidence": conf,
            "access": "urbain" if only_urbain else ("client?" if not any(k == "client" for k in kinds) else "client")
            if st == "entree" else "",
            **{v: int(res[v]) for v in VARIANTS + ("Dd", "D")},
            **{"f" + v: int(func[v]) for v in VARIANTS},
            **{"s4" + v: int(res4[v]) for v in VARIANTS},
            **{"crit" + v: crit[v] for v in VARIANTS},
            **{"reg" + v: creg[v] for v in VARIANTS if v != "A"},
            "dirs": f"{len(computable)}/{n}",
            "causeA": cause("A"), "causeB": cause("B"), "causeR": cause("R"), "sel_reasonR": sel_reason,
            "best_good_data_conf": best_conf if best_conf == "" else f"{best_conf:.2f}",
            "good_data_ranks": ",".join(str(L[ci].get("rank", "")) for ci in good_data), "uncertain": int(uncertain and st == "entree"),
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
    print("  strict     " + " ".join(f"{v} {sum(r[v] for r in valid)}" for v in VARIANTS + ("Dd", "D")))
    print("  4/4 dirs   " + " ".join(f"{v} {sum(r['s4' + v] for r in valid)}" for v in VARIANTS))
    print("  functional " + " ".join(f"{v} {sum(r['f' + v] for r in valid)}" for v in VARIANTS))
    print("  critical arrivals (all sites, directions) " + " ".join(
        f"{v} {sum(r['crit' + v] for r in rows)}" for v in VARIANTS) + " | regressions vs A " + " ".join(
        f"{v} {sum(r['reg' + v] for r in rows)}" for v in VARIANTS if v != "A"))
    nc = [r["id"] for r in rows if r["dirs"] != "4/4"]
    print(f"  directions not computable from the start: {len(nc)} sites {nc}")
    print(f"  rule R not taking a good data candidate: "
          f"{dict(collections.Counter(r['sel_reasonR'] for r in valid if r['sel_reasonR']))}")
    for v in ("A", "B", "R"):
        c = collections.Counter(r["cause" + v] for r in valid if r["cause" + v])
        u = sum(r["uncertain"] for r in valid if r["cause" + v])
        print(f"  causes {v}: {dict(c)}, of which uncertain survey {u}")


if __name__ == "__main__":
    main()
