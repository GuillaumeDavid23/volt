# Données du démonstrateur (`demo.json`)

Produites par `website/tools/demo-pipeline/` à partir du vrai moteur VoltNav (routeur C++ hors ligne + `libs/ev`).
Méthode, versions et commandes : `website/docs/DEMO_PIPELINE.md`.
Le site ne calcule rien : il lit ce fichier. Une combinaison absente ou `"status": "unavailable"` = indisponible.

Deux fichiers de même schéma : `demo.json` (départ d'Amiens) et `demo-extra.json` (trajets partant d'ailleurs,
aujourd'hui Autheux → Le Havre, avec son propre `origin`, ses `places` et son fond de carte `basemap-normandie.json`).
Véhicules, saisons, niveaux et `engine` y sont identiques ; les `id` de scénario ne se recouvrent pas.

```jsonc
{
  "schema": 1,
  "generatedAt": "2026-12-18T15:00:00Z",
  "engine": {
    "release": "application, version candidate du 28/12/2026 (postérieure à l’Alpha 6.1 distribuée)", "commit": "7c289969", "branch": "claude/voltnav-611-candidate",
    "energyEngineVersion": "energy-2.1", "routingProfile": "fast (…)", "mapsVersion": "261226",
    "irvePackDate": "2026-12-27", "irveStations": 45424, "chargeTariffsDate": "2026-12-27",
    "plannerDefaults": { "arrivalMinSocPercent": 15, "stationMinSocPercent": 10, "maxChargeSocPercent": 90,
                         "minStationPowerKw": 40, "stopOverheadS": 300 },
    "notes": ["…hypothèses et limites, à afficher…"] },
  "attribution": ["© les contributeurs d'OpenStreetMap (ODbL) …", "Bornes : base IRVE consolidée … (Licence Ouverte 2.0)", "…"],
  "origin": "amiens",                         // départ public de tous les trajets (clé de places)
  "places": { "amiens": { "name": "Amiens", "detail": "gare d'Amiens, parvis (place Alphonse-Fiquet)",
                          "lat": 49.8906, "lon": 2.3075 },
              "abbeville": {…}, "beauvais": {…}, "saint-valery": {…}, "lille": {…}, "paris": {…}, "royan": {…},
              "annecy": {…} },                // lieux publics uniquement (gare, centres-villes)
  "categories": [                             // le visiteur choisit une catégorie, puis une destination
    { "id": "quotidien", "label": "Quotidien", "description": "…", "scenarios": ["abbeville", "beauvais"] },
    { "id": "weekend", "label": "Week-end", "description": "…", "scenarios": ["saint-valery", "lille", "paris"] },
    { "id": "vacances", "label": "Vacances", "description": "…", "scenarios": ["royan", "annecy"] } ],
  "vehicles": [ { "id": "peugeot-e208-2020", "name": "Peugeot e-208 (2020)", "usableKwh": 46.3, "massKg": 1530,
                  "dcPeakKw": 99, "maxAcKw": 7.4,
                  "paramsOrigin": "PUBLISHED",          // ou "PARTLY_PUBLISHED" / "CLASS_DEFAULT" : à signaler
                  "paramsLabel": "…",                   // si PARTLY_PUBLISHED ou CLASS_DEFAULT : libellé court
                  "paramsNote": "…", "sources": ["…"], "source": "catalogue VoltNav (VehicleProfile)" } ],
  "seasons": [ { "id": "summer", "label": "Été", "outsideC": 28, "cabin": "climatisation",
                 "departure": "2026-07-15T09:00 (heure de Paris)", "note": "hypothèse de simulation …" },
               { "id": "winter", "label": "Hiver", "outsideC": 2, "cabin": "chauffage …", … } ],
  "socLevels": [20, 40, 60, 80, 100],
  "scenarios": [
    { "id": "royan", "category": "vacances", "from": "amiens", "to": "royan",
      "routes": {
        "motorway": {                          // « autoroutes autorisées »
          "available": true,
          "distanceM": 652838, "driveS": 22216, // itinéraire SANS arrêt de recharge (routeur, sans trafic)
          "tollKm": 524.2,                       // longueur à péage selon la carte
          "tollStatus": "none|unknown",          // unknown = péage présent, prix non calculé
          "geometry": [[2.3075, 49.8906], …],    // [lon, lat], ≤ 280 sommets d'origine (Douglas-Peucker), 5 décimales
          "geometryToleranceM": 151.4,           // tolérance de simplification utilisée
          "elevation": [[0, 36], [6.57, 109], …], // [km, m], ≤ 100 points d'origine du profil (pas d'interpolation)
          "roadMix": { "motorway": 0.88, "trunk": 0.05, "primary": 0.05, "secondary": 0.0, "other": 0.01 },
          "profilePoints": 8567 },
        "noMotorway": { … },                   // ou { "available": false, "reason": "…" } si indisponible
        "noToll": { … }                        // « éviter les péages » : clé PRÉSENTE seulement pour lille, paris,
      },                                       // royan, annecy (demo.json) et le-havre (demo-extra.json)
      "basemap": "basemap-france.json" } ],   // fond de carte partagé : somme, nord ou france
  "results": [
    // Une entrée par scénario × variante disponible × véhicule × niveau × saison.
    { "scenario": "royan", "route": "motorway", "vehicle": "peugeot-e208-2020", "soc": 60, "season": "winter",
      "status": "ok",
      // energyStatus ABSENT = arrivée dans la réserve (cas courant). Sinon, à signaler :
      // "energyStatus": { "kind": "belowReserve", "arrivalPct": 9.1, "reservePct": 10, "atCharger": true },
      "distanceKm": 716.4, "driveS": 24920,         // itinéraire recalculé EN PASSANT par les bornes
      "chargeS": 10784, "totalS": 35705,            // totalS = driveS + chargeS (branchement 5 min/arrêt inclus)
      "energyKwh": 168.1,                           // énergie centrale consommée sur le trajet
      "arrivalPct": 15.7, "arrivalPrudentPct": 8.4, // batterie à l'arrivée, centrale et prudente
      "tollKm": 511.3,
      "stops": [ { "name": "Relais de Maucomble", "operator": "TotalEnergies Charge Rapide",
                   "irveId": "FRHPCPNF080385", "lat": 49.6784, "lon": 1.33832,
                   "routeKm": 92, "powerKw": 300,     // puissance maximale déclarée dans l'IRVE
                   "arrivePct": 14, "departPct": 61, "chargeS": 1426,   // lat/lon à 4 décimales
                   "costEur": 14.1,
                   "costSource": "qualicharge",       // qualicharge (tarif publié pour ce point) | declare (prix de la
                                                      // fiche IRVE, non daté) | operateur (prix habituel de
                                                      // l'opérateur) | indicatif-dc | indicatif-ac | inconnu
                   "town": "Maucomble" } ],           // commune dont le territoire contient le point IRVE ; ABSENTE si inconnue
      "costEur": { "energyUsed": 91.51,   // énergie consommée valorisée (TripCostEngine), voir engine.notes
                   "charging": 90.63,     // somme payée aux bornes
                   "tolls": null,         // péage du moteur (TollEngine) : 0 = aucune route à péage, montant si
                                          // toutes les gares sont chiffrées, null = prix inconnu
                   "total": null },       // energyUsed + tolls, null dès que tolls est null
      // "tollStatus": "partial",         // seulement si le moteur chiffre le péage ("priced") ou une partie
      //                                  // ("partial" : tolls reste null, jamais de minimum publié)
      "contributionsWh": { "speed": 134986, "elevation": 15625, "regen": -19209, "aux": 6869, "temp": 19704,
                           "urban": 10169 },
      // contributionsWh : pour chaque résultat « ok » (itinéraire final par les bornes) ; une cause nulle est omise (= 0)
      "prediction": { "centralKwh": 168.1, "prudentKwh": 186.3, "uncertaintyPct": 10.8 } },
    { "scenario": "annecy", "route": "motorway", "vehicle": "peugeot-e208-2020", "soc": 20, "season": "summer",
      "status": "unavailable",
      "reason": "le planificateur ne trouve aucun plan … (NO_FEASIBLE_PLAN)",
      "firstCharger": { … } }  // si présente : proposition de l'app « Recharger d'abord à … » (nom, borne, km)
  ]
}
```

Fond de carte `basemap-<id>.json` : GeoJSON `FeatureCollection` avec `bbox`, `source`, `license`, `attribution`,
`processing`. Lignes `properties.kind` ∈ `motorway`, `trunk`, `primary`, `secondary`, `tertiary`, `rail`, `river`,
`coastline` (+ `name` pour les cours d'eau) ; points `kind` ∈ `city`, `town`, `village` avec `name`.

Véhicules : `paramsOrigin` est l'origine donnée par `EnergyParamsCatalog` : `PUBLISHED` (paramètres physiques publiés
pour ce modèle, cas des deux e-208), `PARTLY_PUBLISHED` (publiés en partie, le reste estimé ou supposé prudemment :
cas du Kona depuis le moteur `be8d2328`, surface frontale estimée et chauffage supposé résistif) ou `CLASS_DEFAULT`
(valeurs génériques de classe ; plus aucun véhicule du jeu public). Hors `PUBLISHED`, `paramsLabel` donne le libellé
court que le site affiche dans le choix du véhicule et à côté de chacun de ses résultats, `paramsNote` le détail repris
dans les hypothèses.

Depuis le 28/12/2026 (moteur 6.1.1), ajouts compatibles avec `schema: 1` : variante `noToll` dans `routes` et dans
`results[].route` ; codes `declare` et `operateur` de `costSource` ; `costEur.tolls` et `costEur.total` chiffrés quand
le moteur les donne (dans les données actuelles : 0 et `energyUsed` pour les itinéraires sans route à péage, `null`
ailleurs) ; `tollStatus` sur un résultat ; fichier `demo-extra.json`.

Règles : aucune valeur interpolée à la main, aucune borne inventée ; la disponibilité des bornes n'est jamais affirmée ;
ce qui manque reste `null` et le site l'écrit (« inconnu »). `contributionsWh` est la décomposition du moteur pour
l'itinéraire final (`speed` = roulement et air, `regen` négatif = récupération, `aux` = chauffage/climatisation et
auxiliaires, `temp` = effet de la température sur pneus, air et batterie, `urban` = ralentissements et relances) ;
leur somme ≈ `prediction.centralKwh` × 1000.

Valeurs dérivées par le site (`src/lib/demo-core.ts`), uniquement de l'arithmétique sur ces champs :
consommation moyenne = `energyKwh / distanceKm × 100` ; écarts du comparateur = valeur hiver − valeur été du même
trajet, véhicule, niveau et variante (aucun écart si l'une des deux combinaisons n'est pas « ok ») ; nombre d'arrêts =
longueur de `stops` ; courbe de batterie = segments droits entre les points du moteur (départ `soc`, `arrivePct` et
`departPct` à `routeKm` de chaque arrêt, `arrivalPct` à `distanceKm`), sans point intermédiaire.
