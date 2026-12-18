# Données du démonstrateur (`demo.json`)

Produites par `website/tools/demo-pipeline/` à partir du vrai moteur VoltNav (routeur C++ hors ligne + `libs/ev`).
Méthode, versions et commandes : `website/docs/DEMO_PIPELINE.md`.
Le site ne calcule rien : il lit ce fichier. Une combinaison absente ou `"status": "unavailable"` = indisponible.

```jsonc
{
  "schema": 1,
  "generatedAt": "2026-12-18T15:00:00Z",
  "engine": {
    "commit": "89449aa6", "branch": "claude/project-thread-gm7j0x",
    "energyEngineVersion": "energy-2.0", "routingProfile": "fast (…)", "mapsVersion": "261110",
    "irvePackDate": "2026-12-15", "irveStations": 44480, "chargeTariffsDate": "2026-12-17",
    "plannerDefaults": { "arrivalMinSocPercent": 15, "stationMinSocPercent": 10, "maxChargeSocPercent": 90,
                         "minStationPowerKw": 40, "stopOverheadS": 300 },
    "notes": ["…hypothèses et limites, à afficher…"] },
  "attribution": ["© les contributeurs d'OpenStreetMap (ODbL) …", "Bornes : base IRVE consolidée … (Licence Ouverte 2.0)", "…"],
  "places": { "boufflers": { "name": "Boufflers", "detail": "centre du village (80150)", "lat": 50.258, "lon": 2.019 },
              "hesdin": {…}, "amiens": {…}, "royan": {…} },
  "vehicles": [ { "id": "peugeot-e208-2020", "name": "Peugeot e-208 (2020)", "usableKwh": 46.3, "massKg": 1530,
                  "dcPeakKw": 99, "maxAcKw": 7.4,
                  "paramsOrigin": "PUBLISHED",          // ou "CLASS_DEFAULT" : valeurs génériques, à signaler
                  "paramsNote": "…", "sources": ["…"], "source": "catalogue VoltNav (VehicleProfile)" } ],
  "seasons": [ { "id": "summer", "label": "Été", "outsideC": 28, "cabin": "climatisation",
                 "departure": "2026-07-15T09:00 (heure de Paris)", "note": "hypothèse de simulation …" },
               { "id": "winter", "label": "Hiver", "outsideC": 2, "cabin": "chauffage …", … } ],
  "socLevels": [20, 40, 60, 80, 100],
  "scenarios": [
    { "id": "royan", "from": "boufflers", "to": "royan",
      "routes": {
        "motorway": {                          // « autoroutes autorisées »
          "available": true,
          "distanceM": 710681, "driveS": 23872, // itinéraire SANS arrêt de recharge (routeur, sans trafic)
          "tollKm": 513.6,                       // longueur à péage selon la carte
          "tollStatus": "none|unknown",          // unknown = péage présent, prix non calculé
          "geometry": [[2.019, 50.258], …],      // [lon, lat], ≤ 400 sommets d'origine (Douglas-Peucker), 5 décimales
          "geometryToleranceM": 116.5,           // tolérance de simplification utilisée
          "elevation": [[0, 120], [3.57, 118], …], // [km, m], ≤ 200 points d'origine du profil (pas d'interpolation)
          "roadMix": { "motorway": 0.88, "trunk": 0.05, "primary": 0.05, "secondary": 0.0, "other": 0.01 },
          "profilePoints": 8567 },
        "noMotorway": { "available": false, "reason": "identique à l'itinéraire avec autoroutes …" } },
      "basemap": "basemap-royan.json" } ],
  "results": [
    // Une entrée par scénario × variante disponible × véhicule × niveau × saison.
    { "scenario": "royan", "route": "motorway", "vehicle": "peugeot-e208-2020", "soc": 60, "season": "winter",
      "status": "ok",
      "energyStatus": { "kind": "withinReserve" },  // ou { "kind": "belowReserve", "arrivalPct": 9.1,
                                                     //       "reservePct": 10, "atCharger": true } : à signaler
      "distanceKm": 716.4, "driveS": 24920,         // itinéraire recalculé EN PASSANT par les bornes
      "chargeS": 10784, "totalS": 35705,            // totalS = driveS + chargeS (branchement 5 min/arrêt inclus)
      "energyKwh": 168.1,                           // énergie centrale consommée sur le trajet
      "arrivalPct": 15.7, "arrivalPrudentPct": 8.4, // batterie à l'arrivée, centrale et prudente
      "tollKm": 511.3,
      "stops": [ { "name": "Relais de Maucomble", "operator": "TotalEnergies Charge Rapide",
                   "irveId": "FRHPCPNF080385", "lat": 49.6784, "lon": 1.33832,
                   "routeKm": 92, "powerKw": 300,     // puissance maximale déclarée dans l'IRVE
                   "arrivePct": 14, "arrivePrudentPct": 9, "departPct": 61, "chargeS": 1426,
                   "costEur": 14.1,
                   "costSource": "QualiCharge, tarif à l'acte publié …|prix indicatif VoltNav DC (…)|inconnu" } ],
      "costEur": { "energyUsed": 91.51,   // énergie consommée valorisée (TripCostEngine), voir engine.notes
                   "charging": 90.63,     // somme payée aux bornes
                   "tolls": null, "total": null },
      "contributionsWh": { "speed": 134986, "elevation": 15625, "regen": -19209, "aux": 6869, "temp": 19704,
                           "wind": 0, "weather": 0, "urban": 10169, "calibration": 0 },
      "prediction": { "centralKwh": 168.14, "prudentKwh": 186.25, "uncertaintyPct": 10.8, "paramsOrigin": "PUBLISHED" } },
    { "scenario": "royan", "route": "motorway", "vehicle": "peugeot-e208-2020", "soc": 20, "season": "summer",
      "status": "unavailable",
      "reason": "le planificateur ne trouve aucun plan … (NO_FEASIBLE_PLAN)",
      "firstCharger": { "name": "Tohmo", "operator": "Tohmo", "irveId": "…", "lat": 50.0973, "lon": 1.86914,
                        "powerKw": 300, "roadKm": 28, "arrivePct": 8 } }  // proposition de l'app « Recharger d'abord à … »
  ]
}
```

Fond de carte `basemap-<id>.json` : GeoJSON `FeatureCollection` avec `bbox`, `source`, `license`, `attribution`,
`processing`. Lignes `properties.kind` ∈ `motorway`, `trunk`, `primary`, `secondary`, `tertiary`, `rail`, `river`,
`coastline` (+ `name` pour les cours d'eau) ; points `kind` ∈ `city`, `town`, `village` avec `name`.

Règles : aucune valeur interpolée à la main, aucune borne inventée ; la disponibilité des bornes n'est jamais affirmée ;
ce qui manque reste `null` et le site l'écrit (« inconnu »). `contributionsWh` est la décomposition du moteur pour
l'itinéraire final (`speed` = roulement et air, `regen` négatif = récupération, `aux` = chauffage/climatisation et
auxiliaires, `temp` = effet de la température sur pneus, air et batterie, `urban` = ralentissements et relances) ;
leur somme ≈ `prediction.centralKwh` × 1000.
