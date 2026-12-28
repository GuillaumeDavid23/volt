# Données précalculées du démonstrateur

Ce document décrit comment sont produits `website/src/data/demo/demo.json`, `demo-extra.json` et
`basemap-{somme,nord,france,normandie}.json`,
avec quelles versions, quelles hypothèses et quelles limites. Le format est décrit dans
`website/src/data/demo/SCHEMA.md`.

Principe : **rien n'est calculé par le site ni par ce pipeline**. Les itinéraires viennent du routeur C++ de VoltNav
(cartes VoltNav, générées à partir d'OpenStreetMap), l'énergie, les recharges et les coûts de la bibliothèque `android/libs/ev`, appelés dans le même
ordre que l'écran de préparation d'un trajet de l'application (`VoltTripPrep`). Le pipeline ne fait que brancher le
moteur, puis arrondir et alléger ce qu'il répond (sous-ensembles des points d'origine, sans interpolation).

## 1. Versions

Régénération du 28/12/2026 sur le PC de développement (WSL2), dans le conteneur `voltnav-rejeu:24.04`.

| Élément | Version |
|---|---|
| Moteur | commit `7c289969`, tête de `claude/voltnav-611-candidate` le 28/12/2026 (candidate Alpha 6.1.1). Le worktree de calcul est sur `081f5fad` (`claude/website-v5`), qui ne diffère de `7c289969` que dans `website/` ; `run.sh` publie le dernier commit qui touche autre chose que `website/` |
| Nom publié (`engine.release`) | « application, version candidate du 28/12/2026 (postérieure à l’Alpha 6.1 distribuée) », corrigé à la main après le calcul lancé avec « Alpha 6.1.1 candidate », donné à `run.sh` par `DEMO_RELEASE`. Le code ne porte pas ce nom (le `versionName` Android est une date, `tools/unix/version.sh`) : il vient du nom de la branche et de ses commits « Merge PR … into the 6.1.1 candidate » |
| Moteur énergétique | `energy-2.1` (`EnergyEngine.VERSION`) |
| Profil de routage | `fast`, profil par défaut de l'application |
| Cartes | **cartes VoltNav `261226`**, générées sur ce PC le 27/12/2026 (`manifest.json` : `created 2026-12-27T19:02:37Z`), 91 régions de France métropolitaine plus `World` et `WorldCoasts`, validées (`validation-261226.json`, 0 problème). Toute la France est chargée, plus les 39 cartes Organic Maps `261110` des versions précédentes |
| Bornes | `assets/volt/irve_stations.pack` : base IRVE consolidée, source modifiée le 2026-12-27, 45 424 stations (sha256 `fc6bce681e886f7f…`) |
| Tarifs de recharge | `assets/volt/charge_tariffs.tsv.gz`, QualiCharge (DGEC), généré le 2026-12-27 (sha256 `1c46f51e1933c8b5…`) |
| Barèmes de péage | `assets/volt/toll_tariffs.json` : APRR et AREA, valables depuis le 2026-02-01 (sha256 `e1cbdd57b9267081…`) |
| Lieux de restauration près des bornes | `assets/volt/charger_food.tsv.gz`, chargé comme dans l'application, sans effet ici (aucun repas demandé) |
| Fond de carte France | Natural Earth 1:10m : coastline, rivers_lake_centerlines, rivers_europe |
| Outils | Ubuntu 24.04 (conteneur), g++ 13, CMake 3.28.3 (Release), Qt 6.4.2 Core/Network, JDK 21, Gradle 9.8.2, plugin Kotlin JVM 2.5.0, Python 3.12 + pyshp 2.3.1 |

Données précédentes : moteur Alpha 4.5.1 (`8f9910dc`, 19/12/2026), `energy-2.0`, cartes Organic Maps `261110`,
IRVE du 15/12 (44 480 stations). Copie gardée hors dépôt (`WORK/demo.4.5.1.json`).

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

  Jeu **`extra`** (`trips.extra.json`, publié dans `demo-extra.json`) : un trajet qui ne part pas d'Amiens,
  **Autheux → Le Havre**. Départ : mairie d'Autheux, Somme (50,1437 ; 2,2321, nœud OSM `amenity=townhall`
  « Mairie d'Autheux » lu dans la carte 261226). Arrivée : Le Havre, place de l'Hôtel-de-Ville (49,4939 ; 0,1080,
  nœud OSM `place=city` de la carte, posé sur cette place). Il est à part parce que le site et ses tests supposent
  que tous les scénarios de `demo.json` partent de `origin` ; `demo-extra.json` a le même schéma, avec son propre
  `origin`.

  Aucune trace réelle, rien de la télémétrie. Le jeu **interne** `trips.internal.json` (départ rural → Hesdin, Amiens,
  Royan : cas de référence des campagnes) reste dans le pipeline pour les tests de non-régression ; `run.sh` l'écrit
  dans `WORK/out-internal` et refuse de l'écrire dans `src/data/demo` : il n'est jamais publié.
