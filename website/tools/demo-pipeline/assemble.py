#!/usr/bin/env python3
"""Assembles website/src/data/demo/demo.json from the engine outputs (see website/docs/DEMO_PIPELINE.md).

Inputs: the Kotlin step's results.json, the router's exports of the routes without stops (<work>/routes/<id>.json).
Nothing is computed here but presentation: subsets of the router's own points (Douglas-Peucker keeps original
vertices, the elevation keeps original profile points), sums of the router's segment lengths per road class,
rounding. No value is interpolated.

Usage: python3 -I assemble.py <trips.json> <work dir> <results.json> <out demo.json> <engine commit> <engine branch>
                              <towns.json> <release name> <maps version> <maps maker>
<towns.json> (stop_towns.py): commune of each station by IRVE id; a station missing from it gets no "town".
<maps maker>: who generated the .mwm files ("VoltNav", "Organic Maps"), for the notes and the attribution.
"""
import json
import math
import sys
from datetime import datetime, timezone

MAX_GEOM = 280
MAX_ELEV = 100
# contributionsWh (per-cause energy split of the final route) is kept for every result, zero causes left out (JSON
# budget, see DEMO_PIPELINE.md): the site explains each summer/winter difference with it.
COST_SOURCES = {"QualiCharge": "qualicharge", "prix déclaré": "declare", "prix habituel": "operateur",
                "prix indicatif VoltNav DC": "indicatif-dc", "prix indicatif VoltNav AC": "indicatif-ac"}


SAME_AS_MOTORWAY = {
    "noMotorway": "identique à l'itinéraire avec autoroutes (il n'en emprunte aucune)",
    "noToll": "identique à l'itinéraire avec autoroutes (il n'emprunte aucune route à péage)",
}


def cost_source(text):
    for prefix, code in COST_SOURCES.items():
        if text.startswith(prefix):
            return code
    return "inconnu"


def xy(lon, lat, lat0):
    k = math.pi / 180 * 6371000
    return lon * k * math.cos(lat0 * math.pi / 180), lat * k


def dp_indices(pts, tol):
    """Douglas-Peucker on planar points, returns kept indices (originals only)."""
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        ax, ay = pts[a]
        bx, by = pts[b]
        dx, dy = bx - ax, by - ay
        norm = math.hypot(dx, dy)
        best, bi = -1.0, -1
        for i in range(a + 1, b):
            px, py = pts[i]
            if norm == 0:
                d = math.hypot(px - ax, py - ay)
            else:
                d = abs(dy * px - dx * py + bx * ay - by * ax) / norm
            if d > best:
                best, bi = d, i
        if bi >= 0 and best > tol:
            keep[bi] = True
            stack.append((a, bi))
            stack.append((bi, b))
    return [i for i, k in enumerate(keep) if k]


def simplify(lonlat, max_points, start_tol=5.0):
    lat0 = sum(p[1] for p in lonlat) / len(lonlat)
    pts = [xy(p[0], p[1], lat0) for p in lonlat]
    tol = start_tol
    while True:
        idx = dp_indices(pts, tol)
        if len(idx) <= max_points:
            return [lonlat[i] for i in idx], tol
        tol *= 1.3


def r5(v):
    return round(v, 5)


def route_entry(route):
    prof = route["profile"]
    segs = route["segments"]
    lonlat = [[p[1], p[0]] for p in prof]
    # Consecutive duplicates (fake start edge) would make a zero-length baseline.
    dedup = [lonlat[0]] + [p for i, p in enumerate(lonlat[1:], 1) if p != lonlat[i - 1]]
    geom, tol = simplify(dedup, MAX_GEOM)
    total_km = prof[-1][2] / 1000
    # Elevation: original profile points closest to evenly spaced distances (no interpolation).
    elev = []
    if all(p[4] is not None for p in prof):
        j = 0
        for k in range(MAX_ELEV):
            target = prof[-1][2] * k / (MAX_ELEV - 1)
            while j + 1 < len(prof) and abs(prof[j + 1][2] - target) <= abs(prof[j][2] - target):
                j += 1
            pt = [round(prof[j][2] / 1000, 2), round(prof[j][4])]
            if not elev or elev[-1] != pt:
                elev.append(pt)
    mix = {"motorway": 0.0, "trunk": 0.0, "primary": 0.0, "secondary": 0.0, "other": 0.0}
    for i, (cls, _toll) in enumerate(segs):
        length = prof[i + 1][2] - prof[i][2]
        base = cls.replace("_link", "")
        mix[base if base in mix else "other"] += length
    total_m = sum(mix.values()) or 1
    toll_m = route["summary"]["toll_m"]
    return {
        "available": True,
        "distanceM": round(route["summary"]["distance_m"]),
        "driveS": round(route["summary"]["time_s"]),
        "tollKm": round(toll_m / 1000, 1),
        "tollStatus": "none" if toll_m == 0 else "unknown",
        "geometry": [[r5(p[0]), r5(p[1])] for p in geom],
        "geometryToleranceM": round(tol, 1),
        "elevation": elev,
        "roadMix": {k: round(v / total_m, 3) for k, v in mix.items()},
        "profilePoints": len(prof),
    }


