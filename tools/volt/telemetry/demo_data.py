"""Synthetic records for tests and dashboard screenshots. SYNTHETIC: never presented as a road test."""

import math
import random


def session_records(sid="demo-1", start_ms=1766000000000, n=600, seed=1, pred_end=34.0, real_end=30.0, crash=False):
    rnd = random.Random(seed)
    seq = 0
    out = []

    def rec(t, typ, f):
        nonlocal seq
        seq += 1
        out.append({"id": "%s:%d" % (sid, seq), "sid": sid, "seq": seq, "t": t, "type": typ, "f": f})

    rec(start_ms, "session_start", {"app_version": "2026.12.17-90", "commit": "abcdef12", "build_type": "debug",
                                    "engine_version": "energy-2.0", "vehicle": "v1a2b3c4d5e6f708",
                                    "vehicle_profile": "peugeot_e208_2020", "usable_kwh": 46.3, "device_model": "SM-S948B",
                                    "android_sdk": 36, "location": "COARSE", "synthetic": True})
    trip = sid + "-t1"
    rec(start_ms + 1000, "trip_start", {"trip": trip, "soc_start_pct": 37.0, "soh_pct": 90.56, "usable_kwh": 46.3,
                                        "temp_c": 4.0, "distance_m": 32000})
    rec(start_ms + 1500, "energy_prediction", {"trip": trip, "soc_arrival_pct": pred_end, "soc_arrival_prudent_pct": pred_end - 3,
                                               "reason": "initial", "engine_version": "energy-2.0"})
    lat, lon, alt = 50.24, 1.98, 60.0
    for i in range(n):
        t = start_ms + 2000 + i * 3000
        frac = i / n
        lat += 0.0004 + rnd.uniform(-0.0001, 0.0001)
        lon += 0.0003 * math.sin(i / 40) + rnd.uniform(-0.0001, 0.0001)
        alt += math.sin(i / 25) * 1.5
        rec(t, "gps", {"lat": lat, "lon": lon, "alt_m": round(alt, 1), "speed_mps": 18 + 6 * math.sin(i / 30), "nav": True})
        soc = 37.0 - (37.0 - real_end) * frac
        if i % 2 == 0:
            p = 12 + 8 * math.sin(i / 15) + rnd.uniform(-2, 2)
            rec(t, "energy_sample", {"trip": trip, "soc_pct": round(soc, 1), "soc_source": "OBD2", "power_kw": round(p, 2),
                                     "consumption_wh_km": 170 + rnd.uniform(-20, 20), "est_consumption_wh_km": 125})
        if i % 20 == 0:
            rec(t, "energy_prediction", {"trip": trip, "soc_arrival_pct": pred_end - (pred_end - real_end) * frac,
                                         "reason": "periodic", "engine_version": "energy-2.0"})
            rec(t, "perf", {"frames": 600, "janky": rnd.randint(3, 30), "p95_ms": 14 + rnd.uniform(0, 8)})
            rec(t, "memory", {"pss_mb": 380 + rnd.uniform(0, 60)})
        if i == n // 2:
            rec(t, "obd_link", {"state": "lost", "reason": "timeout", "moving": True})
            rec(t + 5000, "obd_link", {"state": "connected", "reason": "", "moving": True})
            rec(t, "route_recalc", {"trip": trip, "reason": "off_route"})
        if i % 10 == 0:
            rec(t, "obd_sample", {"signal": "SOC", "value": round(soc, 1), "unit": "%", "trust": "APPROVED_BY_DRIVER"})
            rec(t, "obd_sample", {"signal": "BATTERY_TEMP_AVG", "value": None, "valid": False, "unit": "C", "trust": "UNVERIFIED"})
    end = start_ms + 2000 + n * 3000
    rec(end, "energy_contrib", {"trip": trip, "contrib": {"speed_wh": 3900, "elevation_wh": 250, "regen_wh": -600,
                                                          "weather_wh": 300, "aux_wh": 450, "temp_wh": 380}})
    rec(end, "trip_end", {"trip": trip, "soc_end_pct": real_end, "distance_m": 31500, "duration_ms": n * 3000,
                          "reason": "arrived"})
    if crash:
        rec(end + 1000, "crash", {"thread": "main", "exception": "java.lang.IllegalStateException", "message": "demo",
                                  "stack": "java.lang.IllegalStateException: demo\n\tat fr.hexoria.volt.app.Demo.run(Demo.kt:1)",
                                  "breadcrumbs": "1 gps speed_mps=20\n2 route_recalc reason=off_route"})
    rec(end + 2000, "session_end", {"reason": "stop", "sampled_out": 12})
    return out
