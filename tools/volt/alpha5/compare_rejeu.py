"""Compare two results.json of the demo pipeline (before/after a planner change): Alpha 5 checklist of
PLANNER_AUDIT.md §14, with automated non-regression criteria (contre-expertise of 21/12).

Prints, per destination, the counts Guillaume asked for (former ROUTE_FAILED, unnecessary charges, raised
margins, plan passes as a computation cost, detours), then a verdict:

  1. Same parameters: the IRVE pack, seasons, vehicles and planner defaults of the two runs must be identical,
     otherwise the comparison is refused (exit 2). A different energy engine version is reported, not refused:
     it is what is being compared.
  2. Same combinations: a combination present on one side only is an error (missing case).
  3. Per combination, a regression is: a trip that worked and no longer does; one more charging stop; an arrival
     below the planner's minimum; a new unnecessary charge (arrival above 20 % after a stop); 10 % and 10 min
     longer in total; a detour 5 km longer; a former ROUTE_FAILED still failing. Plan passes doubling is a
     warning (cost, not result).
  4. Exceptions: a TSV (scenario, route, vehicle, soc, season, rule, reason) documents an accepted regression;
     it is reported as such and does not fail the run. An exception that matches nothing is reported too.

Exit code: 0 no unexplained regression, 1 regressions or missing cases, 2 the runs are not comparable.

Usage: compare_rejeu.py <before results.json> <after results.json> [--exceptions exceptions.tsv]
"""

import argparse
import json
import statistics
import sys

ROUTER_FAILED = "le routeur n'a pas construit"
USELESS_ARRIVAL_PCT = 20.0
LONGER_SHARE = 0.10
LONGER_MIN_S = 600
DETOUR_KM = 5.0
# Parameters that must be identical for the two runs to be compared.
SAME_META = ("irvePackHeader", "irvePackDate", "irveStations", "chargeTariffsGenerated", "seasons", "vehicles",
             "plannerDefaults")


def load(path):
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    rows = {(r["scenario"], r["route"], r["vehicle"], r["soc"], r["season"]): r for r in data["results"]}
    return data.get("meta", {}), rows


def raises(r):
    return sum(1 for line in r.get("engineLog", []) if line.startswith("route check short"))


def passes(r):
    return sum(1 for line in r.get("engineLog", []) if line.startswith("plan on"))


def ok(r):
    return r is not None and r["status"] == "ok"


def useless(r):
    return ok(r) and bool(r["stops"]) and r["arrivalPct"] > USELESS_ARRIVAL_PCT


def max_detour(r):
    return max((s.get("detourKm", 0.0) or 0.0 for s in r["stops"]), default=0.0) if ok(r) else 0.0


def router_failed(r):
    return r is not None and ROUTER_FAILED in r.get("reason", "")


def short(r):
    if r is None:
        return "-"
    if r["status"] != "ok":
        return "X " + r.get("reason", "")[:38]
    return "%dst %.0f%% %.2fh ch%.0fm r%d p%d" % (
        len(r["stops"]), r["arrivalPct"], r["totalS"] / 3600, r["chargeS"] / 60, raises(r), passes(r))


def summary(rows):
    good = [r for r in rows if ok(r)]
    detours = [s.get("detourKm", 0.0) or 0.0 for r in good for s in r["stops"]]
    return {
        "ok": len(good),
        "failed": len(rows) - len(good),
        "router_failed": sum(1 for r in rows if router_failed(r)),
        "stops": sum(len(r["stops"]) for r in good),
        "mean_total_min": statistics.mean(r["totalS"] for r in good) / 60 if good else 0.0,
        "useless": sum(1 for r in good if useless(r)),
        "raised": sum(1 for r in good if raises(r)),
        "passes": sum(passes(r) for r in rows),
        "max_detour_km": max(detours, default=0.0),
    }


def compare_meta(a, b):
    """(refusals, notes): differing parameters that forbid the comparison, and differences only reported."""
    refusals = [k for k in SAME_META if a.get(k) != b.get(k)]
    notes = []
    if a.get("energyEngineVersion") != b.get("energyEngineVersion"):
        notes.append("version du moteur énergétique : %s → %s" % (a.get("energyEngineVersion"),
                                                                  b.get("energyEngineVersion")))
    return refusals, notes


def regressions(x, y, min_arrival_pct):
    """Rules broken by the after side y of one combination against the before side x."""
    rules = []
    if router_failed(x) and not ok(y):
        rules.append("route_failed_toujours")
    if ok(x) and not ok(y):
        rules.append("plus_de_trajet")
    if not (ok(x) and ok(y)):
        return rules
    if len(y["stops"]) > len(x["stops"]):
        rules.append("arret_en_plus")
    if y["arrivalPct"] < min_arrival_pct:
        rules.append("arrivee_sous_minimum")
    if useless(y) and not useless(x):
        rules.append("recharge_inutile")
    if y["totalS"] - x["totalS"] > max(LONGER_MIN_S, LONGER_SHARE * x["totalS"]):
        rules.append("plus_long")
    if max_detour(y) - max_detour(x) > DETOUR_KM:
        rules.append("detour")
    return rules


