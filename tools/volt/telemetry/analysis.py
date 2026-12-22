"""Analyses computed on demand from stored events (no cache: test volumes are small)."""

import statistics

from store import with_errors

GAP_MS = 45_000  # no power integration across a hole longer than this (app: MeasuredEnergyIntegrator.MAX_GAP_MS)
PAIR_MS = 2_000  # a voltage and a current further apart than this are not multiplied
SOC_RISE_PTS = 1.0     # a measured level rising by at least this between two readings counts as charging
CHARGE_MIN_PTS = 2.0   # an episode adding less than this is noise, not a charge


def _f(e, k):
    v = e["f"].get(k)
    return v if isinstance(v, (int, float)) and not isinstance(v, bool) else None


def track(events):
    """GeoJSON LineString of a session or trip from gps events (coarse unless precise consent)."""
    pts = [[e["f"]["lon"], e["f"]["lat"]] for e in events
           if e["type"] == "gps" and _f(e, "lat") is not None and _f(e, "lon") is not None]
    props = {"points": len(pts)}
    speeds = [_f(e, "speed_mps") for e in events if e["type"] == "gps" and _f(e, "speed_mps") is not None]
    if speeds:
        props["max_speed_kmh"] = round(max(speeds) * 3.6, 1)
        props["mean_speed_kmh"] = round(statistics.fmean(speeds) * 3.6, 1)
    alts = [_f(e, "alt_m") for e in events if e["type"] == "gps" and _f(e, "alt_m") is not None]
    if len(alts) > 1:
        props["climb_m"] = round(sum(max(0, b - a) for a, b in zip(alts, alts[1:])), 1)
        props["descent_m"] = round(sum(max(0, a - b) for a, b in zip(alts, alts[1:])), 1)
    return {"type": "Feature", "geometry": {"type": "LineString", "coordinates": pts}, "properties": props}


def integrate_power(samples):
    """Energy from (t_ms, power_kw) samples, trapezoids only between samples closer than GAP_MS.

    Returns consumed and regenerated kWh separately, plus the time covered and the time in holes, so a reader sees
    how much of the trip the figure actually measures.
    """
    used = regen = covered = holes = 0.0
    for (t0, p0), (t1, p1) in zip(samples, samples[1:]):
        dt = t1 - t0
        if dt <= 0:
            continue
        if dt > GAP_MS:
            holes += dt
            continue
        covered += dt
        e = (p0 + p1) / 2 * dt / 3_600_000  # kW * ms -> kWh
        if e >= 0:
            used += e
        else:
            regen -= e
    return {"kwh_used": round(used, 4), "kwh_regen": round(regen, 4), "covered_s": round(covered / 1000),
            "holes_s": round(holes / 1000)}


def power_samples(events):
    """(t, kW) from energy_sample.power_kw, else from voltage_v x current_a of one sample, else from obd_sample
    voltage and current pairs closer than PAIR_MS. Positive = drawn from the battery (app convention).

    An app that sends energy_sample without power_kw does not know the current sign yet (it sends raw_power_kw):
    nothing is integrated then, never the raw obd_sample current either."""
    out = []
    has_energy_samples = False
    for e in events:
        if e["type"] != "energy_sample":
            continue
        has_energy_samples = True
        p = _f(e, "power_kw")
        if p is None and _f(e, "voltage_v") is not None and _f(e, "current_a") is not None:
            p = _f(e, "voltage_v") * _f(e, "current_a") / 1000
        if p is not None:
            out.append((e["t"], p))
    if out or has_energy_samples:
        return out
    last_v = last_i = None
    for e in events:
        if e["type"] != "obd_sample":
            continue
        sig, val = str(e["f"].get("signal") or e["f"].get("pid") or "").lower(), _f(e, "value")
        if val is None:
            continue
        if "volt" in sig:
            last_v = (e["t"], val)
        elif "current" in sig or "amp" in sig:
            last_i = (e["t"], val)
        else:
            continue
        if last_v and last_i and abs(last_v[0] - last_i[0]) <= PAIR_MS:
            out.append((max(last_v[0], last_i[0]), last_v[1] * last_i[1] / 1000))
            last_v = last_i = None
    return out