- **Variantes** : `motorway` « autoroutes autorisées » = options de routage vides ; `noMotorway` « éviter les
  autoroutes » = `RoutingOptions::Road::Motorway` ; `noToll` « éviter les péages » = `RoutingOptions::Road::Toll`,
  comme les réglages de l'application. `noToll` n'est calculé que pour Lille, Paris, Royan, Annecy et Le Havre
  (liste `variants` de chaque trajet). Une variante identique point par point à `motorway` est marquée indisponible
  (aucun cas dans les jeux actuels).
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
- **Préférences** : celles par défaut de l'application (`PlannerPreferences.of(ChargeChoicePrefs())`, aucun repas
  demandé pendant la recharge, aucune borne épinglée) : réserve à
  l'arrivée 15 %, marge en borne 10 %, recharge jusqu'à 90 % au plus, bornes de 40 kW et plus, 5 min de branchement
  par arrêt. Prix des bornes (`ChargePricing`, comme `VoltChargeTariffs.pricing`) : tarif QualiCharge du point à 9 h,
  sinon prix déclaré dans la fiche IRVE, sinon prix habituel de l'opérateur, sinon prix indicatif VoltNav.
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
  durée, longueur à péage), la classe de route et le drapeau péage de chaque tronçon, les régions traversées, et
  les gares de péage sur l'itinéraire (`toll_booths` : `volt::GetTollBoothsAlong` de `libs/map`, le code de
  `nativeGetTollBoothsAlong`, compilé tel quel dans le banc) ;
- `--basemap_rect` : les objets OpenStreetMap des cartes chargées dans un rectangle, à une échelle donnée (fond de
  carte).

