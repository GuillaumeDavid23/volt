# Données précalculées du démonstrateur

Ce document décrit comment sont produits `website/src/data/demo/demo.json` et `basemap-{hesdin,amiens,royan}.json`,
avec quelles versions, quelles hypothèses et quelles limites. Le format est décrit dans
`website/src/data/demo/SCHEMA.md`.

Principe : **rien n'est calculé par le site ni par ce pipeline**. Les itinéraires viennent du routeur C++ de VoltNav
(cartes Organic Maps), l'énergie, les recharges et les coûts de la bibliothèque `android/libs/ev`, appelés dans le même
ordre que l'écran de préparation d'un trajet de l'application (`VoltTripPrep`). Le pipeline ne fait que brancher le
moteur, puis arrondir et alléger ce qu'il répond (sous-ensembles des points d'origine, sans interpolation).

## 1. Versions

| Élément | Version |
|---|---|
| Moteur | commit `89449aa6` (branche `claude/project-thread-gm7j0x`, candidate Alpha 4.5) |
| Moteur énergétique | `energy-2.0` (`EnergyEngine.VERSION`, modèle physique) |
| Profil de routage | `fast`, profil par défaut de l'application (`NavigationProfile.DEFAULT`, `kDefaultProfile`) |
| Cartes | Organic Maps `261110` (version de `data/countries.json`), 17 fichiers `.mwm` listés au §3 |
| Bornes | paquet embarqué `android/app/src/main/assets/volt/irve_stations.pack` : base IRVE consolidée, transport.data.gouv.fr, source modifiée le 2026-12-15, 44 480 stations (sha256 `cbc724365dd22989…`) |
| Tarifs de recharge | `assets/volt/charge_tariffs.tsv.gz`, QualiCharge (DGEC), généré le 2026-12-17 (sha256 `db38cb642fa15b4c…`) |
| Fond de carte France | Natural Earth 1:10m : coastline 5.0.0-pre9, rivers_lake_centerlines 5.0.0, rivers_europe 5.0.0 |
| Outils | Ubuntu 24.04, g++ 13.3, CMake 3.28.3 (Release), Qt 6.4.2 Core/Network (apt), JDK 21, Gradle 8.14.3, plugin Kotlin JVM 2.5.0, Python 3.13 + pyshp 3.2 |

## 2. Hypothèses de simulation (à afficher sur le site)

- **Départ** : Boufflers (80150), centre du village (50.258, 2.019), coordonnées déjà publiques dans les tests du dépôt.
  Arrivées : Hesdin place d'Armes (50.3735, 2.0379), Amiens hôtel de ville (49.8941, 2.2958), Royan centre
  (45.6240, −1.0290). Aucune trace réelle, rien de la télémétrie.
- **Variantes** : « autoroutes autorisées » = options de routage vides ; « éviter les autoroutes » =
  `RoutingOptions::Road::Motorway`, comme le réglage de l'application. Hesdin : les deux itinéraires sont identiques
  (point par point), la variante sans autoroute est donc marquée indisponible.
- **Véhicules** : les trois profils du catalogue VoltNav (`VehicleProfile.ALL`) : Peugeot e-208 (2020), Peugeot e-208
  51 kWh (2023+), Hyundai Kona Electric 48 kWh (2023+). **Seules les deux e-208 ont des paramètres physiques publiés
  dans `EnergyParamsCatalog`** ; il n'en existe pas de troisième. Le Kona reçoit, comme dans l'application, les
  valeurs par défaut de classe (`CLASS_DEFAULT` : Cd·A 0,72, chauffage résistif, incertitude 18 %) : `demo.json` le
  dit (`paramsOrigin`, `paramsNote`), le site doit le signaler.
- **Saisons** (hypothèses, pas des prévisions) : été 28 °C, départ le 15/07/2026 à 9 h ; hiver 2 °C, départ le
  15/01/2026 à 9 h (heure de Paris). Température constante sur tout le trajet, **vent nul**, pas de pluie. Elle est
  donnée au moteur par son entrée météo normale (un `WeatherField` : un point par échantillon `RouteWeatherPlan` et par
  heure, comme une prévision fraîche), donc incertitude météo de 4 % dans l'arrivée prudente. 28 °C déclenche la
  climatisation du modèle (au-delà de 24 °C), 2 °C le chauffage (pompe à chaleur des e-208).
