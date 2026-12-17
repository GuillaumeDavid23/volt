"""Analyses computed on demand from stored events (no cache: test volumes are small)."""

import statistics

from store import with_errors

GAP_MS = 45_000  # no power integration across a hole longer than this (app: MeasuredEnergyIntegrator.MAX_GAP_MS)
PAIR_MS = 2_000  # a voltage and a current further apart than this are not multiplied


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
        if typ == "energy_prediction" and _f(e, "soc_arrival_pct") is not None:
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
            contrib = e["f"].get("contrib") or {k: v for k, v in e["f"].items() if k.endswith("_wh")}
    integ = integrate_power(power_samples(events))
    final_error = None
    if soc and pred:
        final_error = round(pred[0][1] - soc[-1][1], 2) if pred[0][2] in ("initial", None, "snapshot") else None
    return {"soc": soc, "pred_arrival": pred, "pred_prudent": prudent, "consumption_wh_km": cons,
            "est_consumption_wh_km": est, "contrib": contrib, "integrated": integ, "first_pred_minus_last_soc": final_error}


def prediction_errors(trips, group_by=("vehicle", "engine_version")):
    """Per group: count, mean and median error in SoC points, mean relative error, share where the prudent bound held."""
    groups = {}
    for tr in trips:
        tr = with_errors(dict(tr)) if "error_pts" not in tr else tr
        if tr["error_pts"] is None:
            continue
        key = tuple(tr.get(g) or "?" for g in group_by)
        groups.setdefault(key, []).append(tr)
    out = []
    for key, rows in sorted(groups.items()):
        errs = [r["error_pts"] for r in rows]
        rel = [r["error_rel"] for r in rows if r["error_rel"] is not None]
        held = [r["prudent_held"] for r in rows if r["prudent_held"] is not None]
        out.append({**dict(zip(group_by, key)), "trips": len(rows), "mean_error_pts": round(statistics.fmean(errs), 2),
                    "median_error_pts": round(statistics.median(errs), 2),
                    "mean_abs_error_pts": round(statistics.fmean(abs(x) for x in errs), 2),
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
