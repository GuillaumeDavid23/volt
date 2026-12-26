# Données précalculées du démonstrateur

Ce document décrit comment sont produits `website/src/data/demo/demo.json` et `basemap-{somme,nord,france}.json`,
avec quelles versions, quelles hypothèses et quelles limites. Le format est décrit dans
`website/src/data/demo/SCHEMA.md`.

Principe : **rien n'est calculé par le site ni par ce pipeline**. Les itinéraires viennent du routeur C++ de VoltNav
(cartes Organic Maps), l'énergie, les recharges et les coûts de la bibliothèque `android/libs/ev`, appelés dans le même
ordre que l'écran de préparation d'un trajet de l'application (`VoltTripPrep`). Le pipeline ne fait que brancher le
moteur, puis arrondir et alléger ce qu'il répond (sous-ensembles des points d'origine, sans interpolation).

## 1. Versions

| Élément | Version |
|---|---|
| Moteur | commit `be8d2328` (tête de `claude/project-thread-gm7j0x` le 18/12/2026 au soir). Par rapport au précédent `1a628482` : profil physique sourcé du Kona (`EnergyParamsCatalog.HYUNDAI_KONA_SX2_48`, `7f0a2b4f`), correctif Hesdin (`441218a4` : une recharge d'appoint retirée à moins de 5 km de l'arrivée ne revient plus) et choix « continuer ou garder l'appoint » (`a87d3e22`, sans effet sur le plan par défaut : l'appoint est sauté) ; **aucun changement du routeur C++** (`libs/routing` identique ; trois itinéraires du cache recalculés par le nouveau binaire sont identiques octet pour octet, hors durée de calcul). `bench.patch` appliqué tel quel, `volt_routing_bench` reconstruit. Sources du Kona : `docs/volt/vehicles/KONA_SX2_48.md` sur cette branche |
| Moteur énergétique | `energy-2.0` (`EnergyEngine.VERSION`, modèle physique) |
| Profil de routage | `fast`, profil par défaut de l'application (`NavigationProfile.DEFAULT`, `kDefaultProfile`) |
| Cartes | Organic Maps `261110` (version de `data/countries.json`), 39 fichiers `.mwm` listés au §3.1 |
| Bornes | paquet embarqué `android/app/src/main/assets/volt/irve_stations.pack` : base IRVE consolidée, transport.data.gouv.fr, source modifiée le 2026-12-15, 44 480 stations (sha256 `cbc724365dd22989…`) |
| Tarifs de recharge | `assets/volt/charge_tariffs.tsv.gz`, QualiCharge (DGEC), généré le 2026-12-17 (sha256 `db38cb642fa15b4c…`) |
| Fond de carte France | Natural Earth 1:10m : coastline 5.0.0-pre9, rivers_lake_centerlines 5.0.0, rivers_europe 5.0.0 |
| Outils | Ubuntu 24.04, g++ 13.3, CMake 3.28.3 (Release), Qt 6.4.2 Core/Network (apt), JDK 21, Gradle 8.14.3, plugin Kotlin JVM 2.5.0, Python 3.13 + pyshp 3.2 |

## 2. Hypothèses de simulation (à afficher sur le site)

- **Départ** (jeu public `trips.public.json`) : gare d'Amiens, parvis place Alphonse-Fiquet (49,8906 ; 2,3075).
  Arrivées, toutes des lieux publics (centre-ville ou place) :

  | Catégorie | Destination | Point | Coordonnées |
  |---|---|---|---|
  | Quotidien | Abbeville | centre-ville, place de l'Hôtel-de-Ville | 50,1056 ; 1,8352 |
  | Quotidien | Beauvais | centre-ville, place Jeanne-Hachette | 49,4298 ; 2,0817 |
  | Week-end | Saint-Valery-sur-Somme | baie de Somme, centre-ville | 50,1858 ; 1,6331 |
  | Week-end | Lille | Grand-Place | 50,6369 ; 3,0633 |
  | Week-end | Paris | place de l'Hôtel-de-Ville | 48,8566 ; 2,3522 |
  | Vacances | Royan | centre-ville | 45,6240 ; −1,0290 |
  | Vacances | Annecy | centre-ville, hôtel de ville | 45,8992 ; 6,1294 |

  Aucune trace réelle, rien de la télémétrie. Le jeu **interne** `trips.internal.json` (départ rural → Hesdin, Amiens,
  Royan : cas de référence des campagnes) reste dans le pipeline pour les tests de non-régression ; `run.sh` l'écrit
  dans `WORK/out-internal` et refuse de l'écrire dans `src/data/demo` : il n'est jamais publié.