Cartes : le dossier `WORK/maps/261226` est un lien vers les cartes VoltNav générées sur le PC
(`voltmaps-gen261227/work/staging/261226`, lecture seule). Le moteur les accepte bien que `data/countries.json` dise
`261110` : il prend la version du dossier, les noms de régions sont les mêmes. Elles ne sont pas redistribuées.
Les 20 itinéraires sans arrêt traversent des régions toutes chargées (champ `regions` de l'export).

Jusqu'au 19/12, le pipeline utilisait 39 cartes Organic Maps `261110` téléchargées du CDN. **L'itinéraire dépend des
cartes chargées** (Royan passait par Rouen sans l'Île-de-France) ; avec la France entière ce biais disparaît.

### 3.2 Énergie, recharges, coût (Kotlin, `libs/ev` inchangée)

`website/tools/demo-pipeline/` est un petit projet Gradle autonome qui compile les sources de
`android/libs/ev/src/main/java` du worktree moteur telles quelles (même principe que `android/libs/ev-kmp-poc`) plus
`DemoPipeline.kt`. Pour chaque combinaison (18 couples trajet-variante × 3 véhicules × 5 niveaux × 2 saisons = 540 dans le jeu public,
90 dans le jeu `extra`),
`TripSim` rejoue `VoltTripPrep` :

1. véhicule : `VoltVehicle.use(profil)`, `useEnergyModel(EnergyParamsCatalog.forProfile(profil), LearnedConsumption())`
   (comme `VoltSetup.startLearning`), `setDeparture`, `setWeather` (saison) ;
2. itinéraire sans arrêt → `RouteCorridor.fromFlat` ; `TripPreparation.request / routeBuilt / stationsFor` ;
3. `RouteCorridor.stationsAlong(GridStationIndex(IrvePack))`, `EVRoutePlanner.plan` avec `ChargePricing` et
   `ChargerFood`, `ExclusionRescue` (avec les itinéraires déjà refusés par le routeur) ; sans plan, `FirstCharger.pick` (la proposition « Recharger d'abord à … » de l'app) ;
4. itinéraire recalculé **par le routeur** en passant par les bornes choisies (points intermédiaires) ;
5. `RouteCorridor.kmOfStops`, `RoadDetours` (bornes au détour routier excessif écartées, nouveau plan),
   `StopPruning` (arrêts inutiles retirés, nouvel itinéraire), `PlanCheck` ; si le contrôle manque les marges,
   `TripPreparation.checked` relève les marges et replanifie (au plus 2 fois), exactement comme l'app ;
6. `TripOption.checked`, `RouteCostQuote.electric` / `TripCostEngine.electric` (tarifs `TariffDefaults.filled`),
   `EnergyPrediction.of` (contributions par cause) sur l'itinéraire final ;
7. péages comme `VoltRouteCost.priceTolls` : `RouteCostQuote.toll` (aucun péage si la carte ne donne pas plus de
   200 m à péage), sinon `TollMatcher.match` des gares de l'itinéraire puis `TollEngine.estimate`, classe 1, barèmes
   en vigueur à la date du calcul ; `RouteCost.total` = énergie + péage.

Le pilote a été réaligné le 28/12 sur `VoltTripPrep` de la candidate 6.1.1 (`StopPruning.planWithout`, prix des arrêts
par `ChargePricing.stop`, `MiniJson` déplacé). Il peut lancer plusieurs bancs à la fois (`DEMO_JOBS`, 1 par défaut).

Le pilote lit les trajets dans `trips.<jeu>.json`, demande au routeur, par lots, chaque itinéraire « par les bornes »
dont il a besoin (`NeedRoute`), puis recommence : jeu public, 271 itinéraires en 8 tours ; jeu `extra`, 24 en 3 tours.
Les fichiers intermédiaires (`WORK/run-<jeu>/routes/*.json`, `results.json` avec le journal de chaque préparation)
restent hors du site.

### 3.3 Mise en forme (Python)

- `assemble.py` : géométrie de l'itinéraire sans arrêt réduite à ≤ 280 sommets **d'origine** (Douglas-Peucker,
  tolérance de 5 m pour les trajets courts à ~250 m pour Annecy, donnée dans `geometryToleranceM`), 5 décimales ;
  profil d'altitude = ≤ 100 points d'origine du profil du routeur ; répartition par classe de route = somme des
  longueurs du routeur ; arrondis. Pour tenir le budget JSON (≤ 700 Ko ; `demo.json` fait 589 Ko, `demo-extra.json` 92 Ko) : `contributionsWh`
  (décomposition par cause de l'itinéraire final, gardée pour chaque résultat depuis la V3 du démonstrateur, qui
  explique les écarts été/hiver avec) omet les causes nulles, `energyStatus` n'est écrit que s'il
  n'est pas « dans la réserve », `costSource` devient un code (`qualicharge`, `declare`, `operateur`, `indicatif-dc`,
  `indicatif-ac`, `inconnu`), coordonnées des bornes à 4 décimales (~10 m ; `irveId` permet de retrouver la borne exacte).
- `stop_towns.py` : commune de chaque borne retenue. Le paquet IRVE embarqué (10 colonnes) n'a pas de colonne commune,
  et le `code_insee_commune` déclaré par les opérateurs est vide ou faux pour une partie des bornes du jeu (codes
  postaux à la place du code INSEE, communes voisines ; constaté sur la base consolidée du 18/12/2026). La commune est
  donc celle **dont le territoire contient les coordonnées IRVE de la borne**, demandée à l'API officielle Découpage
  administratif (`https://geo.api.gouv.fr/communes?lat=…&lon=…`, COG), une requête par borne, mise en cache dans
  `WORK/stop-towns-cache.json`. Sans réponse unique, la borne n'a pas de commune (champ absent) et le site n'en
  affiche pas. Couverture au 28/12/2026 : 124 bornes sur 124 (jeu public). Contrôle : sur les 47 bornes pour lesquelles la base consolidée data.gouv.fr du 18/12 donne une
  `consolidated_commune`, 42 concordent ; les 5 écarts : 3 stations IONITY rattachées par cette base à une ville à plus
  de 70 km, une borne Lidl placée ailleurs dans cette base, une borne en limite de commune (Levernois / Beaune).
- `basemap.py` : objets OSM des cartes (autoroutes, voies rapides, principales, voies ferrées pour la Somme, rivières
  nommées, villes, bourgs, villages proches des itinéraires), lignes de même nature raboutées, Douglas-Peucker
  (110 m Somme, 220 m Nord/Île-de-France, 900 m France), 5 décimales. Trois fonds de carte, paramétrés dans
  `trips.public.json` (`basemaps`) : `somme` (Abbeville, Beauvais, Saint-Valery ; trait de côte Natural Earth),
  `nord` (Lille, Paris ; limité à 35 km des itinéraires), `france` (Royan, Annecy ; limité à 40 km des itinéraires,
  côte et grands cours d'eau Natural Earth). Le jeu `extra` a le sien, `normandie` (Autheux → Le Havre, 35 km autour
  des itinéraires, trait de côte Natural Earth). Tailles : 142, 148, 102 et 82 Ko.
- `check.py` : contrôles (bornes présentes dans le paquet IRVE aux mêmes coordonnées, ordre et position des arrêts,
  recharge réelle à chaque arrêt, `totalS = driveS + chargeS`, somme des temps de recharge, `total = energyUsed +
  tolls`, arrivée entre 0 et 100 %, durée et énergie positives).

## 4. Régénérer

Prérequis : un worktree moteur avec `bench.patch` appliqué et `volt_routing_bench` construit dans `build-demo`, Qt 6
(Core, Network), CMake, Ninja, JDK 21, Gradle, pyshp. Le PC n'a pas Qt 6 : tout tourne dans le conteneur
`voltnav-rejeu:24.04` (qui a Qt 6, CMake, Ninja, pyshp), le dossier personnel monté, JDK et Gradle pris sur l'hôte.

```bash
WORK=/home/volkyrias/voltnav-web-v5-demo-work
git -C <dépôt> worktree add --detach $WORK/engine <commit de la candidate>
cd $WORK/engine
# Sous-modules : depuis les clones locaux du dépôt principal (.git/modules/<nom>), sans réseau
git submodule init && git config submodule.<nom>.url <dépôt principal>/.git/modules/<nom>   # pour chacun
git -c protocol.file.allow=always submodule update -j 6
git apply --3way <site>/website/tools/demo-pipeline/bench.patch
# Dans le conteneur :
cmake --preset release -B build-demo -DSKIP_QT_GUI=ON -DBUILD_TESTING=OFF
cmake --build build-demo --target volt_routing_bench -j6          # moins de 5 min sur 6 cœurs
# Cartes et Natural Earth
mkdir -p $WORK/maps && ln -s <cartes VoltNav>/staging/261226 $WORK/maps/261226
ln -s <Natural Earth> $WORK/ne      # ne_10m_coastline, ne_10m_rivers_lake_centerlines, ne_10m_rivers_europe
```

Puis, dans le conteneur (`WORK/dk.sh` et `WORK/go.sh` gardent la commande `docker run` utilisée) :

```bash
export DEMO_BRANCH=claude/voltnav-611-candidate DEMO_RELEASE="Alpha 6.1.1 candidate" DEMO_JOBS=4
website/tools/demo-pipeline/run.sh $WORK/engine $WORK            # jeu public → src/data/demo/demo.json
website/tools/demo-pipeline/run.sh $WORK/engine $WORK extra      # Autheux → Le Havre → src/data/demo/demo-extra.json
website/tools/demo-pipeline/run.sh $WORK/engine $WORK internal   # non-régression → $WORK/out-internal/, jamais publié
```

`DEMO_BRANCH` et `DEMO_RELEASE` sont obligatoires (plus de branche codée en dur). `run.sh` lit la version des cartes
dans le nom du dossier `WORK/maps/<version>` ; `DEMO_MAPS_MAKER` (défaut « VoltNav ») donne le nom mis dans
l'attribution. Un quatrième argument change le dossier de sortie : le 28/12 les jeux ont été écrits dans
`WORK/out-<jeu>`, contrôlés, puis copiés dans le site.

Durées du 28/12 (4 bancs, 6 cœurs, PC partagé avec d'autres travaux) : jeu public 53 min, jeu `extra` 2 min 10.
Les quatre bancs et la JVM prennent jusqu'à 4,7 Go de mémoire. Relancé, le cache `WORK/run-<jeu>/routes` rend le
calcul presque immédiat. Le résultat est déterministe hors `generatedAt`, sauf les péages, qui dépendent des barèmes
en vigueur à la date du calcul.

`git apply` simple refuse `bench.patch` dès que le banc a bougé (contexte décalé) : `--3way` l'applique. Le patch
publié est régénéré sur `7c289969` et ajoute un fichier (`demo_toll_booths.cpp`).

## 5. Résultats (résumé)

Itinéraires sans arrêt (routeur, sans trafic), cartes 261226 :

| Trajet | Variante | Distance | Durée | Autoroute | Péage (longueur) |
|---|---|---|---|---|---|
| Amiens → Abbeville | autoroutes | 52,4 km | 37 min | 82 % | 41,9 km |
| | sans autoroute | 47,7 km | 50 min | 0 % | 0 |
| Amiens → Beauvais | autoroutes | 63,9 km | 45 min | 87 % | 54,6 km |
| | sans autoroute | 62,1 km | 1 h 06 | 0 % | 0 |
| Amiens → Saint-Valery-sur-Somme | autoroutes | 73,7 km | 57 min | 69 % | 48,6 km |
| | sans autoroute | 67,2 km | 1 h 14 | 0 % | 0 |
| Amiens → Lille | autoroutes | 141,8 km | 1 h 25 | 90 % | 88,6 km |
| | sans autoroute | 122,2 km | 2 h 02 | 0 % | 0 |
| | sans péage | 115,2 km | 1 h 45 | 31 % | 0 |
| Amiens → Paris | autoroutes | 141,9 km | 1 h 40 | 81 % | 83,7 km |
| | sans autoroute | 134,6 km | 2 h 35 | 0 % | 0 |
| | sans péage | 141,6 km | 2 h 26 | 14 % | 0 |
| Amiens → Royan | autoroutes | 652,8 km | 6 h 10 | 90 % | 528,1 km |
| | sans autoroute | 665,4 km | 10 h 41 | 0 % | 0 |
| | sans péage | 656,4 km | 10 h 01 | 12 % | 0 |
| Amiens → Annecy | autoroutes | 718,6 km | 6 h 38 | 95 % | 589,8 km |
| | sans autoroute | 674,8 km | 11 h 08 | 0 % | 0 |
| | sans péage | 686,6 km | 11 h 00 | 6 % | 0 |
| Autheux → Le Havre | autoroutes | 215,0 km | 2 h 10 | 86 % | 106,9 km |
| | sans autoroute | 203,6 km | 3 h 23 | 0 % | 0 |
| | sans péage | 204,2 km | 2 h 55 | 36 % | 0 |

Par rapport aux cartes 261110 : mêmes distances et durées pour les itinéraires avec autoroutes (la longueur à péage
change : Beauvais 50,7 → 54,6 km, Paris 79,9 → 83,7 km). Sans autoroute, trois itinéraires changent : Annecy
(697,6 → 674,8 km, 11 h 21 → 11 h 08), Royan (666,0 → 665,4 km) et Saint-Valery (67,4 → 67,2 km, 76 → 74 min).

**Jeu public : 540 combinaisons, 540 « ok »**, aucune indisponible (420 dont 5 indisponibles avec le moteur 4.5.1).
Les 5 anciens `ROUTE_FAILED` passent, avec un plan à un arrêt (quatre pour Annecy) que le routeur construit.
8 résultats sont « sous la réserve » (`energyStatus`, arrivée entre 12,4 et 14,3 %), sans arrêt : le moteur saute
par défaut l'appoint de 2 ou 3 points (6 à 7 min) et le dit ; l'autre choix reste dans `results.json` (`topUp`).

**Jeu `extra` : 90 combinaisons, 87 « ok », 3 indisponibles** : Le Havre sans péage, départ à 20 % l'hiver, les trois
véhicules, `NO_FEASIBLE_PLAN`. Le moteur propose alors de recharger d'abord (`firstCharger` : borne de Ville-le-Marclet,
à 23 km, arrivée à 10 ou 11 %). 3 résultats signalés (`energyStatus`, `atCharger`) : sans autoroute, départ à 20 %
l'hiver, la voiture arrive à la borne d'Abbeville à 8 ou 9 % pour une marge de 10 %.

Comparaison avec les données précédentes (e-208 2020, départ 80 %, autoroutes) :

| Trajet | Saison | Moteur | Distance | Conduite | Énergie | Arrêts, recharge | Total | Arrivée (prudente) | Payé aux bornes |
|---|---|---|---|---|---|---|---|---|---|
| Amiens → Lille | été | 4.5.1 | 141,8 km | 1 h 25 | 27,9 kWh | 0 | 1 h 25 | 19,6 % (13,1) | 0 € |
| | | 6.1.1 | 141,8 km | 1 h 25 | 28,4 kWh | 0 | 1 h 25 | 18,7 % (12,1) | 0 € |
| Amiens → Lille | hiver | 4.5.1 | 145,0 km | 1 h 30 | 33,3 kWh | 1, 6 min (Seclin, 13 → 20 %) | 1 h 37 | 15,0 % (14,5) | 1,60 € |
| | | 6.1.1 | 144,3 km | 1 h 30 | 34,1 kWh | 1, 8 min (Bapaume, 40 → 49 %) | 1 h 38 | 15,1 % (11,4) | 2,60 € |
| Amiens → Royan | été | 4.5.1 | 659,2 km | 6 h 26 | 129,8 kWh | 4, 1 h 50 | 8 h 16 | 15,6 % (9,4) | 60,52 € |
| | | 6.1.1 | 663,6 km | 6 h 34 | 132,1 kWh | 4, 1 h 56 | 8 h 30 | 15,5 % (9,2) | 59,23 € |
| Amiens → Royan | hiver | 4.5.1 | 658,6 km | 6 h 27 | 151,8 kWh | 4, 2 h 28 | 8 h 56 | 15,7 % (8,4) | 74,11 € |
| | | 6.1.1 | 675,1 km | 6 h 44 | 158,2 kWh | 5, 2 h 33 | 9 h 18 | 15,5 % (12,2) | 65,14 € |

Sur les 415 combinaisons « ok » des deux côtés, l'énergie change de −1,6 à +18 % (médiane +4,3 %, modèle
`energy-2.1`) et le temps total de −15 à +37 min (médiane 0).