def energy(events):
    """Series for the energy screen: measured SoC, predicted arrival SoC over time, consumption, contributions."""
    soc, pred, prudent, cons, est = [], [], [], [], []
    contrib = None
    for e in events:
        t, typ = e["t"], e["type"]
        if typ in ("energy_sample", "vehicle") and _f(e, "soc_pct") is not None:
            soc.append([t, _f(e, "soc_pct"), e["f"].get("soc_source") or e["f"].get("source")])
        if typ == "energy_prediction":
            # With charging stops ahead there is no central arrival level, but the prudent one may exist.
            if _f(e, "soc_arrival_pct") is not None:
                pred.append([t, _f(e, "soc_arrival_pct"), e["f"].get("reason")])
            if _f(e, "soc_arrival_prudent_pct") is not None:
                prudent.append([t, _f(e, "soc_arrival_prudent_pct")])
        elif typ == "vehicle" and _f(e, "arrival_pct") is not None:
            pred.append([t, _f(e, "arrival_pct"), "snapshot"])
        if typ == "energy_sample":
            if _f(e, "consumption_wh_km") is not None:
                cons.append([t, _f(e, "consumption_wh_km")])
            if _f(e, "est_consumption_wh_km") is not None:
                est.append([t, _f(e, "est_consumption_wh_km")])
        if typ == "energy_contrib":
            contrib = e["f"].get("contrib") or {k: v for k, v in e["f"].items()
                                                if k.endswith("_wh") and k not in ("predicted_wh", "prudent_wh")}
    integ = integrate_power(power_samples(events))
    final_error = None
    if soc and pred:
        final_error = round(pred[0][1] - soc[-1][1], 2) if pred[0][2] in ("initial", None, "snapshot") else None
    return {"soc": soc, "pred_arrival": pred, "pred_prudent": prudent, "consumption_wh_km": cons,
            "est_consumption_wh_km": est, "contrib": contrib, "integrated": integ, "first_pred_minus_last_soc": final_error}


def prediction_errors(trips, group_by=("vehicle", "engine_version")):
    """Per group: count, mean and median arrival error in SoC points (trips without charge), the energy error (all
    complete trips, charges included), mean relative error, share where the prudent bound held."""
    groups = {}
    for tr in trips:
        tr = with_errors(dict(tr)) if "error_pts" not in tr else tr
        if tr["error_pts"] is None and tr.get("error_energy_pts") is None:
            continue
        key = tuple(tr.get(g) or "?" for g in group_by)
        groups.setdefault(key, []).append(tr)
    out = []
    for key, rows in sorted(groups.items()):
        errs = [r["error_pts"] for r in rows if r["error_pts"] is not None]
        eerr = [r["error_energy_pts"] for r in rows if r.get("error_energy_pts") is not None]
        rel = [r["error_rel"] for r in rows if r["error_rel"] is not None]
        held = [r["prudent_held"] for r in rows if r["prudent_held"] is not None]
        mean = lambda xs: round(statistics.fmean(xs), 2) if xs else None  # noqa: E731
        out.append({**dict(zip(group_by, key)), "trips": len(rows), "trips_arrival": len(errs),
                    "mean_error_pts": mean(errs),
                    "median_error_pts": round(statistics.median(errs), 2) if errs else None,
                    "mean_abs_error_pts": mean([abs(x) for x in errs]),
                    "trips_energy": len(eerr), "mean_error_energy_pts": mean(eerr),
                    "mean_abs_error_energy_pts": mean([abs(x) for x in eerr]),
                    "mean_error_rel": round(statistics.fmean(rel), 3) if rel else None,
                    "prudent_held_share": round(sum(held) / len(held), 2) if held else None})
    return out


def performance(events):
    """Frame times, memory and graphics errors aggregated by app version."""
    by = {}
    for e in events:
        v = e.get("app_version") or "?"
        g = by.setdefault(v, {"app_version": v, "frames": 0, "janky": 0, "p95_ms": [], "pss_mb": [], "gfx_errors": 0,
                              "errors": 0})
        if e["type"] == "perf":
            g["frames"] += int(_f(e, "frames") or 0)
            g["janky"] += int(_f(e, "janky") or 0)
            if _f(e, "p95_ms") is not None:
                g["p95_ms"].append(_f(e, "p95_ms"))
        elif e["type"] == "memory" and _f(e, "pss_mb") is not None:
            g["pss_mb"].append(_f(e, "pss_mb"))
        elif e["type"] == "gfx_error":
            g["gfx_errors"] += 1
        elif e["type"] == "error":
            g["errors"] += 1
    out = []
    for g in by.values():
        out.append({"app_version": g["app_version"], "frames": g["frames"],
                    "janky_share": round(g["janky"] / g["frames"], 3) if g["frames"] else None,
                    "p95_frame_ms": round(statistics.median(g["p95_ms"]), 1) if g["p95_ms"] else None,
                    "pss_mb_max": max(g["pss_mb"]) if g["pss_mb"] else None,
                    "pss_mb_median": round(statistics.median(g["pss_mb"]), 1) if g["pss_mb"] else None,
                    "gfx_errors": g["gfx_errors"], "errors": g["errors"]})
    return sorted(out, key=lambda x: x["app_version"])


