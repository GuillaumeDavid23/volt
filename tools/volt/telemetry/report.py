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
    md += "- Énergie intégrée (puissance mesurée, trous > 45 s exclus) : %s kWh consommés, %s kWh récupérés, %s s couverts, %s s de trous\n" % (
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


def global_report(store, since=None, classes=("real",)):
    trips = store.trips(limit=5000, classes=classes)
    md = "# Rapport de télémétrie VoltNav\n\n"
    md += "Généré le %s. Conservation : %d jours. Données : %s%s.\n\n" % (
        _iso(time.time() * 1000), store.retention_days, ", ".join(classes),
        "" if tuple(classes) == ("real",) else " (**contient des données non réelles**)")
    st = store.stats(classes)
    md += ("- Sessions %(sessions)d, trajets %(trips)d, événements %(events)d, crashs %(crashes)d, "
           "rapports de plantage natifs %(crash_reports)d, appareils actifs %(devices)d\n" % st)
    md += "- Sessions par origine (toutes) : %s\n\n" % (st["sessions_by_class"] or "aucune")
    md += "## Erreur de prévision par véhicule et moteur\n\n"
    md += ("- `error_pts` = SoC prévu à l'arrivée − SoC réel, trajets **sans recharge** arrivés à destination.\n"
           "- `error_energy_pts` = énergie consommée (départ + rechargé − arrivée) − énergie prévue au départ, en points, "
           "pour tout trajet arrivé, **recharges comprises**.\n"
           "- Positif = VoltNav trop optimiste. Un trajet interrompu n'a pas d'erreur (consommation partielle).\n\n")
    md += _table(analysis.prediction_errors(trips), ["vehicle", "engine_version", "trips", "trips_arrival", "mean_error_pts",
                                                     "mean_abs_error_pts", "trips_energy", "mean_error_energy_pts",
                                                     "prudent_held_share"])
    md += "\n## Évolution (trajets dans l'ordre)\n\n" + _table(analysis.error_trend(trips)[-30:], [
        "start_ms", "engine_version", "complete", "with_charges", "soc_start_pct", "soc_pred_end_pct",
        "soc_pred_prudent_pct", "soc_end_pct", "error_pts", "charged_pct", "pred_energy_pct", "used_pct", "error_energy_pts"])
    md += "\n## Consommation par type de trajet\n\n" + _table(analysis.by_trip_type(trips),
                                                              ["band", "trips", "km", "wh_per_km", "mean_error_pts"])
    md += "\n## Conditions des trajets\n\n" + _table(analysis.conditions(trips)[-30:], [
        "trip", "temp_c", "wind_mps", "speed_kmh", "climb_m", "distance_km", "wh_per_km", "error_pts"])
    md += "\n## Versions\n\n" + _table(analysis.versions(store.sessions(limit=1000, classes=classes), trips),
                                         ["app_version", "commit", "sessions", "crashes", "crashes_per_session", "errors",
                                          "aa_connections", "trips", "mean_error_pts"])
    groups = analysis.crash_groups(store.crashes(500, classes), store.crash_reports(500))
    md += "\n## Plantages groupés par signature\n\n" + _table(
        [{**g, "last": _iso(g["last_ms"])} for g in groups[:30]],
        ["signature", "kind", "count", "reports", "last", "versions", "detail"])
    md += "\nRapport natif complet : `GET /v1/crash-reports/{device}/{id}/text` ; tombstone brut : `.../tombstone.pb` " \
          "(symbolisation : `python3 tombstone.py fichier.pb --symbols <bibliothèques non strippées du build>`).\n"
    md += "\n## Trajets récents\n\n" + _table(trips[:30], ["trip", "vehicle", "engine_version", "app_version", "end_reason",
                                                            "soc_start_pct", "soc_pred_end_pct", "soc_end_pct", "error_pts",
                                                            "charges", "error_energy_pts", "distance_m"])
    md += "\n_Données de test pseudonymisées ; estimations VoltNav ≠ mesures ; aucune validation sur route implicite._\n"
    return md