- **Variantes** : « autoroutes autorisées » = options de routage vides ; « éviter les autoroutes » =
  `RoutingOptions::Road::Motorway`, comme le réglage de l'application. Une variante sans autoroute identique point par
  point à l'autre est marquée indisponible (aucun cas dans le jeu public actuel).
- **Véhicules** : les trois profils du catalogue VoltNav (`VehicleProfile.ALL`) : Peugeot e-208 (2020), Peugeot e-208
  51 kWh (2023+), Hyundai Kona Electric 48 kWh (2023+). Les deux e-208 ont des paramètres physiques publiés
  (`PUBLISHED`, incertitude du modèle 10 %). Depuis le moteur `be8d2328`, le Kona a son propre profil
  (`HYUNDAI_KONA_SX2_48`, origine `PARTLY_PUBLISHED`, incertitude 14 %) : 1 690 kg et Cd 0,27 publiés, surface frontale
  **estimée** à 2,44 m² (Cd·A ≈ 0,66 m²), Crr 0,009 (défaut moteur), chauffage **supposé résistif** (cas prudent),
  courbe DC inchangée (50 kW jusqu'à 80 %). `demo.json` le dit (`paramsOrigin`, `paramsLabel`, `paramsNote`,
  `sources`) et le site l'affiche : option « paramètres publiés, surface frontale estimée, chauffage supposé
  résistif », même mention à côté de chaque résultat du Kona, détail dans les hypothèses. La mention « paramètres
  génériques » n'est plus utilisée (aucun véhicule du jeu en `CLASS_DEFAULT`). Vérification et comparaison avant/après :
  `website/docs/KONA_PARAMETRES.md` §6.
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
uniquement, non redistribuées (liste exacte : `WORK/maps.txt`, script `WORK/dl.sh`, une ligne `curl` par carte) :

- jeu Alpha 3 (17) : Picardy_Somme, Picardy_Oise, Nord-Pas-de-Calais_Pas-de-Calais, Upper Normandy, Lower
  Normandy_Orne, _Calvados, Centre-Val de Loire_Eure-et-Loir, _Loir-et-Cher, _Indre-et-Loire, Pays de la
  Loire_Sarthe, _Mayenne, _Maine-et-Loire, _Vendee, Poitou-Charentes_Vienne, _Deux-Sevres, _Charente,
  _Charente-Maritime ;
- ajoutées le 18/12 (22) : Nord-Pas-de-Calais_Lille, _Nord, Picardy_Aisne, les 8 cartes d'Île-de-France,
  Centre-Val de Loire_Loiret, Champagne-Ardenne, Burgundy_Yonne, _Cote-dOr, _Saone-et-Loire, Free County_North,
  _South, Rhone-Alpes_Ain, _Haute-Savoie, _Rhone, _Savoie (≈ 2,1 Go au total).