Prix des arrêts (jeu public, 800 arrêts) : 456 au tarif QualiCharge du point, 142 au prix déclaré dans la fiche
IRVE, 20 au prix habituel de l'opérateur, 182 au prix indicatif VoltNav.

Péages : **aucun montant n'est publié**. Sans route à péage (toutes les variantes sans autoroute et sans péage),
le moteur dit 0. Avec autoroutes, les gares lues sur la carte (Dury, Hardivilliers, Amblainville, Jules Verne,
Fresnes, Saint-Arnoult, Monnaie, Saintes…) ne sont pas dans les barèmes embarqués, ou n'ont pas de nom : prix inconnu, `tolls` et `total` à `null`. Annecy est chiffré en partie (APRR
et AREA) : `tollStatus: "partial"`, montant non publié, car ce n'est qu'un minimum.

Contrôle de vraisemblance (`check.py` : 0 erreur sur les deux jeux) :

- bornes présentes dans le paquet IRVE aux mêmes coordonnées, l'itinéraire final passe par elles ;
- aucune arrivée négative, aucune consommation hors de 9 à 35 kWh/100 km, aucune recharge de plus de 3 h ;
- 8 résultats du jeu public ont un arrêt court (moins de 7 min de recharge ou moins de 5 points gagnés), par exemple
  Royan sans autoroute, départ 100 %, été, e-208 51 kWh : premier arrêt de 59 à 63 %. Ce sont des réponses du moteur,
  publiées telles quelles ;
