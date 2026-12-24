"""Back-office figures: tester programme data joined with the aggregates of the telemetry service.

Nothing here shows where someone drove. Activity is summed over everyone who shares it, except in [profiles]: the
sheet of a tester who accepted one by name, with trips by day and no place (docs/volt/IDENTITY.md §5).
"""

from collections import Counter

from store import CATEGORIES, DAY_MS, Refused

HEALTH = "/v1/analysis/release-health"
# Per evidence too: an error against a level read in the car is not one against a level the driver typed.
ENERGY = "/v1/analysis/prediction-errors?group=vehicle_profile,app_version,evidence"
REPORT_KEYS = {"phones": "phone", "vehicles": "vehicle"}
MIN_SESSIONS, MIN_ROUTES, MIN_TRIPS = 20, 20, 8
# (key, sample key, minimum sample, higher is better, absolute change, relative change that is worth a look)
CHECKS = (
    ("crash_free", "sessions_tech", MIN_SESSIONS, True, 0.03, 0.0),
    ("route_p95_ms", "routes", MIN_ROUTES, False, 500, 0.25),
    ("search_p95_ms", "searches", MIN_ROUTES, False, 200, 0.25),
    ("energy_abs_error_pts", "energy_trips", MIN_TRIPS, False, 1.0, 0.25),
    ("recalc_per_trip", "trips", MIN_TRIPS, False, 0.5, 0.25),
)


def compare(new, old):
    """What got worse, better, or cannot be said yet, from [old] to [new]. Small samples are never called a change."""
    out = []
    for key, sample, least, higher, absolute, relative in CHECKS:
        a, b = old.get(key), new.get(key)
        if a is None or b is None:
            continue
        if min(old.get(sample) or 0, new.get(sample) or 0) < least:
            verdict = "too_few"
        else:
            worse = (a - b) if higher else (b - a)
            limit = max(absolute, relative * abs(a))
            verdict = "worse" if worse >= limit else "better" if -worse >= limit else "same"
        out.append({"key": key, "before": a, "now": b, "n": new.get(sample) or 0, "verdict": verdict})
    return out


def up_to_date(store, devices):
    """Phones on the newest version their channel offers them, among those a version is known for."""
    known = [(d["version_code"], store.newest(d["id"])) for d in devices]
    known = [(v, n) for v, n in known if v and n]
    return {"count": sum(1 for v, n in known if v >= n), "of": len(known)}


def overview(store, telemetry):
    now = store.clock()
    testers, devices = store.testers(), []
    for t in testers:
        devices += [d for d in t["devices"] if not d["revoked_ms"] and not t["suspended_ms"]]
    health = telemetry.read(HEALTH)
    reports = store.reports()
    return {
        "testers": sum(1 for t in testers if not t["suspended_ms"]),
        "devices": len(devices),
        "active_7d": sum(1 for d in devices if (d["last_seen_ms"] or 0) > now - 7 * DAY_MS),
        "invitations_open": sum(1 for i in store.invitations()
                                if not i["revoked_ms"] and i["expires_ms"] > now and i["uses"] < i["max_uses"]),
        "reports_new": sum(1 for r in reports if r["status"] == "new"),
        "reports_open": sum(1 for r in reports if r["status"] in ("new", "confirmed", "in_progress")),
        "up_to_date": up_to_date(store, devices),
        "versions": [{"version_code": v, "devices": n} for v, n in
                     sorted(Counter(d["version_code"] or 0 for d in devices).items(), reverse=True)],
        "telemetry": health is not None,
        "shared": None if health is None else {k: sum(h[k] for h in health) for k in ("sessions", "trips", "km")},
        "latest": health[0] if health else None,
        "changes": compare(health[0], health[1]) if health and len(health) > 1 else [],
    }


def _sheets(telemetry, clients, detail=False):
    """{telemetry client: sheet}; None when the telemetry is away."""
    if not clients:
        return {}
    rows = telemetry.read("/v1/analysis/sheets?clients=%s%s" % (",".join(sorted(clients)), "&detail=1" if detail else ""))
    return None if rows is None else {r["client"]: r for r in rows}


def _person(t, phones, sheets):
    shown = [{"platform": p["platform"], "installed": p["version_code"],
              **{k: v for k, v in sheets[p["telemetry_client"]].items() if k != "client"}} for p in phones if p["telemetry_client"] in sheets]
    return shown and {"id": t["id"], "name": t["username"] or t["name"], "group": t["grp"], "phones": shown}


def profiles(store, telemetry):
    """Testers who agreed to a sheet by name. The others are only counted."""
    phones = {}
    for p in store.sharing_phones():
        phones.setdefault(p["tester"], []).append(p)
    sheets = _sheets(telemetry, [p["telemetry_client"] for ps in phones.values() for p in ps])
    testers = [t for t in store.testers() if not t["suspended_ms"]]
    rows = [p for p in (_person(t, phones.get(t["id"], []), sheets or {}) for t in testers) if p]
    return {"telemetry": sheets is not None, "rows": rows, "others": len(testers) - len(rows)}