Toutes les régions traversées par les 14 itinéraires sans arrêt étaient chargées (champ `regions` de l'export).
**Attention, effet des cartes chargées** : Amiens → Royan passe par Paris et l'A10 (653 km) quand l'Île-de-France et
le Loiret sont présents, par Rouen et l'A28 (702 km) sans eux. Le jeu public est calculé avec toutes les cartes
ci-dessus ; voir `website/docs/ANOMALIES_HESDIN_ROYAN.md` §2.

### 3.2 Énergie, recharges, coût (Kotlin, `libs/ev` inchangée)

`website/tools/demo-pipeline/` est un petit projet Gradle autonome qui compile les sources de
`android/libs/ev/src/main/java` du worktree moteur telles quelles (même principe que `android/libs/ev-kmp-poc`) plus
`DemoPipeline.kt`. Pour chaque combinaison (7 trajets × 2 variantes × 3 véhicules × 5 niveaux × 2 saisons = 420),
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

Le pilote lit les trajets dans `trips.<jeu>.json` (départ, destinations, variantes, niveaux), demande au routeur, par
lots, chaque itinéraire « par les bornes » dont il a besoin (`NeedRoute`), puis recommence ; jeu public : 194
itinéraires, 6 tours avec `1a628482` ; 40 de plus, 5 tours, avec `be8d2328` (bornes différentes du Kona). Les fichiers intermédiaires (`WORK/run-<jeu>/routes/*.json`, `WORK/run-<jeu>/results.json`,
avec le journal de chaque préparation) restent hors du site.

### 3.3 Mise en forme (Python)

- `assemble.py` : géométrie de l'itinéraire sans arrêt réduite à ≤ 280 sommets **d'origine** (Douglas-Peucker,
  tolérance de 5 m pour les trajets courts à ~250 m pour Annecy, donnée dans `geometryToleranceM`), 5 décimales ;
  profil d'altitude = ≤ 100 points d'origine du profil du routeur ; répartition par classe de route = somme des
  longueurs du routeur ; arrondis. Pour tenir le budget JSON (≤ 450 Ko, 430 Ko obtenus avec `be8d2328`) : `contributionsWh`
  (décomposition par cause de l'itinéraire final, gardée pour chaque résultat depuis la V3 du démonstrateur, qui
  explique les écarts été/hiver avec) omet les causes nulles, `energyStatus` n'est écrit que s'il
  n'est pas « dans la réserve », `costSource` devient un code (`qualicharge`, `indicatif-dc`, `indicatif-ac`,
  `inconnu`), coordonnées des bornes à 4 décimales (~10 m ; `irveId` permet de retrouver la borne exacte).
- `stop_towns.py` : commune de chaque borne retenue. Le paquet IRVE embarqué (10 colonnes) n'a pas de colonne commune,
  et le `code_insee_commune` déclaré par les opérateurs est vide ou faux pour une partie des bornes du jeu (codes
  postaux à la place du code INSEE, communes voisines ; constaté sur la base consolidée du 18/12/2026). La commune est
  donc celle **dont le territoire contient les coordonnées IRVE de la borne**, demandée à l'API officielle Découpage
  administratif (`https://geo.api.gouv.fr/communes?lat=…&lon=…`, COG), une requête par borne, mise en cache dans
  `WORK/stop-towns-cache.json`. Sans réponse unique, la borne n'a pas de commune (champ absent) et le site n'en
  affiche pas. Couverture : 110 bornes sur 110 (560 arrêts sur 560) au 18/12/2026. Contrôle : sur les 47 bornes pour lesquelles la base consolidée data.gouv.fr du 18/12 donne une
  `consolidated_commune`, 42 concordent ; les 5 écarts : 3 stations IONITY rattachées par cette base à une ville à plus
  de 70 km, une borne Lidl placée ailleurs dans cette base, une borne en limite de commune (Levernois / Beaune).