- l'arrivée prudente (`arrivalPrudentPct`) descend souvent sous 15 % alors que l'arrivée centrale respecte la
  réserve : règle du moteur, expliquée sur le site.

## 6. Limites honnêtes

- C'est une **simulation hors ligne**, pas un essai sur route ni sur téléphone : rien ici ne prouve le comportement de
  l'application sur le S26 Ultra ni sur Android Auto.
- Le pilote reproduit l'enchaînement de `VoltTripPrep` mais pas toute l'application : pas de choix automatique d'une
  autre alternative du routeur quand la recharge la rend meilleure (`considerPreferred`, `VoltRouteAlternatives`), pas
  de disponibilité temps réel, pas de choix du conducteur (bornes épinglées ou exclues, repas pendant la
  recharge, appoint gardé), pas de contrôle d'accès des bornes par le routeur avant le plan (`StationAccess`, qui passe
  par le JNI : une borne injoignable n'est écartée qu'après le refus de l'itinéraire). L'itinéraire est toujours la
  route principale du routeur.
- Une borne dont deux arrêts tomberaient au même point de route serait traitée différemment par l'app (`apply` écarte
  les doublons) : non rencontré ici, non reproduit.
- Températures et vent fixes : la consommation réelle varie avec la météo, la charge, la conduite ; l'incertitude
  affichée (`prediction.uncertaintyPct`) est celle du moteur, pas une mesure.