def rnd(v, n=0):
    if v is None:
        return None
    return round(v, n) if n else int(round(v))


# Wording of a vehicle's parameters, from what EnergyParamsCatalog says about them (origin, sources). A partly
# published profile names what is estimated; only the Kona SX2 48 kWh is in that case (docs/volt/vehicles/KONA_SX2_48.md
# on the engine branch).
PARTLY_PUBLISHED_TEXT = {
    "hyundai-kona-sx2-48": (
        "paramètres publiés, surface frontale estimée, chauffage supposé résistif",
        "masse (1 690 kg) et coefficient de traînée Cd 0,27 publiés (ev-database, Hyundai) ; surface frontale estimée "
        "à 2,44 m² faute de valeur publiée (Cd·A ≈ {cda} m²) ; chauffage supposé résistif, car la pompe à chaleur "
        "dépend du pays et de la finition ; courbe de recharge prudente du catalogue (50 kW jusqu'à 80 %). "
        "Incertitude du modèle de 14 %, au lieu de 10 % pour des paramètres entièrement publiés",
    ),
}


def params_text(v):
    origin = v["paramsOrigin"]
    if origin == "PUBLISHED":
        return {"paramsNote": "paramètres physiques publiés (catalogue VoltNav EnergyParamsCatalog)"}
    if origin == "PARTLY_PUBLISHED":
        label, note = PARTLY_PUBLISHED_TEXT.get(
            v["id"], ("paramètres en partie estimés", "paramètres en partie publiés, le reste estimé (sources)"))
        return {"paramsLabel": label, "paramsNote": note.format(cda=f"{v['cdA']:.2f}".replace(".", ","))}
    return {
        "paramsLabel": "paramètres génériques",
        "paramsNote": "le moteur n'a pas de paramètres physiques propres à ce modèle : il utilise des valeurs par "
        "défaut de classe (aérodynamique, roulement, chauffage résistif), avec une incertitude élargie, comme "
        "l'application",
    }


def result_entry(r, towns):
    out = {k: r[k] for k in ("scenario", "route", "vehicle", "soc", "season", "status")}
    if r["status"] != "ok":
        out["reason"] = r["reason"]
        fc = r.get("firstCharger")
        if fc:
            # The app's own fallback (VoltTripInputs.firstCharger): charge first at this nearby fast charger.
            out["firstCharger"] = {
                "name": fc["name"], "operator": fc["operator"], "irveId": fc["irveId"],
                "lat": r5(fc["lat"]), "lon": r5(fc["lon"]), "powerKw": rnd(fc["powerKw"]),
                "roadKm": rnd(fc["roadKm"]), "arrivePct": rnd(fc["arrivePct"]),
            }
        return out
    if r["energyStatus"]["kind"] != "withinReserve":
        # Absent = withinReserve (the usual case); anything else is written and must be shown.
        out["energyStatus"] = {k: (rnd(v, 1) if isinstance(v, float) else v) for k, v in r["energyStatus"].items()}
    out.update({
        "distanceKm": rnd(r["distanceKm"], 1),
        "driveS": rnd(r["driveS"]),
        "chargeS": rnd(r["chargeS"]),
        "totalS": rnd(r["totalS"]),
        "energyKwh": rnd(r["energyKwh"], 1),
        "arrivalPct": rnd(r["arrivalPct"], 1),
        "arrivalPrudentPct": rnd(r["arrivalPrudentPct"], 1),
        "tollKm": rnd(r["tollKm"], 1),
    })
    out["stops"] = [{
        "name": s["name"],
        "operator": s["operator"],
        "irveId": s["id"],
        "lat": round(s["lat"], 4),
        "lon": round(s["lon"], 4),
        "routeKm": rnd(s["routeKm"]),
        "powerKw": rnd(s["powerKw"]),
        "arrivePct": rnd(s["arrivePct"]),
        "departPct": rnd(s["departPct"]),
        "chargeS": rnd(s["chargeS"]),
        "costEur": rnd(s["costEur"], 2),
        "costSource": cost_source(s["costSource"]),
        **({"town": towns[s["id"]]["town"]} if s["id"] in towns else {}),
    } for s in r["stops"]]
    c = r["costEur"]
    paid = c["paidOnTheWay"]
    # tolls and total: the engine's own (TollEngine, RouteCost.total); null while the toll is unknown or only partly
    # priced. 0 = the map has no tolled road on this route.
    out["costEur"] = {
        "energyUsed": rnd(c["energyUsed"], 2),
        "charging": rnd(paid, 2) if r["stops"] else 0.0,
        "tolls": rnd(c["tolls"], 2),
        "total": rnd(c["total"], 2),
    }
    if r["toll"]["kind"] in ("priced", "partial"):
        out["tollStatus"] = r["toll"]["kind"]
    if c["energyUsedMissing"]:
        out["costEur"]["energyUsedMissing"] = c["energyUsedMissing"]
    p = r["prediction"]
    if p:
        w = p["contributionsWh"]
        out["contributionsWh"] = {k.removesuffix("_wh"): rnd(v) for k, v in w.items() if rnd(v) != 0}
        out["prediction"] = {
            "centralKwh": rnd(p["centralKwh"], 1),
            "prudentKwh": rnd(p["prudentKwh"], 1),
            "uncertaintyPct": rnd(p["uncertaintyShare"] * 100, 1),
        }
    return out


