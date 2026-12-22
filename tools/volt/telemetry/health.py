"""Health of each delivered version, for the back office: is the new one worse than the one before?"""

import statistics


def percentile(values, share):
    if not values:
        return None
    v = sorted(values)
    return v[min(len(v) - 1, int(share * len(v)))]


def _ms(events, key):
    return [e["f"][key] for e in events if isinstance(e["f"].get(key), (int, float)) and not isinstance(e["f"].get(key), bool)]


def by_version(sessions, events, trips):
    """One row per version code, newest first. Counts come with every rate: a rate over three sessions means little."""
    rows = {}
    for s in sessions:
        r = rows.setdefault(s.get("version_code"), {"sessions": [], "events": [], "trips": []})
        r["sessions"].append(s)
    sid_version = {s["sid"]: s.get("version_code") for s in sessions}
    for e in events:
        rows[e["version_code"]]["events"].append(e)
    for t in trips:
        if t["sid"] in sid_version:
            rows[sid_version[t["sid"]]]["trips"].append(t)
    out = [_row(vc, r) for vc, r in rows.items() if vc is not None]
    return sorted(out, key=lambda r: -r["version_code"])


def _row(vc, r):
    ss, trips = r["sessions"], r["trips"]
    kind = lambda t: [e for e in r["events"] if e["type"] == t]  # noqa: E731
    # A tester who shares navigation or energy but not the technical level sends no crash: counting their sessions as
    # crash-free would flatter the version. android_sdk is only sent with the technical level.
    tech = [s for s in ss if s.get("android_sdk")]
    ok = [s for s in tech if not s["n_crashes"]]
    ready = [e for e in kind("route_built") if e["f"].get("outcome") in ("ready", "navigating")]
    routes, searches = kind("route_built"), kind("search_quality")
    errors = [abs(t["error_energy_pts"]) for t in trips if t.get("error_energy_pts") is not None]
    signed = [t["error_energy_pts"] for t in trips if t.get("error_energy_pts") is not None]
    aa = [s for s in ss if s["n_aa"]]
    return {
        "version_code": vc, "app_version": ss[0].get("app_version"), "devices": len({s["device"] for s in ss}),
        "sessions": len(ss), "sessions_tech": len(tech),
        "crash_free": round(len(ok) / len(tech), 4) if tech else None,
        "anr": sum(1 for e in kind("app_exit") if e["f"].get("reason") == "ANR"),
        "routes": len(ready), "route_p50_ms": percentile(_ms(ready, "route_ms"), 0.5),
        "route_p95_ms": percentile(_ms(ready, "route_ms"), 0.95),
        "route_failed": sum(1 for e in routes if e["f"].get("outcome") == "failed"),
        "searches": len(searches), "search_p50_ms": percentile(_ms(searches, "first_ms"), 0.5),
        "search_p95_ms": percentile(_ms(searches, "first_ms"), 0.95),
        "search_empty": sum(1 for e in searches if e["f"].get("results") == 0),
        "download_errors": len(kind("download_error")),
        "trips": len(trips), "km": round(sum(t.get("distance_m") or 0 for t in trips) / 1000),
        "recalc_per_trip": round(sum(t.get("n_recalc") or 0 for t in trips) / len(trips), 2) if trips else None,
        "energy_trips": len(errors), "energy_abs_error_pts": round(statistics.fmean(errors), 2) if errors else None,
        "energy_bias_pts": round(statistics.fmean(signed), 2) if signed else None,
        "aa_sessions": len(aa), "aa_crashed": sum(1 for s in aa if s["n_crashes"]),
    }