- **Batterie** : neuve (capacité utile du catalogue), niveau de départ saisi (origine `MANUAL`), aucun apprentissage de
  consommation (`LearnedConsumption()`), habitacle froid au départ.
- **Préférences** : celles par défaut de l'application (`PlannerPreferences(choice = ChargeChoicePrefs())`) : réserve à
  l'arrivée 15 %, marge en borne 10 %, recharge jusqu'à 90 % au plus, bornes de 40 kW et plus, 5 min de branchement
  par arrêt. Prix des bornes : QualiCharge à 9 h, sinon inconnus pour le choix (comme un garage sans tarif saisi).
- **Disponibilité des bornes** : inconnue. Aucune donnée temps réel (`VoltChargeAvailability` non utilisé) ; une borne
  proposée peut être occupée ou hors service.
- **Trafic** : aucun (le moteur n'en a pas pour ces départements).

## 3. Méthode

### 3.1 Routage (C++)

`volt_routing_bench` (cible CMake `libs/routing/routes_builder/volt_routing_bench`) reçoit un mode d'export ajouté par
`website/tools/demo-pipeline/bench.patch` (seul fichier modifié, dans le worktree moteur, jamais dans `main`) :

- `--export_tsv` : pour chaque ligne (départ, arrivée, options, points intermédiaires), `IndexRouter::CalculateRoute`
  comme `AsyncRouter` (alternatives demandées, sans ajustement), puis sur la route active :
  `routing::volt::GetRouteEnergyProfile` (exactement ce que l'app lit par `Framework.nativeGetRouteEnergyProfile` :
  `[lat, lon, distM, timeS, altM]` par point), `routing::volt::GetRouteSummary` (`nativeGetRouteSummary` : distance,
  durée, longueur à péage), la classe de route et le drapeau péage de chaque tronçon, et les régions traversées ;
- `--basemap_rect` : les objets OpenStreetMap des cartes chargées dans un rectangle, à une échelle donnée (fond de
  carte).

Cartes téléchargées depuis le CDN Organic Maps (URL du code : `METASERVER_URL` puis
`https://cdn.organicmaps.app/maps/261110/<Nom>.mwm`, `downloader::GetFileDownloadUrl`), pour usage de calcul
uniquement, non redistribuées : Picardy_Somme, Picardy_Oise, Nord-Pas-de-Calais_Pas-de-Calais, Upper Normandy, Lower
Normandy_Orne, Lower Normandy_Calvados, Centre-Val de Loire_Eure-et-Loir, _Loir-et-Cher, _Indre-et-Loire, Pays de la
Loire_Sarthe, _Mayenne, _Maine-et-Loire, _Vendee, Poitou-Charentes_Vienne, _Deux-Sevres, _Charente,
_Charente-Maritime (849 Mo). Les itinéraires n'en traversent que 13 ; toutes les régions traversées étaient chargées.

### 3.2 Énergie, recharges, coût (Kotlin, `libs/ev` inchangée)

`website/tools/demo-pipeline/` est un petit projet Gradle autonome qui compile les sources de
`android/libs/ev/src/main/java` du worktree moteur telles quelles (même principe que `android/libs/ev-kmp-poc`) plus
`DemoPipeline.kt`. Pour chaque combinaison (3 trajets × 2 variantes × 3 véhicules × 5 niveaux × 2 saisons = 180),
`TripSim` rejoue `VoltTripPrep` :

1. véhicule : `VoltVehicle.use(profil)`, `useEnergyModel(EnergyParamsCatalog.forProfile(profil), LearnedConsumption())`
   (comme `VoltSetup.startLearning`), `setDeparture`, `setWeather` (saison) ;
2. itinéraire sans arrêt → `RouteCorridor.fromFlat` ; `TripPreparation.request / routeBuilt / stationsFor` ;
3. `RouteCorridor.stationsAlong(GridStationIndex(IrvePack))`, `EVRoutePlanner.plan` avec les prix QualiCharge,
   `ExclusionRescue` ; sans plan, `FirstCharger.pick` (la proposition « Recharger d'abord à … » de l'app) ;
4. itinéraire recalculé **par le routeur** en passant par les bornes choisies (points intermédiaires) ;
5. `RouteCorridor.kmOfStops`, `RoadDetours` (bornes au détour routier excessif écartées, nouveau plan),
   `StopPruning` (arrêts inutiles retirés, nouvel itinéraire), `PlanCheck` ; si le contrôle manque les marges,
   `TripPreparation.checked` relève les marges et replanifie (au plus 2 fois), exactement comme l'app ;
6. `TripOption.checked`, `RouteCostQuote.electric` / `TripCostEngine.electric` (tarifs `TariffDefaults.filled`),
   `RouteValidation.status`, `EnergyPrediction.of` (contributions par cause) sur l'itinéraire final.

Le pilote demande au routeur, par lots, chaque itinéraire « par les bornes » dont il a besoin (`NeedRoute`), puis
recommence ; 50 itinéraires au total, 3 tours. Les fichiers intermédiaires (`work/run/routes/*.json`,
`work/run/results.json`, avec le journal de chaque préparation) restent hors du site.

### 3.3 Mise en forme (Python)

- `assemble.py` : géométrie de l'itinéraire sans arrêt réduite à ≤ 400 sommets **d'origine** (Douglas-Peucker,
  tolérance 5 m pour Hesdin/Amiens, 117 m pour Royan), 5 décimales ; profil d'altitude = ≤ 200 points d'origine du
  profil du routeur (altitudes des cartes Organic Maps) ; répartition par classe de route = somme des longueurs du
  routeur ; arrondis.
- `basemap.py` : objets OSM des cartes (autoroutes, voies rapides, principales et secondaires, tertiaires pour Hesdin,
  voies ferrées, rivières nommées, villes, bourgs, villages), lignes de même nature raboutées, Douglas-Peucker
  (12 m / 40 m / 350 m), 5 décimales ; villages d'Amiens gardés à moins de 3 km d'un itinéraire, bourgs de la carte
  Royan à moins de 12 km, carte Royan limitée à 70 km des itinéraires ; trait de côte et grands cours d'eau de la
  carte Royan : Natural Earth.
- `check.py` : contrôles (bornes présentes dans le paquet IRVE aux mêmes coordonnées, ordre et position des arrêts,
  recharge réelle à chaque arrêt, `totalS = driveS + chargeS`, somme des temps de recharge).

## 4. Régénérer

Prérequis (une fois) :

```bash
# Worktree moteur (n'écrit rien dans l'arbre de travail principal)
git -C /home/user/volt worktree add /home/user/engine origin/claude/project-thread-gm7j0x   # 89449aa6
cd /home/user/engine && git submodule update --init --recursive --depth 1 -j 8
git apply /home/user/volt/website/tools/demo-pipeline/bench.patch
# Paquets (conteneur Ubuntu 24.04)
apt-get install -y qt6-base-dev libgl-dev libxrandr-dev libxinerama-dev libxcursor-dev libxi-dev libx11-dev \
  libxkbcommon-dev libwayland-dev
pip install pyshp
cmake --preset release -B /home/user/engine/build-demo -DSKIP_QT_GUI=ON -DBUILD_TESTING=OFF
cmake --build /home/user/engine/build-demo --target volt_routing_bench -j4     # ~10 min sur 4 cœurs
# Cartes 261110 (liste au §3.1) et Natural Earth, dans un dossier de travail
mkdir -p WORK/maps/261110 && cd WORK/maps/261110
curl -fO "https://cdn.organicmaps.app/maps/261110/France_Picardy_Somme.mwm"           # … une ligne par carte
mkdir -p WORK/ne && cd WORK/ne
for n in physical/ne_10m_coastline physical/ne_10m_rivers_lake_centerlines physical/ne_10m_rivers_europe; do
  curl -fO "https://naciscdn.org/naturalearth/10m/$n.zip" && unzip -q -o "$(basename $n).zip" -d "$(basename $n)"; done
```

Puis :

```bash
website/tools/demo-pipeline/run.sh /home/user/engine WORK            # écrit dans website/src/data/demo/
```

Durée : ~20 min (dont ~15 min de routage des itinéraires par les bornes, surtout Royan sans autoroute, ~30 s chacun ;
relancé, le cache `WORK/run/routes` rend le calcul quasi instantané). Le résultat est déterministe hors `generatedAt` :
une seconde exécution complète, dossier vide, a donné des fichiers identiques (§6).

## 5. Résultats (résumé)

Itinéraires sans arrêt (routeur, sans trafic) :

| Trajet | Variante | Distance | Durée | Autoroute | Péage (longueur) |
|---|---|---|---|---|---|
| Boufflers → Hesdin | autoroutes autorisées | 16,9 km | 19 min | 0 % | 0 |
| Boufflers → Hesdin | sans autoroute | identique → indisponible | | | |
| Boufflers → Amiens | autoroutes autorisées | 58,9 km | 54 min | 33 % (A16) | 18,8 km |
| Boufflers → Amiens | sans autoroute | 56,7 km | 60 min | 0 % | 0 |
| Boufflers → Royan | autoroutes autorisées | 710,7 km | 6 h 38 | 88 % (A28, A10) | 513,6 km |
| Boufflers → Royan | sans autoroute | 676,2 km | 10 h 54 | 0 % | 0 |

Combinaisons : 150 dans `demo.json` (les 30 de Hesdin sans autoroute sont retirées, la variante étant indisponible),
142 « ok », 8 « unavailable » :

- Royan avec autoroutes, départ 20 %, les 3 véhicules, été et hiver (6) : `NO_FEASIBLE_PLAN`, aucun plan depuis ce
  niveau avec les bornes situées le long de l'itinéraire autoroutier (à 40 %, le premier arrêt choisi est à 53 km) ;
  le moteur propose de recharger d'abord à une borne proche du départ (Tohmo près d'Abbeville, ~28 km, ou Freshmile,
  ~24 km), donnée dans `firstCharger`.
  Le même départ sans autoroute passe (Abbeville ALDI à 28 km de route).