def main():
    trips_path, work, results_path, out_path, commit, branch, towns_path, release, maps_version, maps_maker = sys.argv[1:11]
    towns = json.load(open(towns_path, encoding="utf-8"))
    maps = f"cartes {maps_maker} {maps_version}"
    trips = json.load(open(trips_path, encoding="utf-8"))
    res = json.load(open(results_path))
    meta = res["meta"]
    origin = trips["origin"]
    place = lambda p: {k: p[k] for k in ("name", "detail", "lat", "lon")}  # noqa: E731
    places = {origin["id"]: place(origin)}
    categories = []
    scenarios = []
    for c in trips["categories"]:
        categories.append({"id": c["id"], "label": c["label"], "description": c["description"],
                           "scenarios": [t["id"] for t in c["trips"]]})
        for t in c["trips"]:
            places[t["id"]] = place(t)
            variants = t.get("variants", ["motorway", "noMotorway"])
            routes = {}
            base = {v: json.load(open(f"{work}/routes/{t['id']}-{v}.json")) for v in variants}
            for v in variants:
                r = base[v]
                if r["code"] not in ("NoError", "HasWarnings"):
                    routes[v] = {"available": False, "reason": f"le routeur n'a pas trouvé d'itinéraire ({r['code']})"}
                elif v != "motorway" and "motorway" in base and \
                        [p[:2] for p in r["profile"]] == [p[:2] for p in base["motorway"].get("profile", [])]:
                    routes[v] = {"available": False, "reason": SAME_AS_MOTORWAY[v]}
                else:
                    routes[v] = route_entry(r)
            scenarios.append({"id": t["id"], "category": c["id"], "from": origin["id"], "to": t["id"],
                              "routes": routes, "basemap": f"basemap-{t.get('basemap', c['basemap'])}.json"})
    unavailable_routes = {(s["id"], v) for s in scenarios for v, r in s["routes"].items() if not r["available"]}
    results = [result_entry(r, towns) for r in res["results"] if (r["scenario"], r["route"]) not in unavailable_routes]
    vehicles = [{
        "id": v["id"],
        "name": v["name"],
        "usableKwh": v["usableKwh"],
        "massKg": v["massKg"],
        "dcPeakKw": v["dcPeakKw"],
        "maxAcKw": v["maxAcKw"],
        "paramsOrigin": v["paramsOrigin"],
        **params_text(v),
        "sources": v["paramSources"],
        "source": "catalogue VoltNav (VehicleProfile)",
    } for v in meta["vehicles"]]
    seasons = []
    for s in meta["seasons"]:
        summer = s["id"] == "summer"
        seasons.append({
            "id": s["id"],
            "label": "Été" if summer else "Hiver",
            "outsideC": s["outsideC"],
            "cabin": "climatisation" if summer else "chauffage (pompe à chaleur si le véhicule en a une)",
            "departure": s["departure"] + " (heure de Paris)",
            "note": "hypothèse de simulation : température constante sur tout le trajet, vent nul, sans pluie, "
                    "habitacle froid au départ",
        })
    demo = {
        "schema": 1,
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "engine": {
            "release": release,
            "commit": commit,
            "branch": branch,
            "energyEngineVersion": meta["energyEngineVersion"],
            "routingProfile": "fast (profil par défaut de l'application)",
            "mapsVersion": maps_version,
            "irvePackDate": meta["irvePackDate"],
            "irveStations": meta["irveStations"],
            "chargeTariffsDate": meta["chargeTariffsGenerated"],
            "plannerDefaults": meta["plannerDefaults"],
            "notes": [
                "Simulation hors ligne avec le vrai moteur VoltNav : routeur C++ d'Organic Maps/VoltNav "
                f"({maps}) et bibliothèque libs/ev, enchaînés comme l'écran de préparation de l'application.",
                "Météo : température fixe par saison, vent nul, pas de pluie ; ce sont des hypothèses, "
                "pas des prévisions.",
                "Batterie neuve, aucun apprentissage de consommation, préférences par défaut de l'application "
                "(réserve d'arrivée 15 %, marge en borne 10 %, recharge jusqu'à 90 % au plus, bornes de 40 kW et plus).",
                "Disponibilité des bornes inconnue : aucune donnée temps réel n'est utilisée, une borne proposée "
                "peut être occupée ou hors service.",
                "Durées de conduite : temps du routeur sans trafic. Durées de recharge : courbe de charge du "
                "catalogue, 5 min de branchement par arrêt comprises.",
                "Les distances et durées d'un résultat sont celles de l'itinéraire recalculé en passant par les "
                "bornes ; la géométrie affichée est celle de l'itinéraire sans arrêt.",
                "Coût (moteur TripCostEngine) : energyUsed = énergie consommée valorisée, la batterie de départ au prix "
                "domicile (EDF Tarif Bleu base, indicatif) puis l'énergie rechargée à son prix ; charging = somme "
                "payée aux bornes (tarif QualiCharge publié pour le point, sinon prix indicatif VoltNav AC 0,30 ou "
                "DC 0,60 €/kWh ; costSource par arrêt : qualicharge = tarif publié pour ce point à l'heure la moins chère, "
                "indicatif-dc ou indicatif-ac = prix indicatif VoltNav, inconnu). Péages (moteur "
                "TollEngine, comme l'application) : gares de péage lues sur la carte le long de l'itinéraire, "
                "rapprochées des barèmes embarqués (APRR et AREA seulement), classe 1, barème en vigueur à la date du "
                "calcul. tolls = 0 quand la carte ne donne aucune route à péage sur l'itinéraire, un montant "
                "seulement si toutes les gares sont reconnues et chiffrées, sinon null (prix inconnu : ces autoroutes "
                "relèvent surtout d'autres sociétés, A16, A1, A29, A10…) ; jamais de montant partiel. "
                "total = energyUsed + tolls, null dès que le péage est inconnu. La longueur à péage du routeur est "
                "donnée à part (tollKm).",
                f"Départ : {origin['name']}, {origin['detail']} ; arrivées : centres-villes. Lieux publics seulement, "
                "aucune adresse privée, aucune trace réelle, rien de la télémétrie.",
                "Variantes d'itinéraire : motorway = options de routage vides ; noMotorway = autoroutes évitées ; "
                "noToll = routes à péage évitées (présente seulement pour certains trajets). Mêmes options que les "
                "réglages de l'application.",
                "Répartition de l'énergie par cause (contributionsWh) : décomposition du moteur pour l'itinéraire final "
                "de chaque résultat ; une cause absente vaut 0.",
                "Commune d'une borne : celle dont le territoire contient les coordonnées IRVE de la borne (API "
                "Découpage administratif, geo.api.gouv.fr) ; absente si elle n'a pas pu être établie.",
                "La température fixe est transmise au moteur par son entrée météo (comme une prévision fraîche) : "
                "l'incertitude de l'arrivée prudente compte donc 4 % pour la météo, 10 % (paramètres publiés), "
                "14 % (paramètres en partie estimés) ou 18 % (valeurs de classe) pour le véhicule.",
            ],
        },
        "attribution": [
            "Itinéraires et fonds de carte : © les contributeurs d'OpenStreetMap (ODbL), "
            f"{maps}",
            "Bornes : base IRVE consolidée, transport.data.gouv.fr (Licence Ouverte 2.0)",
            "Tarifs de recharge : QualiCharge (DGEC), Licence Ouverte 2.0",
            "Côtes et cours d'eau à l'échelle de la France : Natural Earth (domaine public)",
        ],
        "origin": origin["id"],
        "places": places,
        "categories": categories,
        "vehicles": vehicles,
        "seasons": seasons,
        "socLevels": trips["socLevels"],
        "scenarios": scenarios,
        "results": results,
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(demo, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")


if __name__ == "__main__":
    main()
