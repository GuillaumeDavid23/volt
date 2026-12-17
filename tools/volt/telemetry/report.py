"""Markdown technical reports for development agents and reviewers."""

import time

import analysis


def _iso(ms):
    return time.strftime("%Y-%m-%d %H:%M", time.localtime(ms / 1000)) if ms else "?"


def _table(rows, cols):
    if not rows:
        return "_aucune donnée_\n"
    out = "| " + " | ".join(cols) + " |\n|" + "---|" * len(cols) + "\n"
    for r in rows:
        out += "| " + " | ".join("" if r.get(c) is None else str(r.get(c)) for c in cols) + " |\n"
    return out


def session_report(s, events):
    e = analysis.energy(events)
    tr = analysis.track(events)["properties"]
    o = analysis.obd(events)
    crashes = [x for x in events if x["type"] == "crash" or (x["type"] == "app_exit" and x["f"].get("crash"))]
    md = "# Session %s\n\n" % s["sid"]
    md += "- Appareil : %s ; VoltNav %s (commit %s, %s)\n" % (s["device"], s.get("app_version"), s.get("commit_sha"),
                                                              s.get("build_type"))
    md += "- Véhicule (pseudonyme) : %s, profil %s, capacité utile %s kWh, moteur énergétique %s\n" % (
        s.get("vehicle"), s.get("vehicle_profile"), s.get("usable_kwh"), s.get("engine_version"))
    md += "- Téléphone : %s, Android SDK %s ; position : %s\n" % (s.get("phone_model"), s.get("android_sdk"), s.get("location"))
    md += "- Période : %s → %s ; %d événements ; fin : %s\n\n" % (_iso(s["first_ms"]), _iso(s["last_ms"]), s["n_events"],
                                                                  s.get("ended_reason") or "non reçue")
    md += "## Trajets\n\n" + _table(s.get("trips") or [], ["trip", "vehicle", "engine_version", "soc_start_pct",
                                                           "soc_pred_end_pct", "soc_end_pct", "error_pts", "n_recalc"])
    md += "\n## Énergie\n\n"
    md += "- Relevés de SoC : %d ; prévisions d'arrivée : %d\n" % (len(e["soc"]), len(e["pred_arrival"]))
    if e["soc"]:
        md += "- SoC premier / dernier : %s / %s %%\n" % (e["soc"][0][1], e["soc"][-1][1])
    if e["pred_arrival"]:
        md += "- Première prévision d'arrivée : %s %% (%s), dernière : %s %%\n" % (
            e["pred_arrival"][0][1], e["pred_arrival"][0][2], e["pred_arrival"][-1][1])
    md += "- Écart première prévision − dernier SoC mesuré : %s points (positif = trop optimiste)\n" % e["first_pred_minus_last_soc"]
    i = e["integrated"]
    md += "- Énergie intégrée (puissance mesurée, trous > 10 s exclus) : %s kWh consommés, %s kWh récupérés, %s s couverts, %s s de trous\n" % (
        i["kwh_used"], i["kwh_regen"], i["covered_s"], i["holes_s"])
    if e["contrib"]:
        md += "- Contributions du modèle (dernier relevé) : %s\n" % ", ".join("%s=%s" % kv for kv in e["contrib"].items())
    md += "\n## Parcours\n\n" + ", ".join("%s=%s" % kv for kv in tr.items()) + "\n"
    md += "\n## OBD2\n\n" + _table(o["links"], ["state", "reason", "when", "count"])
    md += "\n" + _table(o["signals"][:20], ["signal", "samples", "invalid", "unit", "trust"])
    md += "\n## Crashs (%d)\n\n" % len(crashes)
    for c in crashes:
        f = c["f"]
        md += "### %s %s\n\n```\n%s\n```\n\nDerniers événements :\n\n```\n%s\n```\n\n" % (
            _iso(c["t"]), f.get("exception") or f.get("reason"), (f.get("stack") or f.get("trace") or f.get("description") or "")[:6000],
            (f.get("breadcrumbs") or "")[-4000:])
    md += "\n_Données de test pseudonymisées ; estimations VoltNav ≠ mesures ; aucune validation sur route implicite._\n"
    return md


def global_report(store, since=None):
    trips = store.trips(limit=5000)
    md = "# Rapport de télémétrie VoltNav\n\n"
    md += "Généré le %s. Conservation : %d jours.\n\n" % (_iso(time.time() * 1000), store.retention_days)
    st = store.stats()
    md += "- Sessions %(sessions)d, trajets %(trips)d, événements %(events)d, crashs %(crashes)d, appareils actifs %(devices)d\n\n" % st
    md += "## Erreur de prévision par véhicule et moteur\n\nErreur = SoC prévu à l'arrivée − SoC réel (points ; positif = trop optimiste).\n\n"
    md += _table(analysis.prediction_errors(trips), ["vehicle", "engine_version", "trips", "mean_error_pts",
                                                     "median_error_pts", "mean_abs_error_pts", "mean_error_rel", "prudent_held_share"])
    md += "\n## Versions\n\n" + _table(analysis.versions(store.sessions(limit=1000), trips),
                                       ["app_version", "commit", "sessions", "crashes", "crashes_per_session", "errors",
                                        "aa_connections", "trips", "mean_error_pts"])
    crashes = store.crashes(50)
    groups = {}
    for c in crashes:
        g = groups.setdefault(c["signature"], {"signature": c["signature"], "count": 0, "last": c["t"],
                                               "kind": c["f"].get("exception") or c["f"].get("reason"),
                                               "versions": set()})
        g["count"] += 1
        g["versions"].add(c.get("app_version") or "?")
    rows = [{**g, "last": _iso(g["last"]), "versions": ", ".join(sorted(g["versions"]))} for g in groups.values()]
    md += "\n## Crashs (50 derniers, groupés)\n\n" + _table(rows, ["signature", "kind", "count", "last", "versions"])
    md += "\n## Trajets récents\n\n" + _table(trips[:30], ["trip", "vehicle", "engine_version", "app_version", "soc_start_pct",
                                                            "soc_pred_end_pct", "soc_end_pct", "error_pts", "distance_m"])
    return md