def obd(events):
    """Link events by state and reason (moving or parked), sample counts and trust per signal."""
    links, signals = {}, {}
    for e in events:
        f = e["f"]
        if e["type"] == "obd_link":
            key = (f.get("state") or "?", f.get("reason") or "", "moving" if f.get("moving") else "parked")
            links[key] = links.get(key, 0) + 1
        elif e["type"] == "obd_sample":
            sig = f.get("signal") or f.get("pid") or "?"
            s = signals.setdefault(sig, {"signal": sig, "samples": 0, "invalid": 0, "trust": {}, "unit": f.get("unit")})
            s["samples"] += 1
            if f.get("valid") is False or f.get("raw_ok") is False:
                s["invalid"] += 1
            tr = f.get("trust") or "?"
            s["trust"][tr] = s["trust"].get(tr, 0) + 1
    return {"links": [{"state": k[0], "reason": k[1], "when": k[2], "count": n} for k, n in sorted(links.items())],
            "signals": sorted(signals.values(), key=lambda s: -s["samples"])}


def versions(sessions, trips):
    """One row per app version: sessions, crashes, errors, Android Auto use, prediction error."""
    rows = {}
    for s in sessions:
        v = s.get("app_version") or "?"
        r = rows.setdefault(v, {"app_version": v, "commit": s.get("commit_sha"), "sessions": 0, "crashes": 0,
                                "errors": 0, "aa_connections": 0, "events": 0})
        r["sessions"] += 1
        r["crashes"] += s.get("n_crashes") or 0
        r["errors"] += s.get("n_errors") or 0
        r["aa_connections"] += s.get("n_aa") or 0
        r["events"] += s.get("n_events") or 0
    for e in prediction_errors(trips, ("app_version",)):
        rows.setdefault(e["app_version"], {"app_version": e["app_version"]}).update(
            {"trips": e["trips"], "mean_error_pts": e["mean_error_pts"], "mean_abs_error_pts": e["mean_abs_error_pts"]})
    for r in rows.values():
        r["crashes_per_session"] = round(r["crashes"] / r["sessions"], 2) if r.get("sessions") else None
    return sorted(rows.values(), key=lambda r: r["app_version"], reverse=True)


# ---- trips: figures that need several events (store.refresh_trips) --------------------------------------------------
def _measured_soc(events):
    """(t, %) battery levels that are measurements: estimates (`EST…` sources), simulated and typed
    values are left out (a corrected typed level would pass for a charge)."""
    out = []
    for e in events:
        f, typ = e["f"], e["type"]
        if typ in ("vehicle", "energy_sample", "energy_prediction") and _f(e, "soc_pct") is not None:
            src = str(f.get("soc_source") or f.get("source") or "")
            if any(w in src.upper() for w in ("EST", "SIM", "MANUAL")):
                continue
            out.append((e["t"], _f(e, "soc_pct")))
        elif typ == "obd_sample" and str(f.get("signal") or "").upper() in ("SOC", "SOC_DISPLAY") and _f(e, "value") is not None:
            if f.get("valid") is False or "SIM" in str(f.get("origin") or "").upper():
                continue
            out.append((e["t"], _f(e, "value")))
    out.sort()
    return out


def charges(soc):
    """Charging episodes in a measured level series: rises of at least SOC_RISE_PTS between readings, grouped while the
    level keeps rising; episodes under CHARGE_MIN_PTS are reading noise. Returns [(t_start, t_end, points)]."""
    eps, cur = [], None
    for (t0, a), (t1, b) in zip(soc, soc[1:]):
        rise = b - a
        if rise >= SOC_RISE_PTS:
            cur = [t0, t1, rise] if cur is None else [cur[0], t1, cur[2] + rise]
        elif rise < 0 and cur is not None:
            eps.append(cur)
            cur = None
    if cur is not None:
        eps.append(cur)
    return [tuple(e) for e in eps if e[2] >= CHARGE_MIN_PTS]


