"""Health of each delivered version, phone model or vehicle, for the back office: is the new version worse than the one
before, and is one phone or one car worse than the others?"""

import statistics

GROUPS = ("version_code", "phone_model", "vehicle_profile")
TYPES = ["route_built", "search_quality", "app_exit", "crash", "download_error", "perf", "gfx_error", "obd_link"]


def percentile(values, share):
    if not values:
        return None
    v = sorted(values)
    return v[min(len(v) - 1, int(share * len(v)))]


def _ms(events, key):
    return [e["f"][key] for e in events if isinstance(e["f"].get(key), (int, float)) and not isinstance(e["f"].get(key), bool)]


def by_group(sessions, events, trips, key="version_code"):
    """One row per value of [key], newest version or most used first. Counts come with every rate: a rate over three
    sessions means little. Sessions that do not say it (level not shared) are left out."""
    rows = {}
    for s in sessions:
        r = rows.setdefault(s.get(key), {"sessions": [], "events": [], "trips": []})
        r["sessions"].append(s)
    value = {s["sid"]: s.get(key) for s in sessions}
    for name, items in (("events", events), ("trips", trips)):
        for i in items:
            if i["sid"] in value:
                rows[value[i["sid"]]][name].append(i)
    out = [{key: v, **_row(r)} for v, r in rows.items() if v is not None]
    return sorted(out, key=lambda r: -r[key] if key == "version_code" else -r["sessions"])


def _row(r):
    ss, trips = r["sessions"], r["trips"]
    kind = lambda t: [e for e in r["events"] if e["type"] == t]  # noqa: E731
    # A tester who shares navigation or energy but not the technical level sends no crash: counting their sessions as
    # crash-free would flatter the version. android_sdk is only sent with the technical level.
    tech = [s for s in ss if s.get("android_sdk")]
    ok = [s for s in tech if not s["n_crashes"]]
    ready = [e for e in kind("route_built") if e["f"].get("outcome") in ("ready", "navigating")]
    routes, searches = kind("route_built"), kind("search_quality")
    judged = [t for t in trips if t.get("error_energy_pts") is not None and t.get("evidence") != "simulated"]
    signed = [t["error_energy_pts"] for t in judged]
    errors = [abs(x) for x in signed]
    aa = [s for s in ss if s["n_aa"]]
    frames = sum(_ms(kind("perf"), "frames"))
    return {
        "app_version": ss[0].get("app_version"), "devices": len({s["device"] for s in ss}),
        "sessions": len(ss), "sessions_tech": len(tech),
        "crash_free": round(len(ok) / len(tech), 4) if tech else None,
        "anr": sum(1 for e in kind("app_exit") if e["f"].get("reason") == "ANR"),
        "routes": len(ready), "route_p50_ms": percentile(_ms(ready, "route_ms"), 0.5),
        "route_p95_ms": percentile(_ms(ready, "route_ms"), 0.95),
        "route_failed": sum(1 for e in routes if e["f"].get("outcome") == "failed"),
        "searches": len(searches), "search_p50_ms": percentile(_ms(searches, "first_ms"), 0.5),
        "search_p95_ms": percentile(_ms(searches, "first_ms"), 0.95),
        "search_empty": sum(1 for e in searches if e["f"].get("results") == 0),
        "search_first_rank": sum(1 for e in searches if e["f"].get("chosen_rank") == 1),
        "search_left": sum(1 for e in searches if e["f"].get("chosen_rank") is None),
        "search_reworded": sum(1 for e in searches if e["f"].get("reworded")),
        "download_errors": len(kind("download_error")),
        "trips": len(trips), "km": round(sum(t.get("distance_m") or 0 for t in trips) / 1000),
        "recalc_per_trip": round(sum(t.get("n_recalc") or 0 for t in trips) / len(trips), 2) if trips else None,
        "energy_trips": len(errors), "energy_abs_error_pts": round(statistics.fmean(errors), 2) if errors else None,
        "energy_bias_pts": round(statistics.fmean(signed), 2) if signed else None,
        "energy_measured": sum(1 for t in judged if t.get("evidence") == "measured"),
        "janky_share": round(sum(_ms(kind("perf"), "janky")) / frames, 3) if frames else None,
        "gfx_errors": len(kind("gfx_error")),
        "obd_lost": sum(1 for e in kind("obd_link") if e["f"].get("state") == "lost" and e["f"].get("moving")),
        "aa_sessions": len(aa), "aa_crashed": sum(1 for s in aa if s["n_crashes"]),
    }