- `basemap.py` : objets OSM des cartes (autoroutes, voies rapides, principales, voies ferrées pour la Somme, rivières
  nommées, villes, bourgs, villages proches des itinéraires), lignes de même nature raboutées, Douglas-Peucker
  (110 m Somme, 220 m Nord/Île-de-France, 900 m France), 5 décimales. Trois fonds de carte, paramétrés dans
  `trips.public.json` (`basemaps`) : `somme` (Abbeville, Beauvais, Saint-Valery ; trait de côte Natural Earth),
  `nord` (Lille, Paris ; limité à 35 km des itinéraires), `france` (Royan, Annecy ; limité à 40 km des itinéraires,
  côte et grands cours d'eau Natural Earth). Tailles : 141, 147 et 97 Ko.
- `check.py` : contrôles (bornes présentes dans le paquet IRVE aux mêmes coordonnées, ordre et position des arrêts,
  recharge réelle à chaque arrêt, `totalS = driveS + chargeS`, somme des temps de recharge).

## 4. Régénérer

Prérequis (une fois) :

```bash
# Worktree moteur (n'écrit rien dans l'arbre de travail principal)
git -C /home/user/volt worktree add /home/user/engine origin/claude/project-thread-gm7j0x   # be8d2328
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
curl -fO "https://cdn.organicmaps.app/maps/261110/France_Picardy_Somme.mwm"           # … une ligne par carte (39, voir §3.1)
mkdir -p WORK/ne && cd WORK/ne
for n in physical/ne_10m_coastline physical/ne_10m_rivers_lake_centerlines physical/ne_10m_rivers_europe; do
  curl -fO "https://naciscdn.org/naturalearth/10m/$n.zip" && unzip -q -o "$(basename $n).zip" -d "$(basename $n)"; done
```

Puis :

```bash
website/tools/demo-pipeline/run.sh /home/user/engine WORK            # jeu public → website/src/data/demo/
website/tools/demo-pipeline/run.sh /home/user/engine WORK internal   # jeu interne « départ rural » → WORK/out-internal/
```

Relance du 18/12 au soir avec `be8d2328` : les 194 itinéraires déjà en cache (routeur inchangé) plus 40 nouveaux
(bornes choisies différentes pour le Kona), ~25 min ; deux passes complètes donnent des `results.json` identiques hors
journal. Première construction : ~65 min pour le jeu public sur 4 cœurs (presque tout dans le routage par les bornes des longs trajets sans
autoroute, avec 39 cartes chargées) ; relancé, le cache `WORK/run-public/routes` rend le calcul quasi instantané. Le
résultat est déterministe hors `generatedAt`.

## 5. Résultats (résumé)

Itinéraires sans arrêt (routeur, sans trafic) :

| Catégorie | Trajet | Variante | Distance | Durée | Autoroute | Péage (longueur) |
|---|---|---|---|---|---|---|
| Quotidien | Amiens → Abbeville | autoroutes autorisées | 52,4 km | 37 min | 82 % (A16) | 41,9 km |
| | | sans autoroute | 47,7 km | 50 min | 0 % | 0 |
| Quotidien | Amiens → Beauvais | autoroutes autorisées | 63,9 km | 45 min | 87 % (A16) | 50,7 km |
| | | sans autoroute | 62,1 km | 66 min | 0 % | 0 |
| Week-end | Amiens → Saint-Valery-sur-Somme | autoroutes autorisées | 73,7 km | 57 min | 69 % | 48,6 km |
| | | sans autoroute | 67,4 km | 76 min | 0 % | 0 |
| Week-end | Amiens → Lille | autoroutes autorisées | 141,8 km | 1 h 25 | 90 % (A1) | 87,1 km |
| | | sans autoroute | 122,2 km | 2 h 02 | 0 % | 0 |
| Week-end | Amiens → Paris | autoroutes autorisées | 141,9 km | 1 h 40 | 81 % (A16) | 79,9 km |
| | | sans autoroute | 134,6 km | 2 h 35 | 0 % | 0 |
| Vacances | Amiens → Royan | autoroutes autorisées | 652,8 km | 6 h 10 | 90 % (A16, A10) | 524,2 km |
| | | sans autoroute | 666,0 km | 10 h 41 | 0 % | 0 |
| Vacances | Amiens → Annecy | autoroutes autorisées | 718,6 km | 6 h 38 | 95 % (A6, A40) | 585,9 km |
| | | sans autoroute | 697,6 km | 11 h 21 | 0 % | 0 |

Combinaisons : 420 dans `demo.json`, **407 « ok », 13 « unavailable »** (raison du moteur donnée pour chacune ;
avec le moteur `1a628482` : 413 et 7) :

- Annecy avec autoroutes, été, départ 20, 40, 60 et 100 % : e-208 (2020) (4, inchangé) et désormais **Kona** (4 ; le
  Kona 40 % hiver, indisponible avant, passe) : `NO_FEASIBLE_PLAN` ou `ROUTE_CHECK_FAILED`. Le contrôle sur
  l'itinéraire réel par les bornes trouve le plan court de 18 à 22 points, puis encore court après relèvement des
  marges ; à 80 % le même trajet passe. Le Kona, qui consomme moins avec son profil, fait des étapes plus longues et
  tombe dans le même cas que l'e-208. Constat transmis au moteur (`ANOMALIES_HESDIN_ROYAN.md` §3) : publié tel quel.
- `ROUTE_FAILED` (5) : Beauvais sans autoroute, e-208 51 kWh et Kona, 20 %, hiver ; Paris sans autoroute, Kona, 20 et
  40 %, hiver ; Annecy sans autoroute, e-208 51 kWh, 20 %, hiver. Le routeur ne trouve pas d'itinéraire passant par la
  borne choisie (`RouteNotFound`, deux essais), comme l'app le dirait. **C'est chaque fois la même borne**, à 2,4 km du
  départ (49,8761 ; 2,2804), injoignable quand les autoroutes sont évitées : une borne que le routeur ne peut pas
  atteindre devrait être exclue et le plan refait (`ANOMALIES_HESDIN_ROYAN.md` §3).

Ordres de grandeur (e-208 2020, départ 100 %, autoroutes) : Abbeville 9,9 kWh l'été, 11,8 l'hiver ; Beauvais 12,5 /
14,8 ; Saint-Valery 13,2 / 15,7 ; Lille 27,9 / 32,9 ; Paris 26,5 / 31,2 ; Royan 129,5 kWh (19,7 kWh/100 km), 4 arrêts
et 1 h 39 de recharge l'été, 152,9 kWh, 4 arrêts et 2 h 18 l'hiver ; Annecy l'hiver 168,9 kWh, 5 arrêts, 2 h 58.
Nombre d'arrêts : trajets du quotidien et Saint-Valery 0 ou 1 ; Lille et Paris 0 ou 1 ; Royan 2 à 5 ; Annecy 2 à 7.
Ces chiffres de l'e-208 sont inchangés avec le moteur `be8d2328` (Amiens → Royan, e-208 2020, 80 %, autoroutes :
130,9 kWh, 4 arrêts, 1 h 51 de recharge, 8 h 24 au total l'été ; 151,8 kWh, 4 arrêts, 2 h 29, 8 h 56 l'hiver, comme
avant). Trois résultats sont « sous la réserve » (`energyStatus`), tous dus au correctif Hesdin (ci-dessous).