def load_exceptions(path):
    """{(scenario, route, vehicle, soc, season, rule): reason} from a TSV with '#' comments."""
    if not path:
        return {}
    res = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if not line.strip() or line.startswith("#"):
                continue
            p = line.rstrip("\n").split("\t")
            if len(p) < 7 or not p[6].strip():
                sys.exit("exception sans raison : " + line.strip())
            res[(p[0], p[1], p[2], int(p[3]), p[4], p[5])] = p[6]
    return res


def verdict(meta_a, a, meta_b, b, exceptions):
    """Machine-readable outcome, printed by main and checked by the tests."""
    refusals, notes = compare_meta(meta_a, meta_b)
    missing_after = sorted(set(a) - set(b))
    missing_before = sorted(set(b) - set(a))
    min_arrival = float((meta_b.get("plannerDefaults") or {}).get("arrivalMinSocPercent", 0) or 0)
    failures, accepted, warnings, improvements = [], [], [], []
    used = set()
    for k in sorted(set(a) & set(b)):
        x, y = a[k], b[k]
        for rule in regressions(x, y, min_arrival):
            key = k + (rule,)
            if key in exceptions:
                used.add(key)
                accepted.append((k, rule, exceptions[key]))
            else:
                failures.append((k, rule))
        if ok(x) and ok(y) and passes(x) and passes(y) >= 2 * passes(x):
            warnings.append((k, "passes %d → %d" % (passes(x), passes(y))))
        if not ok(x) and ok(y):
            improvements.append(k)
    unused = sorted(set(exceptions) - used)
    if refusals:
        code = 2
    elif failures or missing_after or missing_before:
        code = 1
    else:
        code = 0
    return {
        "code": code, "refusals": refusals, "notes": notes, "missing_after": missing_after,
        "missing_before": missing_before, "failures": failures, "accepted": accepted, "warnings": warnings,
        "improvements": improvements, "unused_exceptions": unused,
    }


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("before")
    ap.add_argument("after")
    ap.add_argument("--exceptions")
    args = ap.parse_args(argv)
    (meta_a, a), (meta_b, b) = load(args.before), load(args.after)
    keys = sorted(set(a) | set(b), key=lambda k: (k[0], k[1], k[2], k[4], k[3]))
    print("Destination | côté | ok | échecs (routeur) | arrêts | durée moy. min | arrivée > 20 % après recharge |"
          " marges relevées | passes de plan | détour max km")
    for scenario in sorted({k[0] for k in keys}):
        for label, side in (("avant", a), ("après", b)):
            s = summary([r for k, r in side.items() if k[0] == scenario])
            print("%-12s | %-5s | %3d | %2d (%d) | %3d | %6.1f | %2d | %2d | %4d | %.1f" % (
                scenario, label, s["ok"], s["failed"], s["router_failed"], s["stops"], s["mean_total_min"],
                s["useless"], s["raised"], s["passes"], s["max_detour_km"]))
    print()
    print("Anciens ROUTE_FAILED (routeur) et leur état après :")
    for k in keys:
        if router_failed(a.get(k)):
            print("  ", k, "→", short(b.get(k)))
    print()
    print("Combinaisons changées (avant | après) ; st = arrêts, ch = recharge, r = relèvements, p = passes :")
    changed = 0
    for k in keys:
        x, y = short(a.get(k)), short(b.get(k))
        # Passes are a cost, not a result: a combination that only plans more often is reported in the table above.
        if x.rsplit(" p", 1)[0] != y.rsplit(" p", 1)[0]:
            changed += 1
            print("  %-10s %-9s %-8s %-6s %3d  %-44s | %s" % (k[0][:10], k[1][:9], k[2][-8:], k[4][:6], k[3], x, y))
    print("%d combinaisons sur %d changées" % (changed, len(keys)))

    v = verdict(meta_a, a, meta_b, b, load_exceptions(args.exceptions))
    print()
    print("VERDICT")
    for n in v["notes"]:
        print("  note :", n)
    if v["refusals"]:
        print("  COMPARAISON REFUSÉE, paramètres différents :", ", ".join(v["refusals"]))
    for k in v["missing_after"]:
        print("  cas manquant après :", k)
    for k in v["missing_before"]:
        print("  cas manquant avant :", k)
    for k, rule in v["failures"]:
        print("  RÉGRESSION %-22s %s | %s → %s" % (rule, k, short(a[k]), short(b[k])))
    for k, rule, reason in v["accepted"]:
        print("  exception documentée %-12s %s : %s" % (rule, k, reason))
    for key in v["unused_exceptions"]:
        print("  exception sans objet (plus de régression) :", key)
    for k, what in v["warnings"]:
        print("  coût de calcul :", k, what)
    print("  améliorations (échec → trajet) : %d" % len(v["improvements"]))
    print("  régressions non expliquées : %d, cas manquants : %d, code de sortie %d" % (
        len(v["failures"]), len(v["missing_after"]) + len(v["missing_before"]), v["code"]))
    return v["code"]


if __name__ == "__main__":
    sys.exit(main())