def trip_figures(trip, events):
    soc = _measured_soc(events)
    eps = charges(soc)
    charged = round(sum(e[2] for e in eps), 2)
    s, e = trip.get("soc_start_pct"), trip.get("soc_end_pct")
    integ = integrate_power(power_samples(events))
    tr = track(events)["properties"]
    d, dur = trip.get("distance_m"), trip.get("duration_ms")
    weather = [x for x in events if x["type"] == "weather"]
    temps = [_f(x, "temp_c") for x in weather if _f(x, "temp_c") is not None]
    winds = [_f(x, "wind_mps") for x in weather if _f(x, "wind_mps") is not None]
    return {
        "charges": len(eps),
        "charged_pct": charged,
        "consumed_pct": None if s is None or e is None else round(s + charged - e, 2),
        "used_kwh": integ["kwh_used"] if integ["covered_s"] else None,
        "regen_kwh": integ["kwh_regen"] if integ["covered_s"] else None,
        "measured_s": integ["covered_s"],
        "mean_speed_kmh": round(d / 1000 / (dur / 3_600_000), 1) if d and dur else tr.get("mean_speed_kmh"),
        "climb_m": tr.get("climb_m"),
        "wind_mps": round(statistics.fmean(winds), 1) if winds else None,
        "temp_obs_c": round(statistics.fmean(temps), 1) if temps else trip.get("temp_c"),
        "n_predictions": sum(1 for x in events if x["type"] == "energy_prediction" and x.get("trip") == trip.get("trip")),
    }


def predictions(events):
    """Every arrival forecast of a trip, in order: how the prediction moved during the drive."""
    return [{"t": e["t"], "reason": e["f"].get("reason"), "soc_pct": _f(e, "soc_pct"),
             "soc_arrival_pct": _f(e, "soc_arrival_pct"), "soc_arrival_prudent_pct": _f(e, "soc_arrival_prudent_pct"),
             "remaining_m": _f(e, "remaining_m"), "charge_stops": e["f"].get("charge_stops"),
             "in_trip_ratio": _f(e, "in_trip_ratio")}
            for e in events if e["type"] == "energy_prediction"]


TRIP_TREND_COLS = ("trip", "start_ms", "app_version", "engine_version", "vehicle", "complete", "with_charges",
                   "soc_start_pct", "soc_pred_end_pct", "soc_pred_prudent_pct", "soc_end_pct", "error_pts",
                   "pred_energy_pct", "used_pct", "error_energy_pts", "prudent_held", "charged_pct")


def error_trend(trips):
    """Trips in time order with the departure forecast (central, prudent), the reality and both errors."""
    return [{k: t.get(k) for k in TRIP_TREND_COLS} for t in sorted(trips, key=lambda t: t.get("start_ms") or 0)]


def road_band(speed_kmh):
    if speed_kmh is None:
        return None
    return "ville" if speed_kmh < 45 else "route" if speed_kmh < 80 else "voie rapide"


def conditions(trips):
    """One row per complete trip: conditions next to consumption and error, for the cold/wind/speed/relief charts."""
    out = []
    for t in trips:
        if t.get("complete") is False:
            continue
        err = t.get("error_pts") if t.get("error_pts") is not None else t.get("error_energy_pts")
        out.append({"trip": t["trip"], "start_ms": t.get("start_ms"), "engine_version": t.get("engine_version"),
                    "temp_c": t.get("temp_obs_c") if t.get("temp_obs_c") is not None else t.get("temp_c"),
                    "wind_mps": t.get("wind_mps"), "speed_kmh": t.get("mean_speed_kmh"), "climb_m": t.get("climb_m"),
                    "distance_km": round(t["distance_m"] / 1000, 1) if t.get("distance_m") else None,
                    "wh_per_km": t.get("wh_per_km"), "error_pts": err, "band": road_band(t.get("mean_speed_kmh"))})
    return out


def by_trip_type(trips):
    """Consumption and error per kind of road (mean speed band)."""
    groups = {}
    for r in conditions(trips):
        if r["band"] is None:
            continue
        groups.setdefault(r["band"], []).append(r)
    out = []
    for band in ("ville", "route", "voie rapide"):
        rows = groups.get(band) or []
        if not rows:
            continue
        whk = [r["wh_per_km"] for r in rows if r["wh_per_km"] is not None]
        err = [r["error_pts"] for r in rows if r["error_pts"] is not None]
        out.append({"band": band, "trips": len(rows), "km": round(sum(r["distance_km"] or 0 for r in rows), 1),
                    "wh_per_km": round(statistics.fmean(whk), 1) if whk else None,
                    "mean_error_pts": round(statistics.fmean(err), 2) if err else None})
    return out


def memory(events):
    """Per app version: Java heap, native heap and PSS (median, max), from the memory records."""
    by = {}
    for e in events:
        if e["type"] != "memory":
            continue
        g = by.setdefault(e.get("app_version") or "?", {"pss": [], "java": [], "native": []})
        for k, col in (("pss", "pss_mb"), ("java", "java_heap_mb"), ("native", "native_heap_mb")):
            if _f(e, col) is not None:
                g[k].append(_f(e, col))
    out = []
    for v, g in sorted(by.items()):
        row = {"app_version": v, "samples": len(g["pss"])}
        for k in ("pss", "java", "native"):
            xs = g[k]
            row[k + "_mb_median"] = round(statistics.median(xs), 1) if xs else None
            row[k + "_mb_max"] = round(max(xs), 1) if xs else None
        out.append(row)
    return out