Contrôle de vraisemblance :

- distances cohérentes avec les itinéraires usuels (Amiens → Lille par l'A1 ~142 km, Amiens → Paris ~140 km) ;
- bornes : toutes présentes dans le paquet IRVE aux mêmes coordonnées (`check.py`, 0 erreur), l'itinéraire final passe
  par elles ;
- cas Hesdin : avec `1a628482`, 5 résultats avaient un dernier arrêt à moins de 11 km de l'arrivée pour quelques
  points, dont 3 à moins de 5 km (Beauvais 40 % été, e-208 2020 et Kona ; Abbeville 40 % hiver, Kona). Avec
  `be8d2328`, **plus aucun arrêt à moins de 5 km de l'arrivée** : les deux du Kona disparaissent parce qu'il consomme
  moins (arrivée sans arrêt à 15,4 % à Beauvais, 15,1 % à Abbeville) ; ceux de l'e-208 sont sautés par le correctif, qui garde l'arrivée sous la
  réserve et le dit. Trois résultats de l'e-208 changent ainsi, tous à 40 % : Beauvais été (e-208 2020 : 13,1 % à
  l'arrivée sans l'arrêt de 7 min à 4 km ; e-208 51 kWh : 14,1 % au lieu d'un arrêt de 8 min à Hardivillers, à 25 km
  de l'arrivée) et Abbeville hiver (e-208 2020 : 14,5 % au lieu d'un arrêt de 7 min au départ d'Amiens). Les deux
  derniers montrent l'anomalie corrigée : l'appoint retiré revenait, plus long et ailleurs, après relèvement des
  marges. Le site affiche pour eux « Marge réduite : arrivée prévue à … %, sous la réserve de 15 % ». Le moteur calcule
  aussi l'autre choix (garder l'appoint : +6 à 7 min, arrivée à 15 à 17 %) ; il est gardé dans `results.json`
  (`topUp`), pas publié dans `demo.json`. Restent 3 arrêts entre 10 et 11 km de l'arrivée (Lille 80 % hiver, e-208
  51 kWh et Kona ; Paris 80 % hiver, e-208 2020), hors du périmètre du correctif (5 km).