def profile(store, telemetry, tid):
    t = next((t for t in store.testers() if t["id"] == tid), None)
    if not t:
        raise Refused("not_found", 404)
    phones = [p for p in store.sharing_phones() if p["tester"] == tid]
    sheets = _sheets(telemetry, [p["telemetry_client"] for p in phones], detail=True)
    if sheets is None:
        raise Refused("telemetry_unreachable", 503)
    person = _person(t, phones, sheets)
    if not person:
        raise Refused("not_shared", 409)
    return {**person, "reports": [{k: r[k] for k in ("category", "status", "comment", "version_code", "received_ms")}
                                  for r in store.reports() if r["tester"] == tid]}


def releases(store, telemetry):
    health = {h["version_code"]: h for h in telemetry.read(HEALTH) or []}
    installed = Counter(d["version_code"] for t in store.testers() for d in t["devices"]
                        if not d["revoked_ms"] and not t["suspended_ms"])
    active = [store.device(d["id"]) for t in store.testers() for d in t["devices"] if not d["revoked_ms"] and not t["suspended_ms"]]
    codes = sorted({r["version_code"] for r in store.releases()} | set(health), reverse=True)
    out = []
    for i, vc in enumerate(codes):
        r = store.release(vc)
        older = next((health[c] for c in codes[i + 1:] if c in health), None)
        out.append({
            "version_code": vc, "release": r, "installed": installed.get(vc, 0), "health": health.get(vc),
            "reaches": sum(1 for d in active if store.offered(d, vc)) if r else None, "devices": len(active),
            "changes": compare(health[vc], older) if vc in health and older else [],
        })
    return {"telemetry": telemetry.read(HEALTH) is not None, "groups": sorted({t["grp"] for t in store.testers()}), "rows": out}


def issues(store, telemetry):
    """Recurring problems: crashes by signature, reports by topic, and those seen again after their fix."""
    topics = {}
    for r in store.reports(limit=5000):
        key = (r["topic"], None if r["topic"] else r["category"])
        g = topics.setdefault(key, {"topic": r["topic"], "category": r["category"], "count": 0, "open": 0, "testers": set(), "versions": set(),
                                    "last_ms": 0, "fixed_in": None, "back": False, "_seen": []})
        g["count"] += 1
        g["open"] += r["status"] in ("new", "confirmed", "in_progress")
        g["testers"].add(r["tester"])
        g["last_ms"] = max(g["last_ms"], r["received_ms"])
        if r["version_code"]:
            g["versions"].add(r["version_code"])
            g["_seen"].append(r["version_code"])
        if r["fixed_in"]:
            g["fixed_in"] = max(g["fixed_in"] or 0, r["fixed_in"])
    rows = []
    for g in topics.values():
        g["back"] = bool(g["fixed_in"] and any(v >= g["fixed_in"] for v in g.pop("_seen")))
        g.pop("_seen", None)
        rows.append({**g, "testers": len(g["testers"]), "versions": sorted(g["versions"])})
    return {"topics": sorted(rows, key=lambda g: (-g["open"], -g["last_ms"])),
            "crashes": telemetry.read("/v1/analysis/crash-groups")}


def equipment(store, telemetry):
    """Phone models and vehicles, side by side: is a problem general, or that of one device?"""
    # The part of a report its author agreed to join: without it the report counts nowhere here.
    said = [r["context"] for r in store.reports(limit=5000)]
    out = {}
    for name, key in (("phones", "phone_model"), ("vehicles", "vehicle_profile")):
        rows = telemetry.read("/v1/analysis/health?group=" + key)
        count = Counter(c.get(REPORT_KEYS[name]) for c in said if isinstance(c, dict))
        out[name] = None if rows is None else [{**r, "name": r[key], "reports": count.get(r[key], 0)} for r in rows]
    return out


def energy(telemetry):
    rows = telemetry.read(ENERGY)
    return {"telemetry": rows is not None, "min_trips": MIN_TRIPS, "rows": rows or []}


def export(store, telemetry):
    """Technical report without a person in it: no name, id, comment, screenshot or context."""
    reports = store.reports(limit=5000)
    by = Counter((r["category"], r["status"]) for r in reports)
    return {
        "made_ms": store.clock(),
        "reports": [{"category": c, "status": s, "count": n} for (c, s), n in sorted(by.items())],
        "categories": list(CATEGORIES),
        "versions": telemetry.read(HEALTH),
        "crashes": telemetry.read("/v1/analysis/crash-groups"),
        "energy": telemetry.read(ENERGY),
    }