def memory_series(events):
    """[t, pss, java, native] of one session, for its chart."""
    return [[e["t"], _f(e, "pss_mb"), _f(e, "java_heap_mb"), _f(e, "native_heap_mb")] for e in events
            if e["type"] == "memory"]


def android_auto(events):
    """Per app version: connections, time connected, disconnections without a matching connection (lost link) and
    crashes or abnormal exits while Android Auto was connected."""
    by, state = {}, {}
    for e in sorted(events, key=lambda x: (x["sid"], x["t"], x.get("seq") or 0)):
        v = e.get("app_version") or "?"
        g = by.setdefault(v, {"app_version": v, "sessions": set(), "connections": 0, "connected_s": 0.0,
                              "crashes_connected": 0, "unmatched_disconnects": 0})
        sid, typ = e["sid"], e["type"]
        if typ == "aa_connect":
            g["connections"] += 1
            g["sessions"].add(sid)
            state[sid] = e["t"]
        elif typ == "aa_disconnect":
            since = state.pop(sid, None)
            if since is None:
                g["unmatched_disconnects"] += 1
            else:
                g["connected_s"] += (e["t"] - since) / 1000
        elif (typ == "crash" or (typ == "app_exit" and e["f"].get("crash"))) and sid in state:
            g["crashes_connected"] += 1
    return [{**g, "sessions": len(g["sessions"]), "connected_s": round(g["connected_s"])} for g in by.values()]


def telemetry_cost(events):
    """What the telemetry itself costs, from its `queue` records: bytes and requests sent, CPU time of its threads."""
    by = {}
    for e in events:
        if e["type"] != "queue":
            continue
        g = by.setdefault(e.get("app_version") or "?", {"records": 0, "bytes_sent": 0, "requests": 0, "cpu_ms": 0,
                                                        "span_ms": [None, None]})
        f = e["f"]
        for k in ("bytes_sent", "requests", "cpu_ms"):
            if isinstance(f.get(k), (int, float)):
                g[k] += f[k]
        g["records"] += 1
        a, b = g["span_ms"]
        g["span_ms"] = [e["t"] if a is None else min(a, e["t"]), e["t"] if b is None else max(b, e["t"])]
    out = []
    for v, g in sorted(by.items()):
        hours = max((g["span_ms"][1] - g["span_ms"][0]) / 3_600_000, 1 / 60)
        out.append({"app_version": v, "kb_per_hour": round(g["bytes_sent"] / 1024 / hours, 1),
                    "requests_per_hour": round(g["requests"] / hours, 1),
                    "cpu_s_per_hour": round(g["cpu_ms"] / 1000 / hours, 2), "hours": round(hours, 2)})
    return out


def crash_groups(crashes, reports):
    """Crashes grouped by signature: Java crashes and exits from the records, native reports from crash_reports."""
    groups = {}
    for c in crashes:
        f = c["f"]
        g = groups.setdefault(c["signature"], {"signature": c["signature"], "kind": f.get("exception") or f.get("reason"),
                                               "count": 0, "first_ms": c["t"], "last_ms": c["t"], "versions": set(),
                                               "detail": (f.get("message") or f.get("description") or "")[:200],
                                               "reports": 0})
        g["count"] += 1
        g["first_ms"], g["last_ms"] = min(g["first_ms"], c["t"]), max(g["last_ms"], c["t"])
        g["versions"].add(c.get("app_version") or "?")
    for r in reports:
        t = r.get("exit_ms") or r.get("received_ms")
        g = groups.setdefault(r["signature"], {"signature": r["signature"], "kind": r.get("kind"), "count": 0,
                                               "first_ms": t, "last_ms": t, "versions": set(),
                                               "detail": (r.get("abort_message") or "")[:200], "reports": 0})
        g["reports"] += 1
        g["first_ms"], g["last_ms"] = min(g["first_ms"], t), max(g["last_ms"], t)
        g["versions"].add(r.get("app_version") or "?")
        if not g["detail"] and r.get("abort_message"):
            g["detail"] = r["abort_message"][:200]
    rows = [{**g, "versions": ", ".join(sorted(g["versions"]))} for g in groups.values()]
    return sorted(rows, key=lambda g: -g["last_ms"])