- l'arrivée prudente (`arrivalPrudentPct`) descend souvent sous 15 % alors que l'arrivée centrale respecte la
  réserve : règle du moteur (marge comptée une fois), expliquée sur le site plutôt que masquée.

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
- Kona : paramètres publiés en partie, surface frontale estimée et chauffage supposé résistif (dit dans `demo.json` et
  sur le site), courbe de recharge prudente (50 kW jusqu'à 80 %, recharges probablement 30 à 40 % trop longues,
  `KONA_PARAMETRES.md` §4). Les courbes de charge sont celles du catalogue VoltNav ; la courbe de l'e-208 2023 reprend
  celle de 2020 (pas de courbe publiée).
- Coûts : prix indicatifs VoltNav quand QualiCharge ne publie pas de tarif pour le point (indiqué par arrêt dans
  `costSource`) ; péages `null`. `total` est `null` car les péages manquent.
- Fond de carte : seules les régions téléchargées y figurent (cartes Nord et France limitées à 35 et 40 km des
  itinéraires pour ne pas montrer de trous).
- L'itinéraire dépend des cartes chargées (Royan : 653 km par Paris avec l'Île-de-France, 702 km par Rouen sans) :
  le téléphone peut proposer l'autre si ses cartes diffèrent.
- La géométrie publiée est celle de l'itinéraire sans arrêt ; celle par les bornes s'en écarte de quelques centaines
  de mètres à quelques kilomètres autour des arrêts.

## 7. Licences et attribution

- Itinéraires et fonds de carte issus des cartes Organic Maps : données © les contributeurs d'OpenStreetMap, ODbL 1.0.
  Seules des géométries simplifiées de 14 itinéraires et 3 fonds de carte légers sont publiées ; les `.mwm` ne sont pas
  redistribués. L'attribution « © les contributeurs d'OpenStreetMap » doit être visible sur le démonstrateur.
- Bornes : base IRVE consolidée, transport.data.gouv.fr, Licence Ouverte 2.0 (Etalab).
- Tarifs : QualiCharge (DGEC), Licence Ouverte 2.0.
- Natural Earth : domaine public.
- Paramètres véhicules : sources citées dans `vehicles[].sources` (ev-database.org, evkx.net, communiqué Hyundai) et,
  pour le Kona, dans `docs/volt/vehicles/KONA_SX2_48.md` (branche du moteur).

## 8. Fichiers

| Fichier | Rôle |
|---|---|
| `website/tools/demo-pipeline/bench.patch` | export de l'itinéraire et du fond de carte ajouté à `volt_routing_bench` (worktree moteur) |
| `website/tools/demo-pipeline/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` | build JVM autonome de `libs/ev` + pilote |
| `website/tools/demo-pipeline/src/main/kotlin/fr/hexoria/volt/demo/DemoPipeline.kt` | pilote : rejoue `VoltTripPrep` |
| `website/tools/demo-pipeline/assemble.py`, `basemap.py`, `check.py` | mise en forme et contrôles |
| `website/tools/demo-pipeline/stop_towns.py` | commune de chaque borne retenue (geo.api.gouv.fr, cache dans `WORK`) |
| `website/tools/demo-pipeline/trips.public.json` | jeu public : départ (gare d'Amiens), catégories, destinations, variantes, niveaux, fonds de carte |
| `website/tools/demo-pipeline/trips.internal.json` | jeu interne « départ rural » (non-régression, jamais publié) |
| `website/tools/demo-pipeline/run.sh` | enchaînement complet (`public` par défaut, `internal`) |
| `website/src/data/demo/demo.json`, `basemap-{somme,nord,france}.json` | données publiées |
