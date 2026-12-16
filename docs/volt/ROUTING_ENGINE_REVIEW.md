# VoltNav Routing Engine 2.0 : audit, architecture et premières mesures

Rapport destiné à la contre-expertise (ChatGPT). Rédigé le 16/12/2026. Branche `claude/project-thread-v3b370`, PR brouillon (lien dans la PR elle-même). Base auditée : `main` 3dff4b98 (Organic Maps upstream fusionné, voir `git log`). SHA de la version mesurée : celui du commit qui contient ce rapport.

## 1. Résumé

- **Décision : garder le moteur C++ d'Organic Maps et l'étendre**, pas le remplacer. Il calcule hors ligne sur le téléphone, avec des données déjà embarquées dans les cartes, et il possède déjà l'essentiel des briques demandées (A* bidirectionnel, séparation coût/ETA, restrictions, accès, péages évitables, alternatives, ajustement de route). Aucun des moteurs comparés (Valhalla, OSRM, GraphHopper, BRouter) n'apporte assez pour justifier une réécriture, et tous imposeraient un second format de données sur le téléphone (section 4).
- **Livré dans cette PR, sans rien fusionner :**
  1. Quatre profils centralisés (`Rapide` = moteur upstream à l'identique, `Intelligent` par défaut, `Économique`, `Confort`) dans `libs/routing/volt_weighting.{hpp,cpp}`. Ils ne modifient que le **coût de sélection** (`Purpose::Weight`) : la durée affichée (`Purpose::ETA`) et la distance restent physiques. Toute pondération est ≥ au poids upstream, donc l'heuristique A* reste admissible.
  2. Anti-raccourcis : multiplicateurs sur les rues résidentielles, de desserte, chemins, routes non revêtues et petites routes en agglomération, plus un coût par changement de direction ≥ 30°. Les routes primaires et secondaires ne sont jamais pénalisées (destinations rurales accessibles).
  3. Coût énergétique de sélection : un modèle générique Wh/km(vitesse) valorisé en secondes par kWh (30 s/kWh en Intelligent, 90 en Économique depuis le 16/12, 180 auparavant, voir §12).
  4. Choix des trois itinéraires (meilleur sans péage, deuxième sans péage réellement différent, péage s'il fait gagner ≥ 5 min et ≥ 5 % ou s'il est nettement plus confortable à durée comparable), avec une mesure de recouvrement : `libs/routing/volt_route_choice.{hpp,cpp}`.
  5. Hystérésis de recalcul (`DecideSwitch`) : gain minimal max(3 min, 8 % du temps restant), doublé si la nouvelle route coûte ≥ 5 % d'énergie en plus, 5 min entre deux propositions, bascule immédiate sur fermeture confirmée.
  6. Distance restante jusqu'à chaque point intermédiaire le long du trajet (`Route::GetRemainingDistancesToCheckpointsM`), demandée par le fil Android Auto pour remplacer l'approximation géographique `RouteCorridor.kmAhead`.
  7. Contrat Kotlin `fr.hexoria.volt.ev.routing.RouteOption` partagé par l'écran d'itinéraire, Android Auto et la planification de recharge (aucune donnée inventée : péage, trafic, énergie et batterie à l'arrivée sont nullables ou explicitement « inconnus »).
  8. Un benchmark reproductible (`tools/volt/routing_bench/`, outil C++ `volt_routing_bench`) sur 21 trajets de la Somme, du Pas-de-Calais et de Lille, qui compare le moteur upstream intact aux quatre profils.
- **Mesures (section 6)** : le profil Rapide reproduit le moteur upstream à l'identique sur les 38 calculs. Intelligent, sur 17 trajets voiture × 2 : durée totale +0,9 %, distance −4 %, petites routes −38 %, énergie estimée −7,5 %, temps de calcul +7 %. Piéton et vélo inchangés. Deux défauts trouvés : le profil Économique accepte un détour de +29 min (Arras → Calais sans péage) et le générateur d'alternatives upstream ne fournit une deuxième route sans péage vraiment différente que dans 2 trajets sur 17.
- **Non fait, et dit tel quel :** rien n'est branché dans l'interface Android (le profil se lit dans les réglages C++ `VoltNavigationProfile`, sans écran pour le choisir) ; le choix des trois itinéraires n'est pas encore appelé par le routeur de l'app (seulement par le benchmark et les tests) ; le trafic n'est pas branché ; aucun essai sur téléphone ni en voiture.

## 2. État par niveau de validation

| Élément | Implémenté | Compilé | Testé automatiquement | Benchmark | Téléphone | Android Auto | Voiture |
|---|---|---|---|---|---|---|---|
| Profils de pondération C++ | oui | oui (Linux, Release) | oui (routing_tests) | oui | non | non | non |
| Coût de virage, coût énergie | oui | oui | oui | oui | non | non | non |
| Choix des 3 itinéraires + similarité | oui | oui | oui | oui (hors app) | non | non | non |
| Hystérésis de recalcul | oui (fonction pure) | oui | oui | non | non | non | non |
| Distances jusqu'aux points intermédiaires | oui (C++) | oui | oui | non | non (pas de JNI) | non | non |
| `RouteOption` Kotlin | oui | oui | oui (JVM) | non | non | non | non |
| Compilation Android complète (NDK, arm64-v8a) | | oui, CI sur `b0479d27` (voir §10.1) | | | non | non | non |

## 3. Audit du moteur existant

### 3.1 Organisation

- `libs/routing/index_router.cpp` : point d'entrée (`IndexRouter::CalculateRoute`). Accroche les points de départ et d'arrivée sur plusieurs segments candidats, choisit le mode de graphe, lance A*, reconstruit la route et calcule une alternative.
- `libs/routing/base/astar_algorithm.hpp` : A* **bidirectionnel** (`FindPathBidirectional`), avec potentiels, plus `AdjustRoute` (raccord rapide à la route précédente après une sortie de route de moins de 5 km).
- Modes de graphe (`WorldGraphMode`) : `Joints` (graphe compressé aux intersections) quand départ et arrivée sont dans des cartes voisines ou à moins de 300 km ; `LeapsOnly` au-delà, avec des **poids inter-cartes précalculés à la génération des cartes** (section `cross_mwm`). Conséquence importante : sur les trajets > 300 km, toute pondération VoltNav ne s'applique qu'aux portions locales, le milieu du trajet suit les poids upstream précalculés. Tous les trajets du benchmark sont en mode `Joints`.
- `libs/routing/edge_estimator.cpp` : coût d'un segment. Deux usages strictement séparés existent déjà : `Purpose::Weight` (coût minimisé par A*) et `Purpose::ETA` (temps affiché). C'est la base de la séparation demandée.
- `libs/routing/index_graph.cpp` (`GetPenalties`) : pénalités au passage d'un segment à l'autre : demi-tour 2 min, embarquement ferry 20 min, entrée/sortie de voie de service ou zone de rencontre 30 s (poids seulement), franchissements de zones d'accès privé/destination (composante lexicographique séparée du poids), accès conditionnels.
- `libs/routing/routing_session.cpp` : suivi de navigation. Sortie de route détectée par un compteur (`kOnRouteMissedCount` = 10, double incrément si la vitesse GPS est connue), puis recalcul (ajustement si < 5 km de la route et > 10 km de l'arrivée, sinon recalcul complet). **Aucune recherche périodique d'une meilleure route** et donc aucune hystérésis : le recalcul ne se déclenche que hors route ou sur mise à jour du trafic.

### 3.2 Modèle de vitesse et pondérations voiture

- Vitesses par classe de route et dans/hors agglomération (`routing_common/car_model_coefs.hpp`), remplacées par les `maxspeed` OSM quand elles existent (section `maxspeeds`), avec facteurs distincts poids/ETA (ex. autoroute 0,95 / 0,93). L'indicateur « en agglomération » vient de la section `city_roads`.
- Pas d'effet du dénivelé pour la voiture (`GetCarClimbPenalty` = 1) ; les altitudes ne sont même pas chargées pour la voiture dans l'app.
- Upstream a ajouté en 2026 une stratégie `DistanceBiased` : les routes au-dessus de 40 km/h (secondaires et plus) sont classées à la distance, les plus lentes gardent leur coût. Elle sert à produire **l'unique alternative** affichée, avec un plafond de durée de 1,5× la route principale (`kMaxAltEtaRatio`).
- Péages, autoroutes, ferries, chemins non revêtus : exclusions **strictes** (`RoutingOptions`, segments retirés du graphe). Il n'existe pas de préférence « douce ».
- Restrictions de manœuvre (`no_*`, `only_*`), accès, `access:conditional` et horaires sont lus depuis les cartes.

### 3.3 Trafic hérité de MAPS.ME

- La structure existe encore : `traffic::SpeedGroup` (G0 à G5, `TempBlock` = route fermée, `Unknown`), `TrafficStash`, `TrafficManager` côté `Framework`. `Unknown` est déjà distinct de `G5` (fluide) : la distinction « absence de données ≠ fluide » est possible sans refonte.
- Tout est **désactivé** : `CreateTrafficStash` renvoie `nullptr` (`index_router.cpp:159`) et `TrafficManager::SetEnabled` est commenté (`framework.cpp:441`). Le serveur MAPS.ME n'existe plus.
- Défaut constaté (aussi par le fil Traffic Engine) : `CarEstimator::CalcSegmentWeight` multiplie le temps par le facteur de trafic **et** par 1,8 « pour être plus réaliste », pour `Weight` comme pour `ETA`. C'est une pénalité arbitraire mélangée au temps affiché. À corriger au rebranchement : vitesse observée dans l'ETA, marge de prudence seulement dans le poids.

### 3.4 Alternatives upstream

Upstream (versions de juin et septembre 2026, voir [organicmaps.app/news](https://organicmaps.app/news/2026-06-29/satellite-imagery-public-transport-routes-alternate-routes-new-search-and-route-planning-interface-for-android-large-accessibility-fonts/) et [AlternativeTo, octobre 2026](https://alternativeto.net/news/2026/10/organic-maps-brings-improved-alternative-routes-intermittent-water-areas-and-more/)) calcule une seule alternative, avec l'autre stratégie (Normal ↔ DistanceBiased), et ne l'affiche que si elle diffère (point médian de la plus longue différence) et reste sous 1,5× la durée. Il n'y a pas de mesure de similarité ni de troisième route. Le benchmark montre que cette alternative est souvent absente, quasi identique ou trop lente (section 6).

### 3.5 Ce qui est réutilisé plutôt que recréé

Séparation `Weight`/`ETA`, admissibilité contrôlée par `CHECK` dans le constructeur de l'estimateur, `RoutingOptions` pour l'exclusion stricte des péages, `RouterDelegate` pour passer les options par requête, `RouteSegment::GetRoadTypes()` pour mesurer péage et non-revêtu, sous-itinéraires pour les distances aux étapes, `SpeedGroup::Unknown` pour le trafic, `nativeGetRouteEnergyProfile` (Volt, déjà en place) pour l'énergie par route.

## 4. Comparaison avec Valhalla, OSRM, GraphHopper, BRouter

| | Organic Maps (actuel) | Valhalla | OSRM | GraphHopper | BRouter |
|---|---|---|---|---|---|
| Licence | Apache 2.0 | MIT | BSD-2 | Apache 2.0 | MIT ([dépôt](https://github.com/abrensch/brouter)) |
| Langage | C++ | C++ | C++ | Java | Java |
| Hors ligne sur Android | oui, en production | possible, tuiles lourdes, pas d'app de référence | non prévu (serveur, mémoire) | possible (anciennes versions Android), non maintenu | oui (app dédiée) |
| Préparation | graphe dans les cartes MWM | tuiles hiérarchiques | Contraction Hierarchies / MLD : pondérations figées à la préparation | CH (figé) ou LM / flexible (pondérations à la requête) | aucun précalcul, profils scriptés à la requête |
| Pondération à la requête | oui (estimateur C++) | oui (« costing » dynamique, très riche) | non, sauf re-préparation | oui en mode flexible / LM, « custom models » | oui, profils très expressifs |
| Alternatives | 1 (autre stratégie) | via-nœuds + filtrage | via-nœuds (plateaux) | via-nœuds, mode alternatif | méthode de pénalité (« rerun with penalties », [doc](https://brouter.de/brouter/alternatives.html)) |
| Énergie / dénivelé | non pour la voiture | dénivelé pour vélo/piéton | non | élévation dans les modèles | oui (cœur du moteur, vélo) |
| Trafic | structures MAPS.ME désactivées | trafic temps réel par tuiles (« live traffic ») | mise à jour de vitesses par re-préparation | via « custom model » / mises à jour | non |

Ce qu'on en retient pour VoltNav, sans importer de code :

- **OSRM** est exclu pour le téléphone (pondérations figées, conçu pour serveur). Sa méthode des via-nœuds à plateaux est une bonne référence pour les alternatives.
- **Valhalla** a le modèle de coût le plus proche du besoin (coûts dynamiques, séparation coût/temps, trafic par tuile), mais embarquer ses tuiles en plus des MWM doublerait les données et la maintenance. On s'inspire de son « costing » : c'est ce que font `CarWeightProfile` et le futur rebranchement du trafic.
- **GraphHopper** : les « custom models » (multiplicateurs par classe de route, priorité, vitesse) valident l'approche par facteurs ≥ 1. En Java, pas réutilisable dans le cœur C++.
- **BRouter** : la méthode de pénalité (relancer A* en renchérissant les segments déjà utilisés) est la plus simple à greffer sur notre A* pour obtenir une **vraie deuxième route sans péage** ; c'est la prochaine étape (section 9).

## 5. Architecture Routing Engine 2.0

### 5.1 Trois grandeurs séparées

1. **Coût de sélection** (`Purpose::Weight`, secondes « virtuelles ») : temps upstream × facteurs de classe/surface/agglomération + coût d'énergie + coût de virage + pénalités upstream. Jamais affiché.
2. **Temps estimé** (`Purpose::ETA`, secondes réelles) : inchangé par les profils. Il ne contient aucune pénalité VoltNav.
3. **Énergie estimée** (kWh) : calculée par le modèle du véhicule (`EnergyConsumptionEstimator`, Kotlin, apprentissage local) à partir du profil de vitesse de la route retenue. Le petit modèle générique C++ ne sert qu'à classer les routes et n'est jamais montré.

Admissibilité : l'heuristique est la distance à vol d'oiseau divisée par la vitesse maximale du modèle (ou par le plafond `DistanceBiased`). Comme chaque terme VoltNav est un facteur ≥ 1 ou un ajout ≥ 0, le coût de sélection reste ≥ au coût upstream ≥ heuristique. `GetCarWeightProfile` vérifie par `CHECK` qu'aucun profil ne descend sous 1, et le test `Volt_Profiles_NeverBelowUpstreamWeight` le vérifie pour toutes les classes. Prix à payer : l'heuristique est un peu moins serrée, donc A* explore davantage (mesuré en section 6).

### 5.2 Profils (valeurs dans `volt_weighting.cpp`)

| Paramètre | Rapide | Intelligent | Économique | Confort |
|---|---|---|---|---|
| Résidentielle | 1 | 1,3 | 1,3 | 1,5 |
| Zone de rencontre | 1 | 1,6 | 1,6 | 2,0 |
| Voie de service | 1 | 1,3 | 1,3 | 1,5 |
| Non classée (`unclassified`) | 1 | 1,15 | 1,15 | 1,3 |
| Chemin (`track`) | 1 | 2,0 | 2,0 | 3,0 |
| `highway=road` (classe inconnue) | 1 | 1,5 | 1,5 | 2,0 |
| Tertiaire / non classée en agglomération | 1 | ×1,1 | ×1,1 | ×1,2 |
| Non revêtue | 1 | ×1,5 | ×1,5 | ×2,5 |
| Virage ≥ 30° entre deux routes | 0 s | 4 s | 4 s | 8 s |
| Valeur de l'énergie | 0 | 30 s/kWh | 90 s/kWh (180 jusqu'au 16/12, §12) | 30 s/kWh |

Rationnel : une rue résidentielle à 1,3 n'est prise que si elle fait gagner plus de 30 % du temps du tronçon ; une destination dans une rue résidentielle reste atteinte (chaque route candidate paie le même dernier tronçon). 30 s/kWh revient à valoriser l'heure à environ 60 € si le kWh rapide coûte 0,5 € : l'énergie départage les routes de durée voisine sans dominer le temps. 90 s/kWh (Économique) accepte environ 1,5 min de plus pour économiser 1 kWh (180 au départ : trop, voir §12). Le modèle générique vaut 80 + 90·(v/100)² Wh/km (≈ 153 Wh/km à 90 km/h, 232 à 130), ordre de grandeur e-208 / Zoe. **Ces valeurs sont des points de départ à régler par le benchmark et les essais, pas des valeurs validées.**

Rapide = upstream exactement (test `Volt_Profiles_FastIsUpstream`, et identité vérifiée sur le benchmark : section 6). Le profil par défaut, si le réglage est absent, est Intelligent.

### 5.3 Choix des itinéraires

`ChooseRoutes(sansPéage, avecPéage)` reçoit les routes calculées péages évités (meilleure d'abord) et péages autorisés. Si l'utilisateur exclut strictement les péages, la seconde liste est vide et aucune route à péage n'est jamais proposée. Recouvrement = part de la longueur de la plus courte des deux routes qui emprunte les mêmes tronçons (sens ignoré). Une alternative au recouvrement > 0,75 ou plus lente que 1,25× n'est pas montrée. Une route « avec péages autorisés » qui n'a aucun péage n'est pas présentée comme une option à péage. Raisons renvoyées : `BestWithoutToll`, `DifferentWithoutToll`, `TollFaster`, `TollMoreComfortable`, `BestWithToll` (aucune route sans péage n'existe).

Quand le moteur VoltNav est utilisé par l'app, il faut appeler le routeur deux fois (péages évités puis autorisés) : environ deux fois le temps de calcul (mesuré en section 6). Une piste pour réduire ce coût est en section 9.

### 5.4 Recalcul

`DecideSwitch` est une fonction pure : `SwitchNow` si une fermeture **confirmée** touche la route suivie ; sinon `Propose` seulement si le gain dépasse max(3 min, 8 % du temps restant), doublé si l'énergie de la nouvelle route dépasse de 5 % l'actuelle (une énergie inconnue désactive cette règle, elle n'est pas devinée), et au plus une proposition toutes les 5 minutes. Elle n'est pas encore appelée : il manque la recherche périodique d'une meilleure route dans `RoutingSession` (étape 4).

### 5.5 Interfaces communes avec les autres chantiers

- **Trafic (PR #11, fil Traffic Engine, contrat au code ad139601, §4.2 de `docs/volt/reviews/GLOBAL_REVIEW_PR11.md`)** : contrat Kotlin `TrafficOverlay.edgeTraffic(EdgeKey(mwmName, mwmVersion, featureId, segmentIdx, forward), nowMs, freeFlowKmh, passageMs)` (validité jugée à l'heure estimée de passage), lu sur un instantané `TrafficOverlayHolder.current` pris une fois par calcul ; `EdgeTraffic.conflicting` (sources en désaccord) est traité comme incertain qui renvoie uniquement des observations (`NO_DATA`, `STALE`, `FREE_FLOW`, `SLOW`, `CONGESTED`, `CLOSED`, fermeture `CONFIRMED`/`UNCONFIRMED`, âge, source). Le moteur décide coût, ETA et hystérésis. `closure == CONFIRMED` (moins de 30 min, appariement fiable) alimente `SwitchInput::m_confirmedClosureOnCurrent` ; `UNCONFIRMED` ne donne qu'une proposition. Le moteur doit fournir au fil trafic un `RoadGraphView` (candidats proches avec référence normalisée « A16 », chemin orienté entre deux points) via JNI : étape 3.
- **Télémétrie (PR #9, fil OBD2, `docs/volt/TELEMETRY.md`)** : le moteur et `RouteOption.of` ne consomment que `VoltVehicle.snapshot(...)` / `freshBattery` (niveau utilisable, origine, confiance, véhicule) ; jamais de donnée `CAR_HOST`, `UNKNOWN` ou non validée. Sans niveau utilisable, `socPercent = null` et aucune batterie à l'arrivée n'est affichée.
- **Android Auto (PR #7)** : `RouteOption` est la source unique pour le texte « batterie à l'arrivée » (téléphone et voiture) ; `Route::GetRemainingDistancesToCheckpointsM` remplacera `RouteCorridor.kmAhead` une fois exposé en JNI par ce fil.
- **Écran d'itinéraire (PR #8 et refonte demandée)** : la refonte de la préparation d'itinéraire et du panneau de navigation (comparaison des routes, consommation, péages, confort, trafic, recharge, batterie à l'arrivée, paysage qui exploite la largeur) consommera une liste de `RouteOption`. Elle est planifiée en étape 6, sans bloquer l'alpha.
- **IRVE et recharge** : `EVRoutePlanner` continue de travailler sur la route retenue ; l'énergie par route de `RouteOption` permet d'annoncer quelle route demande un arrêt avant même de la choisir.

## 6. Benchmark

### 6.1 Méthode

- Outil : `libs/routing/routes_builder/volt_routing_bench/volt_routing_bench.cpp`, compilé deux fois : dans cette branche (profils VoltNav) et avec `-DVOLT_BASELINE` dans une copie de `main` sans les modifications de `libs/routing` (moteur upstream intact, étiquette `baseline`).
- Données : cartes Organic Maps `261110` (10/11/2026) `France_Picardy_Somme`, `France_Nord-Pas-de-Calais_Pas-de-Calais`, `_Nord`, `_Lille`, téléchargées depuis le CDN Organic Maps. Pas de trafic (aucune source ne couvre ces départements, voir PR #11).
- Scénarios : `tools/volt/routing_bench/scenarios.tsv` (21 trajets : 3 autoroutes à péage, 3 couples de routes parallèles, 2 périurbains, 3 urbains, 5 ruraux, 1 littoral, 2 piétons, 2 vélos).
- Pour chaque trajet : calcul avec péages autorisés et, pour la voiture, avec péages évités ; 3 calculs, médiane du temps de calcul ; route principale + alternative du moteur ; mesures sur la route : durée (ETA du moteur), distance, longueur de petites routes (résidentielle, service, desserte, non classée, chemin, non revêtue), longueur à péage (étiquettes OSM), montée/descente, manœuvres, énergie selon le modèle Kotlin de la e-208 (160 Wh/km à 90 km/h, 1530 kg, récupération 60 %) ; mémoire maximale du processus (`ru_maxrss`).
- Machine : conteneur Linux 4 cœurs, build Release. Les temps sont comparables entre moteurs sur cette machine, pas transposables au téléphone.
- Reproduire : `cmake --build <build> --target volt_routing_bench`, puis `tools/volt/routing_bench/run.sh <binaire> <dossier cartes> <sortie> '' ` et `compare.py <sortie>/*.jsonl`. Le dossier de ressources ne doit pas contenir `data/World.mwm` ni `data/WorldCoasts.mwm` du dépôt (cartes de test qui font échouer tout trajet entre deux cartes) ; `run.sh` s'en occupe.

### 6.2 Résultats

Fichiers bruts : `tools/volt/routing_bench/results-2026-12-16/*.jsonl`, tableaux complets (temps de calcul par trajet, alternatives, manœuvres) : [`comparison.md`](../../tools/volt/routing_bench/results-2026-12-16/comparison.md).

**Identité du profil Rapide.** Sur les 38 calculs (17 trajets voiture × 2 + 4 piéton/vélo), le profil Rapide donne exactement les mêmes routes principales et alternatives (durée et distance au millimètre près) que le moteur upstream intact. Les modifications du code sont donc neutres quand le profil est neutre.

**Piéton et vélo.** Les 4 trajets piéton/vélo sont identiques (durée, distance, alternative) dans les 5 moteurs : les profils ne s'appliquent qu'à la voiture.

**Agrégats voiture** (17 trajets × 2 : péages autorisés puis évités ; route principale) :

| moteur | routes trouvées | durée totale | distance totale | petites routes | énergie (modèle e-208) | manœuvres | temps de calcul total | mémoire max |
|---|---|---|---|---|---|---|---|---|
| upstream | 34/34 | 1430 min | 1600 km | 26,6 km | 279,8 kWh | 884 | 48,8 s | 230 Mo |
| Rapide | 34/34 | 1430 min | 1600 km | 26,6 km | 279,8 kWh | 884 | 50,2 s | 229 Mo |
| Intelligent | 34/34 | 1443 min (+0,9 %) | 1536 km (−4 %) | 16,4 km (−38 %) | 258,7 kWh (−7,5 %) | 828 (−6 %) | 52,3 s (+7 %) | 230 Mo |
| Économique | 34/34 | 1483 min (+3,7 %) | 1467 km (−8 %) | 17,6 km (−34 %) | 230,0 kWh (−18 %) | 908 (+3 %) | 63,4 s (+30 %) | 256 Mo |
| Confort | 34/34 | 1443 min (+0,9 %) | 1546 km (−3 %) | 16,4 km (−38 %) | 260,6 kWh (−7 %) | 838 (−5 %) | 52,2 s (+7 %) | 223 Mo |

« Petites routes » = résidentielle, service, desserte, non classée, chemin, non revêtue. Énergie = modèle Kotlin de la e-208 appliqué au profil de vitesse de chaque route, sans apprentissage ni météo : c'est une estimation, pas une mesure. Le temps de calcul est la médiane de 3 calculs par trajet, sur la machine de test ; l'écart Rapide/upstream (+3 %) donne l'ordre de grandeur du bruit de mesure.

**Route principale par trajet** (durée = ETA du moteur, jamais une pénalité) :

| trajet | péages | upstream | Intelligent | Économique | Confort |
|---|---|---|---|---|---|
| amiens-boulogne | autorisés | 76 min, 129.5 km, 0.5 km pet., 30.5 kWh | 76 min, 127.4 km, 0.5 km pet., 29.9 kWh | 76 min, 127.4 km, 0.5 km pet., 29.9 kWh | 76 min, 127.4 km, 0.5 km pet., 29.9 kWh |
| amiens-boulogne | évités | 132 min, 124.9 km, 3.0 km pet., 17.9 kWh | 132 min, 123.9 km, 3.0 km pet., 17.7 kWh | 132 min, 120.8 km, 3.0 km pet., 16.7 kWh | 132 min, 123.9 km, 3.0 km pet., 17.7 kWh |
| arras-calais | autorisés | 64 min, 109.5 km, 0.9 km pet., 25.2 kWh | 65 min, 110.6 km, 0.4 km pet., 25.5 kWh | 64 min, 109.5 km, 0.9 km pet., 25.2 kWh | 65 min, 110.6 km, 0.4 km pet., 25.5 kWh |
| arras-calais | évités | 96 min, 149.5 km, 0.9 km pet., 30.6 kWh | 97 min, 150.5 km, 0.4 km pet., 30.8 kWh | 125 min, 114.0 km, 1.2 km pet., 15.3 kWh | 97 min, 150.5 km, 0.4 km pet., 30.8 kWh |
| amiens-lille | autorisés | 85 min, 141.8 km, 0.2 km pet., 31.3 kWh | 85 min, 141.8 km, 0.2 km pet., 31.3 kWh | 95 min, 121.3 km, 0.2 km pet., 22.2 kWh | 85 min, 141.8 km, 0.2 km pet., 31.3 kWh |
| amiens-lille | évités | 105 min, 115.3 km, 0.2 km pet., 18.7 kWh | 105 min, 115.3 km, 0.2 km pet., 18.7 kWh | 105 min, 115.3 km, 0.2 km pet., 18.7 kWh | 105 min, 115.7 km, 0.2 km pet., 18.7 kWh |
| amiens-arras | autorisés | 68 min, 100.7 km, 1.2 km pet., 21.9 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh |
| amiens-arras | évités | 70 min, 62.2 km, 0.8 km pet., 8.3 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh | 70 min, 62.1 km, 0.7 km pet., 8.3 kWh |
| abbeville-arras | autorisés | 88 min, 90.9 km, 0.9 km pet., 13.6 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh |
| abbeville-arras | évités | 88 min, 90.9 km, 0.9 km pet., 13.6 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh | 90 min, 77.9 km, 0.8 km pet., 10.0 kWh |
| stomer-boulogne | autorisés | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh |
| stomer-boulogne | évités | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh | 43 min, 51.4 km, 0.9 km pet., 9.1 kWh |
| bethune-lens | autorisés | 24 min, 26.2 km, 0.3 km pet., 4.8 kWh | 24 min, 26.2 km, 0.3 km pet., 4.8 kWh | 26 min, 18.6 km, 0.3 km pet., 2.1 kWh | 24 min, 26.2 km, 0.3 km pet., 4.8 kWh |
| bethune-lens | évités | 26 min, 18.6 km, 0.3 km pet., 2.1 kWh | 26 min, 18.6 km, 0.3 km pet., 2.1 kWh | 26 min, 18.6 km, 0.3 km pet., 2.1 kWh | 26 min, 18.6 km, 0.3 km pet., 2.1 kWh |
| amiens-longueau | autorisés | 11 min, 5.5 km, 3.2 km pet., 0.6 kWh | 12 min, 6.1 km, 0.4 km pet., 0.7 kWh | 12 min, 6.1 km, 0.4 km pet., 0.7 kWh | 12 min, 10.9 km, 0.4 km pet., 1.6 kWh |
| amiens-longueau | évités | 11 min, 5.5 km, 3.2 km pet., 0.6 kWh | 12 min, 6.1 km, 0.4 km pet., 0.7 kWh | 12 min, 6.1 km, 0.4 km pet., 0.7 kWh | 12 min, 10.9 km, 0.4 km pet., 1.6 kWh |
| amiens-nord-sud | autorisés | 11 min, 7.2 km, 0.3 km pet., 0.9 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh |
| amiens-nord-sud | évités | 11 min, 7.2 km, 0.3 km pet., 0.9 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh | 12 min, 6.8 km, 0.3 km pet., 0.8 kWh |
| lille-centre-fives | autorisés | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh |
| lille-centre-fives | évités | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh | 8 min, 4.1 km, 0.2 km pet., 0.4 kWh |
| arras-intra | autorisés | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh |
| arras-intra | évités | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh | 7 min, 3.6 km, 0.2 km pet., 0.5 kWh |
| abbeville-cayeux | autorisés | 35 min, 31.4 km, 0.3 km pet., 3.9 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh |
| abbeville-cayeux | évités | 35 min, 31.4 km, 0.3 km pet., 3.9 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh | 35 min, 31.4 km, 0.1 km pet., 3.8 kWh |
| amiens-vaux | autorisés | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh |
| amiens-vaux | évités | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh | 28 min, 22.0 km, 0.8 km pet., 2.9 kWh |
| montreuil-wailly | autorisés | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh |
| montreuil-wailly | évités | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh | 12 min, 8.0 km, 0.3 km pet., 0.9 kWh |
| doullens-fruges | autorisés | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.6 km, 0.0 km pet., 6.4 kWh |
| doullens-fruges | évités | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.4 km, 0.0 km pet., 6.4 kWh | 52 min, 47.6 km, 0.0 km pet., 6.4 kWh |
| peronne-albert | autorisés | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh |
| peronne-albert | évités | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh | 25 min, 24.1 km, 0.6 km pet., 3.4 kWh |
| berck-letouquet | autorisés | 20 min, 15.0 km, 1.4 km pet., 1.5 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh |
| berck-letouquet | évités | 20 min, 15.0 km, 1.4 km pet., 1.5 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh | 21 min, 15.6 km, 0.1 km pet., 1.6 kWh |

**Ce que montrent ces chiffres**

- *Amiens → Arras, péages autorisés* : upstream prend A29 + A1 (101 km, 68 min, 21,9 kWh dont 81 km à péage). Intelligent prend la route directe sans péage (62 km, 70 min, 8,3 kWh). +2 min pour −39 km et −13,6 kWh. C'est exactement le comportement visé : l'autoroute à péage n'est pas imposée quand elle ne fait presque rien gagner.
- *Abbeville → Arras* : +2 min, −13 km, −3,6 kWh.
- *Amiens → Longueau* : upstream coupe par 3,2 km de rues résidentielles ; Intelligent reste sur les axes (0,4 km de petites routes) pour +1,5 min sur 11 min. *Berck → Le Touquet* : 1,4 → 0,1 km de petites routes pour +0,8 min.
- *Trajets ruraux* (Cayeux, Vaux, Wailly, Fruges, Albert) : mêmes routes et mêmes durées, la destination rurale reste servie ; seuls quelques centaines de mètres de desserte disparaissent quand une route équivalente existe.
- *Urbain dense* (Lille, Arras intra-muros) : aucune différence.
- **Excès du profil Économique** : *Arras → Calais sans péage*, 125 min au lieu de 96 (+29 min, +30 %) pour économiser 15 kWh (estimés). À 180 s/kWh, le profil accepte ce détour ; c'est trop pour un profil proposé à tous. Correction proposée (étape 1) : baisser à ~90 s/kWh et/ou refuser une route Économique plus de 10 % plus lente que la route Intelligente (contrôle après calcul, pas dans A*).
- **Excès du profil Confort** : *Amiens → Longueau*, 10,9 km au lieu de 6,1 km à durée égale (rocade plutôt que traversée). Acceptable pour un profil choisi explicitement, mais à surveiller (+0,9 kWh).
- **Coût de calcul** : +7 % pour Intelligent et Confort, +30 % pour Économique (le coût d'énergie desserre davantage l'heuristique). Mémoire inchangée sauf Économique (+11 %).

**Choix des trois itinéraires (profil Intelligent)** : sur 17 trajets voiture, 3 obtiennent une option à péage plus rapide (Amiens → Boulogne −56 min, Arras → Calais −32 min, Amiens → Lille −20 min), toutes avec raison `TollFaster`. Béthune → Lens : le péage ne fait gagner que 2,4 min, il n'est pas proposé. Seuls 2 trajets (Abbeville → Cayeux, Amiens → Vaux) ont une deuxième route sans péage assez différente (recouvrement ≤ 0,75). Ailleurs l'alternative du moteur est absente, quasi identique (recouvrement 0,92 à 0,95) ou trop lente (> 1,25×). **Conclusion : le générateur d'alternatives upstream ne suffit pas pour « deux routes sans péage réellement différentes »** ; c'est l'étape 2 (méthode de pénalité). Le filtre, lui, fait son travail : aucune fausse alternative n'est montrée.

Alternative upstream (péages évités), nombre de routes et recouvrement, sur les mêmes trajets : voir `comparison.md`. Avec Intelligent, l'alternative `DistanceBiased` devient plus souvent identique à la route principale, ce qui est attendu : les deux stratégies évitent désormais les mêmes petites routes.

**Non mesuré ici** : stabilité de navigation (aucun recalcul simulé), comportement avec trafic (aucune donnée), trajets > 300 km (mode `LeapsOnly`), consommation réelle.

## 7. Limitations et risques

- **Pas de validation réelle.** Les profils changent les routes choisies ; aucune n'a été conduite. Les gains d'énergie sont ceux du modèle e-208 non appris, pas des mesures.
- **Poids précalculés au-delà de 300 km** (mode `LeapsOnly`) : les profils n'agissent qu'aux deux bouts. Régénérer les cartes avec nos poids est hors de portée (nous utilisons les cartes Organic Maps) ; on peut forcer `Joints` plus loin au prix du temps de calcul.
- **Coût de calcul** : facteurs ≥ 1 = heuristique moins serrée = plus de nœuds explorés ; deux appels pour le choix péage/sans péage. Voir les temps mesurés.
- **Valeurs des profils non calibrées** : point de départ argumenté, à ajuster par le benchmark étendu et les trajets réels de Guillaume.
- **Données OSM** : la classe de route et l'étiquette `toll` font foi ; une route mal classée trompe le profil (ex. un `unclassified` qui est un vrai axe). Le prix du péage n'est pas connu (jamais inventé).
- **Comportement par défaut** : depuis le 16/12 (§12), `kDefaultProfile = Fast` : sans réglage, les routes sont celles de l'Alpha 1 ; les autres profils passent par l'interrupteur expérimental.
- **Fichiers upstream touchés** (petits accroches, à surveiller aux fusions) : `edge_estimator.{hpp,cpp}`, `index_graph.cpp`, `index_router.{hpp,cpp}`, `route.{hpp,cpp}`, `CMakeLists.txt` de `libs/routing`, `routing_tests` et `routes_builder`, `routing_tests/route_tests.cpp`.

## 8. Licences

- Code ajouté : Apache 2.0, aucune dépendance nouvelle. Rien n'est copié de Valhalla (MIT), OSRM (BSD-2), GraphHopper (Apache 2.0) ni BRouter (MIT) : seules des méthodes publiées sont reprises.
- Cartes du benchmark : © contributeurs OpenStreetMap, ODbL, via Organic Maps ; non redistribuées dans le dépôt.
- Trafic (pour l'étape 3, porté par la PR #11) : flux Bison Futé « événements » et « vitesses / débits » du réseau national **non concédé**, DATEX II, [Licence Ouverte 2.0](https://www.data.gouv.fr/datasets/62558686864eeafd3af07eac) ([vitesses](https://www.data.gouv.fr/datasets/626113a9e7a3010e25422e7f)), gratuits, réutilisation commerciale permise avec mention. Les autoroutes concédées (Sanef : A1, A16, A26, A29) n'y sont pas. Aucun service payant.

## 9. Prochaines étapes (indépendantes, testables, réversibles)

1. **Calibrer et brancher** : écran de choix du profil (dans les réglages de la PR #8), contre-expertise des valeurs, élargir le benchmark (autres départements, trajets > 300 km, plus d'urbain).
2. **Vraie deuxième route sans péage** : méthode de pénalité (relancer A* en multipliant par ~1,4 le coût des tronçons de la première route) à la place de l'alternative `DistanceBiased`, puis `ChooseRoutes` appelé par `IndexRouter` pour renvoyer jusqu'à 3 routes à l'app.
3. **Trafic** : rebrancher `TrafficStash` sur le `TrafficOverlay` de la PR #11 (vitesse observée → ETA, marge seulement dans le poids, suppression du ×1,8, `NO_DATA` = vitesse du modèle) ; `RoadGraphView` en JNI pour le map-matching. Règles issues de la revue de la PR #11 : un instantané immuable du trafic par calcul d'itinéraire (le même pour les routes avec et sans péage, et pour l'ETA) ; trafic ignoré dès que `mwmVersion` de la clé ne correspond plus à la carte installée ; les facteurs anti-raccourcis s'appliquent par-dessus le trafic, pour qu'un bouchon ne devienne jamais un motif de détour par les rues résidentielles ; fermetures automatiques désactivées tant que la PR #11 n'a pas levé son NO GO.
4. **Recalcul intelligent** : recherche périodique d'une meilleure route dans `RoutingSession` (toutes les 2 à 5 min) passée par `DecideSwitch`.
5. **Énergie adaptative** : apprendre localement, par véhicule, Wh/km par tranche de vitesse et température à partir des trajets OBD2 validés (PR #9), sans télémétrie ; le modèle générique C++ prend alors les coefficients appris (toujours ≥ 0).
6. **Écran de préparation et panneau de navigation** : comparaison des 3 routes à partir de `RouteOption`, paysage qui exploite la largeur.
7. **Dénivelé pour la voiture** : charger les altitudes en voiture et ajouter un coût de montée (la descente ne peut pas rendre le coût négatif sans casser A* : récupération plafonnée).

## 10. Clôture de phase (16/12/2026, gel fonctionnel)

Demandé par Guillaume le 16/12 à 10h24 : confirmer la compilation ARM64, ne corriger que d'éventuelles erreurs, préparer la comparaison avec le moteur historique, vérifier le repli, dire précisément ce qui marche. **Aucun code n'a changé dans cette étape** (documentation seulement). Rien n'est fusionné, la PR #13 reste hors de l'alpha.

### 10.1 Compilation native ARM64

- CI `volt-android` sur la tête `b0479d27` (code identique à `fc26ab77`), job « Debug APK (google, arm64) » n° 153299051530 : `:sdk:buildCMakeDebug[arm64-v8a][organicmaps]` puis `[264/264] Linking CXX shared library …/arm64-v8a/liborganicmaps.so`, `:app:assembleGoogleDebug`, `BUILD SUCCESSFUL in 4m 17s`. Le job « EV module tests and style » est vert aussi.
- Premier passage : échec dans `:libs:car:testDebugUnitTest` au téléchargement Robolectric depuis Maven (réseau, sans lien avec le diff, déjà connu sur d'autres PR) ; relancé une fois, vert.
- Aucune erreur de compilation ni régression trouvée, donc rien à corriger. `routing_tests` (426 tests) et les tests JVM `:libs:ev` (82) étaient verts sur ce même code.
- Ce que cela ne prouve pas : que l'APK se lance, ni qu'un itinéraire calculé sur le téléphone est celui du benchmark Linux. Aucun essai téléphone n'a été fait.

### 10.2 Moteur historique conservé comme repli

- **L'alpha actuelle tourne entièrement sur le moteur historique** : la PR #13 n'est ni dans `main` (3dff4b98) ni dans la branche d'intégration.
- **Aucune ligne du moteur upstream n'est supprimée.** Les accroches ajoutent un facteur et un coût qui valent exactement 1 et 0 en profil `Rapide` (`m_voltWeights` vaut `Fast` par défaut dans `EdgeEstimator`). Le piéton, le vélo et les autres véhicules sont forcés en `Rapide` (`index_router.cpp`, lecture du profil réservée à la voiture).
- **Preuve d'identité** : test `Volt_Profiles_FastIsUpstream` ; benchmark : `volt-fast.jsonl` et `baseline.jsonl` (build `-DVOLT_BASELINE` sur upstream intact) donnent les mêmes durées, distances, classes de route et alternatives sur les 38 calculs.
- **Comment revenir au moteur historique**, du plus léger au plus lourd :
  1. réglage C++ `VoltNavigationProfile=fast` (pris en compte au calcul suivant, caches vidés au changement) ; limite : **aucun écran ne permet de le choisir aujourd'hui**, le réglage n'est pas accessible à l'utilisateur ;
  2. une ligne : `kDefaultProfile = NavigationProfile::Fast` dans `volt_weighting.hpp`, ce qui livre le code sans changer aucune route ;
  3. ne pas fusionner, ou annuler la fusion de la PR (commits séparés, accroches listées au §7).
- Point ouvert pour la décision de fusion : le comportement par défaut de la voiture change (Intelligent). Si Guillaume préfère une première fusion neutre, l'option 2 le permet sans autre développement.

### 10.3 Ce qui est opérationnel, simulé, ou en attente de données externes

| Fonction | État réel | Où ça s'exécute aujourd'hui | Ce qui manque |
|---|---|---|---|
| Profils Rapide / Intelligent / Économique / Confort | **Opérationnel dans le moteur C++** : actif dans l'APK de la PR #13 (Intelligent par défaut) | moteur C++ (Linux, APK arm64 compilé) | écran de choix ; essais réels |
| Pénalisation des petites routes et des virages | **Opérationnel** (fait partie des profils) | idem | calibrage sur trajets réels |
| Coût énergétique dans le choix de route | **Modèle seulement** : formule générique 80 + 90·(v/100)² Wh/km, pas une mesure, pas de dénivelé en voiture | moteur C++ | apprentissage local à partir de données OBD2 validées (PR #9) |
| « kWh » du benchmark | **Estimation** par le modèle e-208 de `:libs:ev`, jamais mesurée | outil de benchmark | relevés réels |
| Choix des 3 itinéraires (`ChooseRoutes`) | **Code testé, non branché** : appelé par le benchmark et les tests, pas par le routeur de l'app | benchmark | appel depuis `IndexRouter` + JNI + écran (§9 étapes 1, 2, 6) |
| Deuxième route sans péage différente | **Insuffisant** : 2 trajets sur 17 seulement | benchmark | méthode de pénalité (§9 étape 2) |
| Hystérésis de recalcul (`DecideSwitch`) | **Code testé, non branché** : `RoutingSession` ne cherche toujours pas de meilleure route en cours de trajet | tests | §9 étape 4 |
| Distances jusqu'aux étapes | **Code C++ testé, non exposé** (pas de JNI) | tests | JNI côté fil Android Auto |
| `RouteOption` (Kotlin) | **Contrat testé, sans utilisateur** dans l'app | tests JVM | écran d'itinéraire |
| Trafic | **Absent du calcul** : le trafic hérité de MAPS.ME est désactivé (`CreateTrafficStash` renvoie `nullptr`), le prototype de la PR #11 n'est pas branché | aucun | fournisseurs externes : flux Bison Futé ouverts limités au réseau DIR non concédé (pas d'A1, A16 sud, A26, A29 Sanef ; aucune vitesse plaçable en Somme / Pas-de-Calais) ; flux complémentaires soumis à demande d'accès non envoyée ; appariement sur graphe réel (`RoadGraphView`) à faire. Sans données, la durée reste celle du modèle de vitesse : **« pas de données » n'est jamais affiché comme « fluide »** |
| Prix des péages | **Inconnu**, jamais inventé (`TollInfo.Tolled(priceEur = null)`) | aucun | source tarifaire ouverte à trouver |
| Fermetures confirmées → bascule immédiate | **Règle codée, aucune source** | tests | trafic (PR #11, NO GO tant que l'appariement n'est pas validé) |

### 10.4 Vérifications sur le benchmark (cartes OM 261110, sans trafic)

Calculées sur les fichiers de `tools/volt/routing_bench/results-2026-12-16/`.

- **Sans péage strict** : les 120 routes calculées « péages évités » (26 upstream, 26 Rapide, 24 Intelligent, 21 Économique, 23 Confort, alternatives comprises) ont **0 m de péage**. L'exclusion reste une contrainte, jamais une préférence.
- **Avec péage** : l'autoroute à péage n'est proposée que si elle fait gagner au moins 5 min et 5 % : Amiens → Boulogne (76 min contre 132), Arras → Calais (65 contre 97), Amiens → Lille (85 contre 105). Béthune → Lens (gain 2,4 min) : non proposée, la route sans péage suffit. Amiens → Arras : Intelligent quitte de lui-même l'A29/A1 à péage pour la route directe (+2 min, −39 km, −13,6 kWh estimés).
- **Petites routes** (résidentiel, desserte, chemins, voies non classées en ville) sur les routes principales voiture : 26,6 km upstream → 16,4 km Intelligent et Confort, 17,6 km Économique ; résidentiel + desserte seuls : 23,0 → 13,5 km. Cas net : Amiens → Longueau, 3,2 → 0,4 km (+1,5 min) ; Berck → Le Touquet 1,4 → 0,1 km (+0,8 min).
- **Destinations rurales** non coupées : les 5 trajets ruraux gardent leur durée à ±0,2 min dans tous les profils (Doullens → Fruges 52,3 → 52,5 min en Confort au pire).
- **Énergie (modèle)** : total des routes principales 279,8 kWh upstream → 258,7 Intelligent (−7,5 %), 230,0 Économique (−18 %), 260,6 Confort. Durée totale : +0,9 % Intelligent, +3,7 % Économique, +0,9 % Confort.
- **Défaut confirmé, non corrigé (gel)** : Économique, Arras → Calais sans péage, 125 min pour 15,3 kWh contre 96 min pour 30,6 kWh. Le gain estimé est réel dans le modèle mais le détour n'est pas acceptable sans plafond de temps ; à traiter au calibrage (§9 étape 1), pas maintenant.
- Piéton et vélo : identiques à l'upstream dans tous les profils.

### 10.5 Protocole de comparaison moteur historique / nouveau moteur

**A. Hors ligne, reproductible (sans téléphone).** À relancer à chaque modification du moteur ou mise à jour des cartes.

1. Construire la référence sur `main` (`-DVOLT_BASELINE`) et la branche, même version de cartes, `tools/volt/routing_bench/run.sh` (exclut les `World*.mwm` de test du dépôt), 3 lancements, médiane des temps.
2. Comparer avec `compare.py`. Critères d'acceptation proposés (à valider par Guillaume ou la contre-expertise) :
   - `Rapide` strictement identique à la référence (sinon régression bloquante) ;
   - piéton et vélo identiques ;
   - 0 m de péage sur toutes les routes « péages évités » ;
   - Intelligent : durée totale ≤ +3 %, aucun trajet à plus de +10 % ou +5 min, petites routes en baisse, trajets ruraux à ±2 % ;
   - Économique : aucun trajet à plus de +15 % (non respecté aujourd'hui : Arras → Calais +30 %) ;
   - temps de calcul ≤ +20 %, mémoire ≤ +15 %.
3. Ajouter à `scenarios.tsv` les trajets habituels de Guillaume (simple ajout de lignes, coordonnées arrondies, pas d'adresse personnelle).

**B. Sur le téléphone, à l'arrêt.** Deux APK : l'alpha (moteur historique) et l'artefact CI de la PR #13 (Intelligent). Pour chaque trajet de la liste : noter la durée, la distance, la présence de péage et une capture de l'aperçu. Attention : les deux APK ont le même identifiant ; si l'installation par-dessus est refusée (signature de debug différente d'une CI à l'autre, à vérifier), il faut désinstaller, ce qui efface les cartes téléchargées. Aucun des deux APK n'a encore été lancé sur le S26 Ultra avec ce code.

**C. Sur la route.** Seulement après B, avec la même liste. Un moteur par trajet (jamais de manipulation en roulant), en alternant les jours et les heures pour ne pas comparer un trajet fluide à un trajet chargé. Relever : temps réel porte à porte, distance, passages par des rues résidentielles ou des chemins jugés inadaptés, ressenti (virages, ralentisseurs), recalculs, consommation lue sur l'ordinateur de bord de la voiture (l'OBD2 seulement une fois validé). Ce qui compte : Intelligent ne doit jamais faire passer par une rue que Guillaume juge inadaptée au transit, ni allonger un trajet rural.

**D. Restitution.** Tableau par trajet (historique / nouveau), avec la source de chaque valeur (mesurée, estimée, lue sur la voiture), ajouté à ce rapport. Aucune conclusion sur le trafic tant qu'il n'est pas branché.

## 11. Évitement personnalisé : étude et propositions (16/12/2026, rien n'est développé)

Demande issue des premiers retours utilisateurs (un proche veut éviter une ville entière, par exemple Paris au départ en vacances) et rattachée par Guillaume à ce chantier. On veut pouvoir éviter une ville, une zone dessinée sur la carte, ou une route précise, de façon temporaire ou permanente. Il faut une solution de repli quand l'évitement rend le trajet impossible, et une explication du surcoût en temps, distance et énergie. Le tout doit aussi marcher pour les véhicules thermiques. **Phase d'étude seulement** : le gel du reste de la PR tient, aucun code n'est écrit avant l'accord de Guillaume.

### 11.1 Ce que le moteur sait déjà faire

- **Exclusions strictes par type de route** : `RoutingOptions` (péage, autoroute, ferry, chemin non revêtu). Le mécanisme est déjà le bon : un tronçon exclu est simplement ignoré par A* (`IndexGraph::GetNeighboringEdges` → `SuitableForOptions`). Il est aussi filtré aux frontières de cartes, y compris en mode longue distance (`LeapsGraph` → `IsRoutingOptionsGood`). L'écran Android « Éviter » existe déjà (`RoutingOptions.java`, JNI `RoutingJni.cpp`).
- **Blocage d'un tronçon** : il n'existe que via le trafic hérité (`SpeedGroup::TempBlock`, facteur 10⁴), et ce trafic est désactivé. Ce n'est pas un vrai interdit : le tronçon reste utilisable si rien d'autre n'existe.
- **Contours de villes** : la carte du monde embarque, pour la recherche, une approximation de chaque ville (`indexer::CityBoundary` : intersection d'un rectangle, d'un losange et d'un rectangle orienté). Elle est disponible hors ligne, mais grossière : elle est convexe et déborde sur les communes voisines.
- **Aucun évitement géographique** (zone, cercle, polygone) n'existe dans Organic Maps.
- **Identifiant de tronçon stable** : déjà défini avec le fil trafic (`EdgeKey(mwmName, mwmVersion, featureId, segmentIdx, forward)`). Il est réutilisable pour « éviter cette route ».

### 11.2 Proposition technique

Un seul objet, `AvoidArea`, couvre les trois cas. Il est appliqué au même endroit que les exclusions existantes, sans nouvelle dépendance ni service en ligne.

| Cas | Représentation | Origine de la géométrie |
|---|---|---|
| Ville entière | polygone + marge en mètres | contour approximatif hors ligne de la carte du monde, résolu côté app (`map`) : le routage n'a pas le droit de dépendre de `search`, couche du même niveau. Montré à l'utilisateur avant validation, avec une marge réglable |
| Zone dessinée | cercle (centre + rayon) ou polygone simple (≤ 64 sommets) | carte : appui long + curseur de rayon, ou points posés |
| Route ou tronçon | liste d'`EdgeKey` + tracé enregistré (coordonnées) | appui sur la route dans l'aperçu d'itinéraire |

Pour chaque évitement :

- **Mode** : « interdit » (exclusion stricte, comme le péage) ou « à éviter si possible » (multiplicateur ≥ 1 sur le coût de sélection seulement, donc A* reste admissible et la durée affichée reste réelle).
- **Durée** : ce trajet seulement, jusqu'à une date, ou permanente. Une plage horaire est possible plus tard.
- **Véhicules** : voiture (électrique ou thermique), éventuellement vélo et piéton. L'évitement ne dépend pas de l'énergie.

Points techniques :

1. **Moteur** : un tronçon dont un point tombe dans une zone « interdite » est refusé au même endroit que `SuitableForOptions`, y compris aux transitions entre cartes. Pour la vitesse, il y a un premier test sur le rectangle englobant de la zone, et le résultat est gardé par tronçon pendant le calcul. Les cartes entièrement contenues dans une zone sont écartées d'emblée.
2. **Longue distance (> 300 km, mode « leaps »)** : les poids entre frontières de cartes sont précalculés et ignorent la zone. Une zone au milieu d'une carte (Paris dans l'Île-de-France) peut donc mener au mauvais passage puis à un échec, ou à un détour, lors du détail du trajet. Parade proposée : filtrer les transitions situées dans la zone (gratuit) ; si le détail échoue, recalculer ce morceau en mode détaillé. C'est le risque principal, il sera mesuré avant de promettre quoi que ce soit.
3. **Départ, arrivée ou étape dans une zone interdite** : sans précaution, il n'y aurait aucune route. Proposition : la zone passe automatiquement en « à éviter si possible » pour ce trajet, et l'app le dit (« votre arrivée est dans la zone évitée »).
4. **Trajet impossible** (zone qui coupe toute route, île, pont unique) :
   - on ne renvoie jamais un simple « aucun itinéraire » ;
   - on recalcule en « à éviter si possible » et on propose cette route en disant combien de kilomètres elle passe dans la zone ;
   - en dernier recours, on propose la route sans évitement, présentée comme telle.
5. **Explication du surcoût** :
   - Le calcul est fait deux fois, avec et sans évitement. On réutilise le même principe que pour péage / sans péage (`ChooseRoutes`).
   - On affiche le surcoût en durée (ETA réelle, pas le coût de sélection) et en distance.
   - L'énergie est affichée seulement pour un véhicule électrique, et marquée « estimée ». Pour un thermique : durée et distance seulement, car aucune consommation de carburant n'est inventée. Le litre sera ajouté si l'utilisateur saisit un jour sa consommation.
   - Ces valeurs vont dans `RouteOption`, avec une raison `AvoidanceApplied` et les zones effectivement contournées.
6. **Mise à jour des cartes** : un `EdgeKey` lié à une version de carte périmée est recalé sur le tracé enregistré (rapprochement géométrique, avec la même règle de confiance que le trafic). S'il n'est pas retrouvé, l'évitement est désactivé et signalé, jamais appliqué au hasard.
7. **Véhicule thermique** : l'évitement lui-même ne dépend d'aucune donnée de batterie. Il faut en revanche un réglage « type d'énergie » pour que le profil Intelligent n'ajoute pas un coût d'énergie électrique à un véhicule thermique. Ce coût est faible (30 s/kWh), mais c'est faux en principe. C'est une petite modification du profil, à faire avec cette étape.
8. **Stockage et vie privée** : les zones restent sur le téléphone (un fichier local, sauvegardé comme les signets), sans envoi ni compte. Une zone permanente autour d'un domicile est une donnée sensible, et elle n'est jamais partagée.
9. **Interface** (à caler sur la refonte UX 2.1, sans la devancer) :
   - un bouton « Éviter… » dans la préparation d'itinéraire (ville / zone / cette route) ;
   - la liste des évitements actifs dans l'écran « Éviter » existant ;
   - dans Android Auto, seulement activer ou désactiver un évitement déjà créé : on ne dessine rien en conduisant.

### 11.3 Découpage proposé (chaque étape indépendante, testable, réversible)

| Étape | Contenu | Test sans téléphone | Dépend de |
|---|---|---|---|
| E1 | `AvoidArea` cercle / polygone en C++, mode « interdit » et « à éviter », départ / arrivée dans la zone | tests unitaires + benchmark avec une nouvelle mesure `zone_m` (mètres parcourus dans la zone) | rien |
| E2 | Longue distance : filtre des transitions + recalcul en mode détaillé si échec | benchmark sur un trajet > 300 km traversant une zone (cartes Île-de-France à télécharger) | E1 |
| E3 | Trajet impossible → repli expliqué ; calcul du surcoût (durée, distance, énergie si électrique) dans `RouteOption` | tests + benchmark | E1, réglage type d'énergie |
| E4 | Éviter une route : `EdgeKey` + tracé, recalage après mise à jour des cartes | tests de recalage sur deux versions de cartes | E1, contrat trafic |
| E5 | Ville : contour hors ligne + marge, prévisualisation | tests sur quelques villes (Amiens, Arras, Lille) | E1 |
| E6 | JNI, stockage local, écrans | téléphone (Guillaume) | E1 à E5, UX 2.1 |

### 11.4 Critères d'acceptation et non-régression

- Sans évitement : itinéraires **strictement identiques** à aujourd'hui sur tout le benchmark, tous profils, piéton et vélo compris.
- En mode « interdit » : `zone_m = 0` sur chaque trajet du benchmark où une route existe hors zone, hors tolérance autour d'un départ, d'une arrivée ou d'une étape située dans la zone.
- Aucun « itinéraire introuvable » sans proposition de repli expliquée.
- Surcoût affiché = différence d'ETA et de distance réelles entre les deux calculs (vérifiable dans le benchmark). Énergie affichée seulement pour un véhicule électrique, et marquée « estimée ».
- Temps de calcul : ≤ +20 % avec 3 zones actives ; mémoire du cache des tronçons bornée.
- Les exclusions existantes (péage, etc.) restent strictes et cumulables avec les zones.

### 11.5 Ce qui n'est pas proposé

- Pas de service de géocodage ou de contours en ligne : le contour hors ligne suffit pour commencer, et il n'y a ni dépense ni dépendance.
- Pas d'évitement « automatique » des villes, déduit du trafic : ce serait un effet Waze, contraire aux règles déjà fixées.
- Pas de partage des zones entre utilisateurs (relève de l'étude communautaire du fil trafic, plus tard).

## 12. Préparation de l'Alpha 2 (16/12/2026)

Gel levé par Guillaume : la PR #13 rejoint l'Alpha 2 (plan `docs/volt/ALPHA2_PLAN.md`, lots A2-7 et A2-8). Pas de nouvel audit : seulement la mise à jour, les prérequis d'entrée, l'étape E1 de l'évitement, la compilation et le benchmark rejoué.

### 12.1 Mise à jour et prérequis d'entrée (A2-7)

| Prérequis | Fait | Preuve |
|---|---|---|
| PR re-ciblée vers `integration/alpha-2` | oui | base de la PR #13 |
| Branche à jour, fusion sans rebase | oui | fusion de `integration/alpha-2` (120 commits) ; seul conflit `docs/volt/ARCHITECTURE.md`, les deux sections gardées. L'Alpha 2 ne touche aucun fichier C++ : les mesures C++ restent comparables |
| Profil `fast` par défaut | oui | `kDefaultProfile = Fast` (C++) et `NavigationProfile.DEFAULT = FAST` (Kotlin) |
| `fast` identique à l'Alpha 1 | oui | benchmark rejoué : les 57 routes (principales et alternatives, avec et sans péage, voiture, piéton, vélo) identiques à la référence upstream relancée le même jour |
| Réglage de profil derrière un interrupteur | oui | Réglages → Navigation → Itinéraire : « Moteur d'itinéraires expérimental », éteint par défaut ; allumé, choix Intelligent / Confort / Économique. L'état vit dans le seul réglage C++ `VoltNavigationProfile` : éteint = `fast`. Pris en compte au calcul suivant |
| Défaut Économique (Arras → Calais) | corrigé | 90 s/kWh au lieu de 180 : Arras → Calais sans péage 96 min (125 avant). Pire écart Économique sur le benchmark : +13 % (Amiens → Longueau, la même que l'anti-raccourci d'Intelligent), critère ≤ +15 % tenu |
| Défaut « 2e route sans péage » | sans effet dans l'app | `ChooseRoutes` n'est pas appelé par l'app : l'Alpha 2 garde l'alternative upstream, comme l'Alpha 1. À traiter avec l'écran de préparation (§9 étapes 2 et 6) |

Benchmark rejoué (cartes OM 261110, sans trafic, `results-2026-12-16-alpha2/`) :

| Profil | Durée totale | Énergie (modèle) | Petites routes | Pire trajet | Péage sur routes « sans péage » | Piéton / vélo |
|---|---|---|---|---|---|---|
| Rapide (défaut) | identique | identique | 26,6 km | 0 % | 0 m | identiques |
| Intelligent | +0,9 % | −7,5 % | 16,4 km | +13 % (Amiens → Longueau, +1,5 min) | 0 m | identiques |
| Économique | +1,7 % | −12,3 % | 17,3 km | +13 % (idem) | 0 m | identiques |
| Confort | +0,9 % | −6,8 % | 16,4 km | +12 % (idem) | 0 m | identiques |

Temps de calcul : la référence upstream et Rapide, lancés l'un après l'autre, diffèrent de −1 %. Entre deux séries lancées à des moments différents sur cette machine partagée, les temps varient de ±15 %. Les écarts de calcul des autres profils (−13 % à +17 % selon la série) sont donc dans le bruit, et ne prouvent ni gain ni perte. Mémoire maximale : 236 Mo. Seuil du plan (≤ +15 %) : non contredit, à confirmer sur téléphone.

### 12.2 Évitement, étape E1 (A2-8)

Implémenté : `libs/routing/volt_avoid.{hpp,cpp}`.

- Une zone est un **cercle** (centre, rayon) ou un **polygone** simple. Elle a deux modes : **interdit** (facteur 10⁴ sur le coût de sélection, comme le blocage hérité du trafic) ou **à éviter si possible** (facteur 3).
- Seul le coût de sélection change : **la durée affichée reste la durée réelle**, et A* reste admissible (facteurs ≥ 1).
- **Il n'y a pas de vraie exclusion**, c'est voulu. Quand aucune route ne contourne la zone, le calcul aboutit quand même et la longueur parcourue dans la zone est mesurable : c'est la base du repli expliqué (E3). Une vraie exclusion aurait donné un « itinéraire introuvable ».
- **Départ, arrivée ou étape dans une zone interdite** : la zone passe d'elle-même en « à éviter si possible » pour ce calcul.
- Appliqué dans `CarEstimator::CalcSegmentWeight`. Il couvre tous les chemins du moteur voiture (graphe détaillé, jonctions, ajustement de route, alternatives) et **tous les types d'énergie** : le moteur ne distingue pas électrique et thermique. Piéton et vélo ne sont pas concernés.
- Point d'entrée : `IndexRouter::SetVoltAvoidAreas`. **Rien n'est encore branché dans l'app** (stockage, JNI, écran : E6). Aucune zone = routes inchangées.
- Le changement de zones vide le cache de la route précédente, comme un changement d'options.

Tests :
- 4 nouveaux tests unitaires (cercle, polygone concave, facteur et priorité du mode le plus strict, assouplissement aux points de passage) ;
- `routing_tests` complet vert (430 tests).

Benchmark (`scenarios_avoid.tsv`, mesure `zone_m`, longueur parcourue dans la zone) :

| Trajet | Sans évitement | Interdit | À éviter si possible |
|---|---|---|---|
| Poix-de-Picardie → Albert, zone Amiens (cercle 4 km) | 48,6 min, 64,7 km, 4,5 km dans la zone | 57,0 min, 66,3 km, **0 km** | 51,0 min, 69,1 km, 1,1 km |
| Béthune → Douai, zone Lens (polygone) | 40,3 min, 49,5 km, 6,4 km dans la zone | 43,6 min, 53,4 km, **0 km** | |
| Abbeville → Amiens centre, arrivée dans la zone interdite | 34,7 min, 3,75 km dans la zone | identique : zone assouplie, route trouvée | |
| Saint-Pol → Douai (zone Arras) ; Berck → Le Touquet (zone Étaples) | ne traversent pas la zone | **identiques** (non-régression) | |

Ces valeurs sont avec le profil Rapide. Avec Intelligent, elles sont équivalentes à ±0,6 min.

Limites connues, laissées pour les étapes suivantes :
- au-delà de 300 km (mode « leaps »), les poids précalculés entre cartes ignorent les zones (E2, P2) ;
- le surcoût n'est pas encore calculé pour l'utilisateur (E3) ;
- éviter une route précise (E4) et une ville par son contour (E5) ne sont pas faits ;
- le test « dans la zone » porte sur les deux bouts et le milieu de chaque tronçon : un long tronçon qui ne fait qu'effleurer une petite zone peut passer inaperçu.

### 12.3 Ce qui reste hors de l'Alpha 2 tant que non validé

- Les profils autres que Rapide restent derrière l'interrupteur, et ne seront activés par défaut qu'après des essais sur route (protocole §10.5).
- Le choix des 3 routes, le recalcul intelligent et le trafic ne sont pas branchés (§9 et §10.3).
- Aucun essai téléphone ni voiture de ce code.

## 13. Gabarit du véhicule, étapes et « Conserver cet itinéraire » : étude (16/12/2026, rien n'est codé)

Retours utilisateurs FB-018 (gabarit) et FB-019 (étapes, mode « Conserver cet itinéraire »), rattachés au lot A2-7 (registre `docs/volt/USER_FEEDBACK.md`). On réutilise l'existant : un seul profil véhicule (`VehicleProfile`, déjà utilisé pour l'énergie), `RouteOption` pour comparer, `DecideSwitch` pour décider, et les zones de l'étape E1 pour éviter.

### 13.1 Gabarit : ce que le moteur sait réellement faire aujourd'hui

- **Aucune restriction de gabarit dans les cartes.** Le générateur d'Organic Maps n'extrait pour la voiture que les accès (`access`, `vehicle`, `motor_vehicle`, `motorcar`, leurs variantes conditionnelles, et les barrières). Voir `generator/road_access_generator.cpp`. Les étiquettes OSM `maxheight`, `maxwidth`, `maxlength`, `maxweight`, `maxaxleload`, `hgv`, `goods` et `motorhome` **ne sont pas dans les fichiers `.mwm`**, ni lues par le moteur. Il n'y a ni profil poids lourd ni profil camping-car natif.
- Nous téléchargeons les cartes d'Organic Maps : impossible d'y ajouter ces données sans produire nos propres cartes, ce qui est hors de portée (serveurs, coût, et décision déjà prise de ne pas le faire pour l'instant).
- Conséquence : **aujourd'hui, VoltNav ne peut garantir aucune compatibilité de gabarit**, et il doit le dire.

### 13.2 Gabarit : proposition

1. **Profil véhicule unique.** On ajoute à `VehicleProfile` : hauteur, largeur, longueur, poids total, remorque (oui/non + longueur et poids de l'ensemble), et catégorie (voiture, utilitaire, camping-car ≤ 3,5 t, camping-car > 3,5 t). Valeurs **nullables** : une valeur inconnue ne déclenche aucun contrôle, et l'app le signale. Le profil sert aussi au thermique : l'énergie reste optionnelle.
2. **Paquet de restrictions hors ligne**, sur le même principe que le paquet IRVE :
   - un script (outil, non embarqué) extrait d'un fichier OSM régional libre (Geofabrik) les voies portant `maxheight`, `maxwidth`, `maxlength`, `maxweight` et `hgv=no`, avec leur tracé et leur valeur ;
   - données OSM sous ODbL : le paquet dérivé reste ODbL, comme les cartes, sans effet sur la licence Apache de l'app ;
   - aucune dépense ;
   - taille et couverture à mesurer sur la France avant tout engagement.
3. **Appariement au graphe** : il faut retrouver le tronçon du moteur qui porte la restriction. Il faut à la fois la proximité et un cap parallèle, sinon un pont limité à 3,5 m « bloquerait » aussi la route qui passe dessus. C'est le même besoin que le trafic (`RoadGraphView`, §9 étape 3) : à construire une seule fois pour les deux.
4. **Application** : une restriction dépassée par le gabarit devient une zone « interdite » de l'étape E1, autour du seul tronçon apparié. Ce cas demande un nouveau type de zone (tronçon tamponné) en plus du cercle et du polygone. Aucun nouveau mécanisme dans A* : c'est l'avantage d'E1.
5. **Vitesses** : pour un ensemble avec remorque ou un véhicule > 3,5 t, plafonner la vitesse de l'ETA aux limites réglementaires françaises, à vérifier et sourcer avant d'être codées. C'est l'ETA seule, sans coût de sélection.
6. **Ce que l'app affiche, sans jamais garantir** :
   - « N restrictions connues vérifiées sur ce trajet, aucune dépassée » ;
   - « données incomplètes : vérifiez la signalisation » ;
   - et, si une restriction ne peut pas être contournée, la route passe quand même, avec un avertissement visible.

   L'absence de donnée n'est jamais présentée comme une compatibilité.

Faisabilité Alpha 2 :
- le profil (1) et un **mode avertissement seul** (passage repéré sur la route calculée, sans changer l'itinéraire) sont réalistes ;
- l'évitement automatique (3-4) dépend de l'appariement partagé avec le trafic et de la mesure du paquet. **P2**, à ne pas promettre pour l'Alpha 2.

### 13.3 Ajout d'une étape : ce qui se passe aujourd'hui

- « Ajouter une étape » depuis une fiche de lieu appelle `RoutingManager::AddRoutePoint(…, optimize = true)`. La nouvelle étape est insérée à la place qui allonge le moins la **ligne droite** entre les points (`CheckpointPredictor`). L'ordre des étapes existantes est conservé, et seule la nouvelle est placée.
- La gestion manuelle des étapes (`ManageRouteController`) et l'ajout de bornes (`VoltRouteCharging`) n'optimisent pas.
- Puis **tout l'itinéraire est recalculé**. Les options (péages…) et, d'après le code, la stratégie de la route choisie (principale ou alternative) sont conservées. Les tronçons non touchés par l'étape devraient donc ressortir identiques.
- Causes possibles du « changement complet » ressenti, **non confirmées sans le cas réel** :
  - (a) une place choisie à vol d'oiseau, qui peut faire faire demi-tour ou changer l'ordre perçu ;
  - (b) le tronçon autour de la nouvelle étape, recalculé sans lien avec l'ancien tracé ;
  - (c) aucun aperçu des différences avant application.

  À vérifier : étendre le benchmark aux trajets avec étape (A→B, puis A→S→B), et mesurer le recouvrement des parties non concernées.

### 13.4 Étapes : proposition (FB-019)

1. **Ordre respecté** : sans demande d'optimisation, la nouvelle étape est placée selon sa projection **le long de l'itinéraire actuel** (là où la route passe le plus près). On n'utilise plus la ligne droite. L'ordre existant n'est jamais modifié. On s'appuie sur la distance le long de la route déjà livrée (`Route::GetRemainingDistancesToCheckpointsM`) ; c'est une petite accroche dans `RoutingManager`.
2. **Optimisation globale seulement sur demande** : le réordonnancement existant (`ReorderIntermediatePoints` sans point ajouté) passe derrière un bouton explicite.
3. **Préférences conservées** : options d'évitement, profil et zones E1 sont relus à chaque calcul. Il faut vérifier que l'ajout d'étape ne les remet pas à zéro : un test par cas.
4. **Différences avant un changement important** : on calcule la route avec l'étape **sans l'appliquer**, puis on compare deux `RouteOption`. Si la durée, la distance, les péages ou l'énergie estimée changent au-delà d'un seuil, l'app propose « appliquer / annuler » avec les écarts. Le seuil sera celui de `DecideSwitch` : max(3 min, 8 %), ou une apparition de péage. Les données sont prêtes, l'écran viendra avec le lot D de l'UX 2.1.
5. **Bornes ajoutées automatiquement** : même chemin, plus une vérification d'atteignabilité, c'est-à-dire la batterie à l'arrivée à chaque borne via `ArrivalEstimate`. Elle n'est faite que si la donnée de batterie est valide (instantané `VoltVehicle`). Sinon, la borne est proposée « sous réserve », jamais présentée comme sûre.

### 13.5 Mode « Conserver cet itinéraire »

- **Aujourd'hui, le moteur recalcule seulement en cas de sortie d'itinéraire** (et sur le trafic, désactivé). Il le fait de préférence en rejoignant l'ancien tracé (`AdjustRoute` à moins de 5 km). Il n'y a donc pas encore de recalcul « non souhaité » à empêcher.
- Le mode devient utile dès que la recherche périodique d'une meilleure route (§9 étape 4) ou le trafic arrivent. Proposition : un indicateur `keepRoute` dans l'entrée de `DecideSwitch`. Quand il est actif, la décision reste `Keep` pour tout gain de temps. Elle ne change qu'en cas de fermeture confirmée, de restriction de gabarit dépassée découverte en route (`SwitchNow`), ou de sortie d'itinéraire (le recalcul existant, qui rejoint l'ancien tracé). C'est quelques lignes et un test, sans risque pour le moteur. L'interrupteur se place dans l'aperçu d'itinéraire (UX 2.1).

### 13.6 Découpage proposé et priorités Alpha 2

| Étape | Contenu | Risque moteur | Priorité proposée |
|---|---|---|---|
| G1 | Champs de gabarit dans `VehicleProfile` + écran Véhicule | nul | P1 |
| G2 | Paquet de restrictions (script, mesure de couverture France) + avertissement seul sur la route calculée | nul (lecture) | P1 si la mesure est bonne |
| G3 | Appariement partagé avec le trafic + évitement par zone E1 « tronçon » | moyen | P2 |
| G4 | Vitesses plafonnées pour remorque et > 3,5 t (ETA) | faible | P2, après sourçage des limites |
| S1 | Placement d'une étape le long de l'itinéraire, optimisation sur demande | faible (accroche `RoutingManager`) | P1 |
| S2 | Aperçu des écarts avant application (`RouteOption`), y compris pour les bornes | nul côté moteur | P1 (données), écran avec l'UX 2.1 |
| S3 | Benchmark avec étapes (recouvrement avant / après) | nul | P1, avant S1 pour mesurer |
| K1 | `keepRoute` dans `DecideSwitch` | nul | P1, branché quand la recherche périodique existe |

Aucune de ces étapes ne modifie le comportement par défaut tant qu'elle n'est pas activée. Le profil Rapide reste identique à l'Alpha 1.

## 14. Portabilité iOS / CarPlay (contrainte ajoutée le 16/12/2026)

L'essentiel du chantier est déjà dans le moteur C++ commun :
- `libs/routing/volt_weighting`, `volt_route_choice` et `volt_avoid` ;
- les accroches dans `edge_estimator`, `index_graph`, `index_router` et `route`.

Ce code n'a aucune dépendance Android. Le réglage `VoltNavigationProfile` passe par `platform/settings`, qui existe aussi sur iOS.

- **Écart trouvé et corrigé** : l'app iOS compile la bibliothèque de routage depuis un projet Xcode qui liste les fichiers un par un (`xcode/routing/routing.xcodeproj`). Les trois fichiers `volt_*` y manquaient, ce qui aurait cassé l'édition de liens sur iOS. Ils y sont maintenant (commit `[ios]`). **Ce n'est pas vérifié par une compilation** : il n'y a ni macOS ni CI iOS ici. Les tests `volt_routing_tests.cpp` ne sont pas ajoutés à la cible de tests iOS.
- **Propre à Android** :
  - l'interrupteur des réglages (`VoltSettings`, `prefs_main.xml`) et l'accès `Config.java` ;
  - `RouteOption` et `NavigationProfile`, en Kotlin pur (`libs/ev`, sans Android) : la logique est mince et peut être réécrite en Swift, ou partagée plus tard via Kotlin Multiplatform.

  La logique qui compte (choix des routes, hystérésis, zones, surcoût) est en C++, donc commune.
- **Règle pour la suite du chantier** :
  - toute logique d'itinéraire nouvelle va en C++ dans `libs/routing`, ou dans `libs/map` pour les étapes (S1) ;
  - chaque nouveau fichier C++ est ajouté à la fois au `CMakeLists.txt` et au projet Xcode correspondant ;
  - les formats stockés sont définis en JSON documenté, lisible par les deux plateformes, et non en préférences Android : zones à éviter (E6), profil véhicule et gabarit (G1), paquet de restrictions (G2).

## 15. Alpha 2 : étapes, zones à éviter, gabarit livrés dans l'app (16/12/2026)

Validé par Guillaume (11h31, 11h36). Tout ce qui suit ne s'applique qu'avec l'interrupteur « Moteur d'itinéraires expérimental » allumé (profil autre que Rapide). Éteint, les trajets, l'ordre des étapes et les écrans sont ceux de l'Alpha 1 : c'est le repli sur le moteur historique.

| Fonction | Accès dans l'app | Code | Tests | Statut |
|---|---|---|---|---|
| Ajout d'étape qui garde le trajet | automatique (fiche lieu « Ajouter une étape », bornes ajoutées par le planificateur) | `volt_stops.*`, accroche `RoutingManager::ReorderIntermediatePoints` | `Volt_StopsAlongRoute` | expérimental, non essayé sur route |
| Écarts avant d'appliquer | boîte « Garder / Retirer l'étape » si durée ≥ max(3 min, 8 %), péage +1 km ou énergie +5 % | `RouteChange` (libs/ev), `VoltRouteChanges` (app), JNI `nativeGetRouteSummary` | `RouteChangeTest` (4) | expérimental, non essayé sur téléphone |
| Optimisation globale de l'ordre | inchangée, facultative (réglage upstream « optimiser » des options d'itinéraire) | upstream | upstream | opérationnel (upstream) |
| Zones à éviter | Réglages > Navigation > Zones à éviter : cercle autour du centre de la carte, rayon, durée, interdite / à éviter, désactiver, supprimer | `AvoidAreasFile` (libs/ev), `VoltAvoidAreas*` (app), `LoadAvoidAreasFile` (C++) | `Volt_Avoid_ParseFile`, `AvoidAreasFileTest` (6), benchmark §12 | expérimental, non essayé sur téléphone |
| Gabarit | Réglages > Navigation > Gabarit du véhicule ; avertissement une fois par destination | `VehicleSize*` (libs/ev), `VoltVehicleSize*` (app) | `VehicleSizeCheckTest` (5) | expérimental : toujours « pas de données », aucune restriction dans les cartes |
| Profils, alternatives, optimisation énergétique | Réglages > Navigation > Itinéraire | §12 | benchmark §12 | expérimental (Rapide = Alpha 1) |

Repli supplémentaire : le réglage C++ `VoltStopPlacement=upstream` remet le placement d'étape d'origine même moteur allumé.

Formats partagés avec iOS : [AVOID_AREAS.md](AVOID_AREAS.md), [VEHICLE_RESTRICTIONS.md](VEHICLE_RESTRICTIONS.md).

Vérifié en local (cloud) : `routing_tests` filtre `Volt_.*` vert, `libs/ev` 412 tests verts, ktlint et detekt `libs/ev` et `app`, compilation Kotlin de l'app, tests Robolectric des réglages (9). Pas de compilation native Android en local : la CI de la PR la fait.

Reporté après l'Alpha 2 (raison) :
- section `vehicle_restrictions` et avertissement par point (données à générer par le fil Cartes, appariement partagé avec le trafic) ;
- zones dessinées en polygone, ville, route (E3, E5 ; il faut un écran de carte) ;
- zones au-delà de 300 km en mode leaps (E2, mesure à faire) ;
- « Conserver cet itinéraire » strict quand le trafic propose mieux (K1, attend l'influence du trafic) ;
- aperçu comparatif avant ajout d'étape (S3, refonte de l'écran de préparation).