- Amiens, Kona, 20 %, hiver, les deux variantes (2) : `NO_FEASIBLE_PLAN`, proposition `firstCharger` aussi.

Ordres de grandeur (e-208 2020) : Hesdin 2,0 kWh l'été, 2,6–2,7 kWh l'hiver ; Amiens 7,2–10,8 kWh ; Royan par
autoroute 716–724 km, 144 kWh l'été (≈ 20 kWh/100 km) et 168 kWh l'hiver (≈ 23,5), 4 à 6 arrêts, 1 h 56 à 3 h 00 de
recharge ; Royan sans autoroute 664–695 km, 87–92 kWh l'été, 101–103 kWh l'hiver, 2 à 4 arrêts, mais 10 h 40 à
11 h de conduite. Nombre d'arrêts par variante : Hesdin 0 (27) ou 1 (3) ; Amiens 0 ou 1 ; Royan autoroute 4 à 6 ;
Royan sans autoroute 2 à 4. 5 résultats sont « sous la réserve » (`energyStatus.belowReserve`, arrivée à une borne
vers 9 % pour 10 %) : Amiens e-208 20 % hiver (4) et Royan sans autoroute Kona 20 % hiver.

Contrôle de vraisemblance :

- Hesdin ≈ 17 km : conforme à l'attendu (~15 km à vol d'oiseau, 17 km par la route).
- Royan : 711 km pour l'itinéraire sans arrêt, 716–726 km par les bornes. **Un peu plus que les ~680–700 km affichés
  par l'application lors de l'essai Alpha 3** (681 km dans `RoyanScenarioTest`, valeur de l'époque) : ce routeur passe
  par Rouen, Alençon, Le Mans, Tours, Poitiers, Niort (A28 puis A10). La cause de l'écart n'est pas établie (autre
  version du moteur ou des cartes à l'époque, autre itinéraire choisi) ; à vérifier sur le téléphone avec ce commit.
- Bornes : toutes les bornes des résultats existent dans le paquet IRVE aux mêmes coordonnées (`check.py`, 0 erreur),
  placées par le moteur à moins de 3 km de l'itinéraire, et l'itinéraire final passe par elles.
- Constat à remonter au moteur : à Hesdin, à 20 % en hiver (les 3 véhicules), le moteur ajoute un arrêt de 7–8 min à
  « Action – Sainte-Austreberthe », à 2 km de l'arrivée, pour remonter de 15 % à ~21 % et respecter la réserve de
  15 % : c'est la sortie réelle du planificateur, publiée telle quelle.
- L'arrivée prudente (`arrivalPrudentPct`) descend souvent sous 15 % (5 à 10 % sur Royan) alors que l'arrivée
  centrale respecte la réserve : c'est la règle du moteur (marge comptée une fois dans la réserve), à expliquer sur le
  site plutôt qu'à masquer.

## 6. Limites honnêtes

- C'est une **simulation hors ligne**, pas un essai sur route ni sur téléphone : rien ici ne prouve le comportement de
  l'application sur le S26 Ultra ni sur Android Auto.
- Le pilote reproduit l'enchaînement de `VoltTripPrep` mais pas toute l'application : pas de choix automatique d'une
  autre alternative du routeur quand la recharge la rend meilleure (`considerPreferred`, `VoltRouteAlternatives`), pas
  de disponibilité temps réel, pas de choix du conducteur (bornes épinglées ou exclues), pas de calcul des péages
  (`VoltTolls`, qui lit les gares de péage sur la carte : non reproduit). L'itinéraire est toujours la route principale
  du routeur.
- Une borne dont deux arrêts tomberaient au même point de route serait traitée différemment par l'app (`apply` écarte
  les doublons) : non rencontré ici, non reproduit.
- Températures et vent fixes : la consommation réelle varie avec la météo, la charge, la conduite ; l'incertitude
  affichée (`prediction.uncertaintyPct`) est celle du moteur, pas une mesure.
- Kona : paramètres de classe, pas ceux du modèle (dit dans `demo.json`). Les courbes de charge sont celles du
  catalogue VoltNav ; la courbe de l'e-208 2023 reprend celle de 2020 (pas de courbe publiée).
- Coûts : prix indicatifs VoltNav quand QualiCharge ne publie pas de tarif pour le point (indiqué par arrêt dans
  `costSource`) ; péages `null`. `total` est `null` car les péages manquent.
- Fond de carte : seules les régions téléchargées y figurent (carte Royan limitée à 70 km des itinéraires pour ne
  pas montrer de trous) ; la carte Hesdin/Amiens n'a pas de trait de côte (hors cadre).
- La géométrie publiée est celle de l'itinéraire sans arrêt ; celle par les bornes s'en écarte de quelques centaines
  de mètres à quelques kilomètres autour des arrêts.

## 7. Licences et attribution

- Itinéraires et fonds de carte issus des cartes Organic Maps : données © les contributeurs d'OpenStreetMap, ODbL 1.0.
  Seules des géométries simplifiées de 5 itinéraires et 3 fonds de carte légers sont publiées ; les `.mwm` ne sont pas
  redistribués. L'attribution « © les contributeurs d'OpenStreetMap » doit être visible sur le démonstrateur.
- Bornes : base IRVE consolidée, transport.data.gouv.fr, Licence Ouverte 2.0 (Etalab).
- Tarifs : QualiCharge (DGEC), Licence Ouverte 2.0.
- Natural Earth : domaine public.
- Paramètres véhicules : sources citées dans `vehicles[].sources` (ev-database.org, evkx.net).

## 8. Fichiers

| Fichier | Rôle |
|---|---|
| `website/tools/demo-pipeline/bench.patch` | export de l'itinéraire et du fond de carte ajouté à `volt_routing_bench` (worktree moteur) |
| `website/tools/demo-pipeline/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` | build JVM autonome de `libs/ev` + pilote |
| `website/tools/demo-pipeline/src/main/kotlin/fr/hexoria/volt/demo/DemoPipeline.kt` | pilote : rejoue `VoltTripPrep` |
| `website/tools/demo-pipeline/assemble.py`, `basemap.py`, `check.py` | mise en forme et contrôles |
| `website/tools/demo-pipeline/run.sh` | enchaînement complet |
| `website/src/data/demo/demo.json`, `basemap-*.json` | données publiées |
