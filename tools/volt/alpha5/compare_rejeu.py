"""Compare two results.json of the demo pipeline (before/after a planner change): Alpha 5 checklist of
PLANNER_AUDIT.md §14. Prints, per destination, what changed and the counts Guillaume asked for:
former ROUTE_FAILED, unnecessary charges (arrival above 20 % after a stop), raised margins, plan passes
(computation cost proxy), detours, then every combination that changed.

Usage: compare_rejeu.py <before results.json> <after results.json>
"""

import json
import statistics
import sys

ROUTER_FAILED = "le routeur n'a pas construit"


def load(path):
    with open(path, encoding="utf-8") as f:
        rows = json.load(f)["results"]
    return {(r["scenario"], r["route"], r["vehicle"], r["soc"], r["season"]): r for r in rows}


def raises(r):
    return sum(1 for line in r.get("engineLog", []) if line.startswith("route check short"))


def passes(r):
    return sum(1 for line in r.get("engineLog", []) if line.startswith("plan on"))


def useless(r):
    return r["status"] == "ok" and r["stops"] and r["arrivalPct"] > 20.0


def short(r):
    if r is None:
        return "-"
    if r["status"] != "ok":
        return "X " + r.get("reason", "")[:38]
    return "%dst %.0f%% %.2fh ch%.0fm r%d p%d" % (
        len(r["stops"]), r["arrivalPct"], r["totalS"] / 3600, r["chargeS"] / 60, raises(r), passes(r))


def summary(rows):
    ok = [r for r in rows if r["status"] == "ok"]
    detours = [s.get("detourKm", 0.0) for r in ok for s in r["stops"]]
    return {
        "ok": len(ok),
        "failed": len(rows) - len(ok),
        "router_failed": sum(1 for r in rows if ROUTER_FAILED in r.get("reason", "")),
        "stops": sum(len(r["stops"]) for r in ok),
        "mean_total_min": statistics.mean(r["totalS"] for r in ok) / 60 if ok else 0.0,
        "useless": sum(1 for r in ok if useless(r)),
        "raised": sum(1 for r in ok if raises(r)),
        "passes": sum(passes(r) for r in rows),
        "max_detour_km": max(detours, default=0.0),
    }


def main(before_path, after_path):
    a, b = load(before_path), load(after_path)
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
        r = a.get(k)
        if r and ROUTER_FAILED in r.get("reason", ""):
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


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