- Véhicules : toujours les trois profils de `VehicleProfile.ALL`. `EnergyParamsCatalog` n'a de paramètres propres
  que pour les e-208 et les Kona SX2 ; une Renault Zoe ou une Tesla Model 3 du catalogue du garage
  (`vehicle_catalog.json`) seraient simulées avec les valeurs de classe (`CLASS_DEFAULT`), donc non ajoutées.
- Kona : paramètres publiés en partie, surface frontale estimée et chauffage supposé résistif (dit dans `demo.json` et
  sur le site), courbe de recharge prudente (50 kW jusqu'à 80 %, recharges probablement 30 à 40 % trop longues,
  `KONA_PARAMETRES.md` §4). Les courbes de charge sont celles du catalogue VoltNav ; la courbe de l'e-208 2023 reprend
  celle de 2020 (pas de courbe publiée).
- Coûts : l'origine du prix de chaque arrêt est dans `costSource` ; seul `qualicharge` est un tarif publié pour le
  point. Péages : le moteur ne chiffre aucun de ces trajets (barèmes APRR et AREA seulement), `tolls` et `total`
  restent `null` dès qu'il y a une route à péage. Les barèmes sont ceux en vigueur à la date du calcul, classe 1.
- Autheux → Le Havre : les coordonnées d'arrivée sont celles du nœud `place=city` d'OpenStreetMap, pas un relevé de
  l'hôtel de ville lui-même.
- Fond de carte : cartes Nord, France et Normandie limitées à 35 ou 40 km des itinéraires.
- L'itinéraire dépend des cartes chargées : le téléphone peut en proposer un autre si toutes les régions traversées
  n'y sont pas, ou si ses cartes sont d'une autre version.
- La géométrie publiée est celle de l'itinéraire sans arrêt ; celle par les bornes s'en écarte de quelques centaines
  de mètres à quelques kilomètres autour des arrêts.

## 7. Licences et attribution

- Itinéraires et fonds de carte issus des cartes VoltNav 261226 : données © les contributeurs d'OpenStreetMap, ODbL 1.0.
  Seules des géométries simplifiées de 21 itinéraires et 4 fonds de carte légers sont publiées ; les `.mwm` ne sont pas
  redistribués. L'attribution « © les contributeurs d'OpenStreetMap » doit être visible sur le démonstrateur.
- Bornes : base IRVE consolidée, transport.data.gouv.fr, Licence Ouverte 2.0 (Etalab).
- Tarifs : QualiCharge (DGEC), Licence Ouverte 2.0.
- Natural Earth : domaine public.
- Paramètres véhicules : sources citées dans `vehicles[].sources` (ev-database.org, evkx.net, communiqué Hyundai) et,
  pour le Kona, dans `docs/volt/vehicles/KONA_SX2_48.md` (branche du moteur).

## 8. Fichiers

| Fichier | Rôle |
|---|---|
| `website/tools/demo-pipeline/bench.patch` | export de l'itinéraire, des gares de péage et du fond de carte ajouté à `volt_routing_bench` (worktree moteur) |
| `website/tools/demo-pipeline/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` | build JVM autonome de `libs/ev` + pilote |
| `website/tools/demo-pipeline/src/main/kotlin/fr/hexoria/volt/demo/DemoPipeline.kt` | pilote : rejoue `VoltTripPrep` |
| `website/tools/demo-pipeline/assemble.py`, `basemap.py`, `check.py` | mise en forme et contrôles |
| `website/tools/demo-pipeline/stop_towns.py` | commune de chaque borne retenue (geo.api.gouv.fr, cache dans `WORK`) |
| `website/tools/demo-pipeline/trips.public.json` | jeu public : départ (gare d'Amiens), catégories, destinations, variantes, niveaux, fonds de carte |
| `website/tools/demo-pipeline/trips.extra.json` | jeu `extra` : Autheux → Le Havre, publié dans `demo-extra.json` |
| `website/tools/demo-pipeline/trips.internal.json` | jeu interne « départ rural » (non-régression, jamais publié) |
| `website/tools/demo-pipeline/run.sh` | enchaînement complet (`public` par défaut, `extra`, `internal`) |
| `website/src/data/demo/demo.json`, `demo-extra.json`, `basemap-{somme,nord,france,normandie}.json` | données publiées |
