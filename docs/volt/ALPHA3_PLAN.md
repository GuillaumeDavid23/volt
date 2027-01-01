# Plan de l'Alpha 3

Plan consolidé du 16/12/2026. Vision et principes : [`VISION_PRODUCT.md`](VISION_PRODUCT.md). État réel : [`ROADMAP.md`](ROADMAP.md), section Alpha 3. Légende des états : ✅ fait et vérifié · 🟡 fait, non vérifié en conditions réelles · 🧪 expérimental · 🛠️ en cours · ⬜ à faire.

## 1. Branches et règles d'intégration

- `integration/alpha-3` part de `integration/alpha-2` au commit `10b5d82a` (Alpha 2 livrée + diagnostic des essais FB-021…FB-029).
- **L'Alpha 2 continue sa stabilisation sur `integration/alpha-2`, sans attendre l'Alpha 3.** Ses correctifs arrivent dans l'Alpha 3 par **fusion** régulière de `integration/alpha-2` dans `integration/alpha-3` (jamais de cherry-pick ni de copie : une seule version de chaque correctif). Fréquence : après chaque vague de correctifs Alpha 2 validée par la CI.
- Chaque chantier : une branche, une PR brouillon vers `integration/alpha-3`, un rapport court dans `docs/volt/reviews/` pour la contre-expertise. Pas de fusion automatique.
- La CI `volt-android.yaml` couvre déjà `integration/**` (PR #17, #35) : rien à changer. Règles d'économie inchangées (`ALPHA2_PLAN.md` §5).
- Un seul coordinateur ; pas de nouveau fil par chantier tant que deux chantiers ne tournent pas réellement en parallèle.

## 2. Inventaire : ce qui existe, partiellement ou pas du tout

Relevé sur `integration/alpha-2` (`10b5d82a`).

| Domaine | Existant | État | Manque pour la vision |
|---|---|---|---|
| Véhicule | `VehicleProfile` (3 profils électriques), `VoltVehicle` (un seul véhicule global), `VehicleSize` (gabarit saisi), apparence du marqueur | 🟡 | garage multi-véhicules, thermique/hybride, provenance par valeur, tarifs, choix avant trajet → **démarré** (§10) |
| Batterie sans OBD2 | `ManualVehicleDataProvider` (saisie), `SocEstimator` (estimation depuis la dernière valeur fiable avec incertitude), `PriorityVehicleDataProvider` | 🟡 | correction à la borne, apprentissage par type de route, météo |
| Modèle énergétique | `EnergyConsumptionEstimator` (vitesse, dénivelé, température, un facteur appris) ; profil d'énergie de l'itinéraire par JNI (`nativeGetRouteEnergyProfile`) | 🟡 | facteurs ville/route/autoroute, vent, historique ; utilisation des routes réellement parcourues |
| Planification de recharge | `EVRoutePlanner` (Dijkstra sur bornes IRVE du couloir, courbe de charge, marges), `VoltRouteCharging` | 🟡, jamais validé sur route | session de recharge sans OBD2, imprévus, recalcul sans changer l'itinéraire, coût par arrêt |
| Bornes | Pack IRVE embarqué + mise à jour (`IrveCsv`, `IrvePackUpdate`), `ChargerSummary` | ✅ import, 🟡 usage | tarifs par borne (champ texte libre dans l'IRVE statique), disponibilité temps réel |
| Coût | rien | ⬜ | **démarré** : `cost/` (§10) |
| Péages | `TollInfo` (péage présent ou non, jamais le prix), choix « sans péage / avec péage » du Routing Engine 2.0 | 🧪 | tarifs, appariement des gares, classes → **démarré** côté moteur (§10) |
| Itinéraires | Routing Engine 2.0 : profils Intelligent / Confort / Économique / Rapide, 3 itinéraires, étapes qui gardent le trajet, hystérésis `RouteChange`, zones à éviter | 🧪, éteint par défaut | validation route, alternatives sans péage réellement distinctes (2/17 aujourd'hui), coût dans le choix |
| Restrictions | `VehicleSizeCheck` + avertissement « pas de données » | 🧪 | données : aucune restriction dans les cartes OM |
| Trafic | Traffic Engine (DIR, Bison Futé, DATEX II), affichage seul, `TrafficRoutingGate` | 🧪 | influence sur l'itinéraire, prédictif (§3) |
| Guidage | voix système + VoltNav Natural, `AssistanceLevel`, notifications, alertes conformes | 🟡 / 🧪 | niveaux essentiel/normal/détaillé (FB-026), vue d'embranchement (FB-028), arrivée (FB-029), caméra (FB-025) |
| Recherche | Places Engine (packs Somme, Pas-de-Calais), St/Saint, fautes de frappe, volet | 🟡 | recherche « sur mon trajet », vocale (FB-027 cassée), suggestions pendant la saisie (FB-024 lente) |
| Retours | registre `USER_FEEDBACK.md` (FB-001…FB-029), diagnostic des essais | ✅ processus | retour dans l'app |
| Historique | rien (seul le facteur appris est gardé) | ⬜ | carnet de trajets local |
| Android Auto | écrans OM + batterie, texte d'arrivée VE, zones de danger | 🟡 | véhicule, coût, recharge guidée |
| iOS / CarPlay | étude, PoC KMP de `libs/ev` | étude | rien avant validation de l'architecture commune |
| Tests | tests JVM `libs/ev`, Robolectric, CI, banc d'émulateur (PR #41 brouillon) | 🛠️ | scénarios de référence §6, Maestro, DHU |

Limites connues du moteur Organic Maps qui pèsent sur l'Alpha 3 :

- Les cartes `.mwm` ne portent ni prix de péage, ni gares de péage exploitables comme couples entrée-sortie (seulement le tag `toll` sur les routes et les nœuds `barrier=toll_booth`) : l'appariement aux tarifs est à construire.
- Aucune restriction de gabarit (`maxheight`, `maxweight`, `hgv`) dans les cartes servies par OM.
- Le routage est statique (pas de dépendance à l'heure) : le prédictif demande une évolution du moteur.
- Les cartes viennent des serveurs d'OM : pas de diffusion publique sans infrastructure propre (V1).

## 3. Périmètre (décidé par Guillaume le 16/12/2026, 22h)

L'Alpha 3 est la boucle complète **« préparer, rouler, recharger, payer »**, sans la réduire pour livrer vite. Elle comprend : garage multi-véhicules ; catalogue et configuration initiale simple ; sélection du véhicule avant le trajet ; estimation énergétique avec ou sans OBD2 ; correction intuitive du niveau de batterie ; planification automatique des recharges ; accompagnement pendant la recharge (durée, puissance de la borne, caractéristiques du véhicule) ; confirmation du niveau avant de repartir ; coût de l'énergie, des recharges publiques et des péages ; comparaison intelligente des itinéraires ; choix des routes sans détours inutiles par les petites routes ; interface moderne, simple et cohérente ; intégration progressive des retours utilisateurs (locaux).

Limitations validées : pas d'immatriculation (catalogue marque, modèle, année, motorisation) ; dimensions enregistrées mais aucun guidage spécifique promis tant que les données manquent ; trafic prédictif en étude sans bloquer la livraison ; aucune fonction qui demande une infrastructure communautaire, mais retours locaux conservés et améliorés.

**Définition de « terminé »** : un moteur n'est terminé que lorsqu'il est intégré à l'application, utilisé par l'interface et validé par les scénarios fonctionnels complets du §6 (et par un essai téléphone ou Android Auto quand le scénario le demande). La simplicité et la modernité de l'interface sont des critères d'acceptation à part entière. Positionnement : plus simple qu'ABRP, itinéraires plus intelligents que Waze.

| Lot | Contenu | Jalon |
|---|---|---|
| A3-0 | Socle : branche, plan, fusion régulière de l'Alpha 2, scénarios de référence | J0 |
| A3-1 | **Garage** : modèle multi-motorisations, provenance, fichier versionné, migration du profil actuel, écran simple, choix avant trajet, suggestion par adaptateur OBD2 | J1 |
| A3-2 | **Catalogue et configuration initiale** : électriques (OpenEV Data) et thermiques (ADEME Car Labelling) ; étape facultative au premier lancement ; repli saisie manuelle | J2 |
| A3-3 | **Smart Range avec ou sans OBD2** : niveau au départ, estimation sur la route réellement parcourue, correction en un geste à l'arrêt, incertitude, apprentissage prudent | J3 |
| A3-4 | **Charge** : arrêts planifiés (durée, niveau à l'arrivée et au départ) ; session de recharge proposée, jamais supposée ; estimation progressive selon la durée, la borne et la courbe du véhicule ; confirmation avant de repartir ; recalcul sans changer l'itinéraire ; imprévus | J4 |
| A3-5 | **Coût** : électrique (origine de l'énergie, pertes, arrêts, énergie conservée), thermique, hybride rechargeable ; tarifs par véhicule | J5 |
| A3-6 | **Péages** : moteur + tables datées, appariement des gares sur l'itinéraire ; APRR/AREA puis autres réseaux, « péage, prix inconnu » ailleurs | J5 |
| A3-7 | **Comparaison d'itinéraires** : durée totale / coût / recharges / batterie à l'arrivée / péages, phrase d'intérêt ; téléphone et Android Auto | J6 |
| A3-8 | **Choix des routes** : validation des profils sur route, alternatives sans péage distinctes, pas de détours pour quelques secondes, conservation de l'itinéraire choisi, coût dans le choix | J6 |
| A3-12 | **Retours utilisateurs locaux** : « Comment s'est passé votre trajet ? » (rarement, choix rapides, commentaire facultatif), signalement d'itinéraire, export par l'utilisateur vers le registre `USER_FEEDBACK.md` ; rien n'est envoyé automatiquement | J7 |
| A3-UI | **Interface** : design system appliqué à tous les nouveaux écrans, parcours en ≤ 5 gestes, tests « première ouverture » | tous les jalons, recette en J7 |
| Hors Alpha 3 | Vue d'embranchement (FB-028), recherche « sur mon trajet », carnet de trajets, comparaison entre véhicules ; niveaux de verbosité, arrivée et caméra restent dans la stabilisation de l'Alpha 2 (FB-025, FB-026, FB-029) | 3.x |
| S-1…S-6 | Chantiers stratégiques : infrastructure cartographique, sources de trafic et prédictif, données automobiles, tarifs péages et bornes, portabilité iOS, architecture communautaire | études, sans dépense |

Jalons : chacun est une ou plusieurs PR indépendantes vers `integration/alpha-3`, avec APK, scénarios du §6 qui le concernent et rapport de contre-expertise. J7 = recette complète de la boucle, tests « première ouverture », livraison de l'APK Alpha 3.

## 4. Dépendances et critères d'acceptation

```
A3-1 Garage ──┬─> A3-3 Smart Range ──> A3-4 Charge ──┐
              ├─> A3-5 Coût <── A3-6 Péages          ├─> A3-7 Comparaison ──> Android Auto
A3-2 Catalogue┘                  A3-8 Routing ───────┘
```

Parallélisables dès maintenant : A3-1/A3-5/A3-6 (moteurs purs, déjà démarrés), A3-2 (données), A3-8 (C++), A3-12 (retours locaux). A3-7 attend A3-1, A3-4, A3-5.

| Lot | Critères d'acceptation (tous obligatoires) |
|---|---|
| A3-1 | App pleinement utilisable avec un garage vide ; migration du profil et du gabarit existants sans perte (test) ; aucun changement de véhicule pendant une navigation sans confirmation à l'arrêt (test) ; chaque valeur affiche sa provenance ; fichier `volt_garage.json` versionné, lu par une version future sans perte (test) |
| A3-2 | Licence de chaque source vérifiée et notée dans `docs/volt/licenses/` ; préremplissage marqué « constructeur » ou « fournisseur » ; véhicule absent → saisie manuelle en moins de 6 champs |
| A3-3 | Sans OBD2, niveau estimé à ±5 points après 100 km sur le banc de trajets enregistrés ; incertitude affichée ; correction en un geste à l'arrêt ; scénarios 7, 8, 15 verts |
| A3-4 | Aucune session de recharge démarrée sans action de l'utilisateur ; énergie délivrée ≠ énergie stockée ; courbe prudente si inconnue ; recalcul après correction sans changer l'itinéraire choisi ; scénarios 6, 9, 16 verts |
| A3-5 | Aucun double comptage (identité testée : énergie utilisée = énergie de départ utilisée + payé en route − conservé) ; aucun tarif inconnu compté zéro ; seuls les réglages utiles à la motorisation sont montrés |
| A3-6 | Un tarif inconnu n'est jamais gratuit ; tables datées et sourcées ; écart ≤ 0,10 € avec la grille officielle sur 20 trajets APRR de référence |
| A3-7 | Parcours §6 de la vision en ≤ 5 gestes ; phrase d'intérêt seulement si l'écart est significatif (≥ 3 min ou ≥ 0,50 €) ; détails techniques sur demande ; rendu Android Auto conforme aux gabarits Car App |
| A3-8 | Seuils V5 de l'Alpha 2 tenus sur le banc Somme/Pas-de-Calais ; plus de 500 m de petites routes en plus seulement si gain ≥ max(5 min, 10 %) ; essai routier documenté avant activation par défaut |
| Tous | Tests unitaires métier, scénario de référence correspondant, mesure de performance avant/après, ROADMAP honnête, rapport de contre-expertise |

## 5. Sources de données, licences et limites

Vérifiées en ligne le 16/12/2026. Rien n'est intégré à l'APK avant contrôle de la licence exacte du fichier téléchargé.

| Besoin | Source | Licence | Limites | Statut |
|---|---|---|---|---|
| Caractéristiques des électriques (batterie, recharge, courbes) | [OpenEV Data](https://open-ev-data.github.io/1.4.x/governance) | données CDLA-Permissive-2.0, code Apache 2.0 | couverture et qualité des courbes à mesurer sur nos modèles cibles | à étudier (A3-2) ; licence compatible avec une version payante |
| Consommation et CO2 des véhicules vendus en France | [ADEME Car Labelling](https://www.data.gouv.fr/datasets/ademe-car-labelling) | Licence Ouverte 2.0 | valeurs WLTP (optimistes) ; champs à lire dans le lexique | à étudier (A3-2) |
| Prix des carburants par station | [Prix des carburants, flux instantané v2](https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree) (DGCCRF) | Licence Ouverte 2.0 | mise à jour toutes les 10 min ; connecté seulement | 3.x (comparaison des stations) ; tarif moyen prérempli possible en A3 |
| Péages APRR et AREA (couples entrée-sortie, par classe) | [Tarifs autoroutes APRR](https://www.data.gouv.fr/datasets/tarifs-autoroutes-aprr), extraction des grilles PDF officielles par un particulier | Licence Ouverte 2.0 | fichiers 2023 à 2026 ; extraction non officielle, à recouper avec les PDF ; autres réseaux absents | premier réseau du Toll Engine (A3-6) |
| Péages en flux libre (portiques) | [Autoroutes et péages en flux libre](https://www.data.gouv.fr/datasets/autoroutes-et-peages-en-flux-libre) | Licence Ouverte 2.0, attribution nominative | liste non exhaustive | A3-6 |
| Autres réseaux (Sanef, Vinci…) | grilles tarifaires PDF publiées par les concessionnaires | à vérifier réseau par réseau | extraction à écrire ; conditions de réutilisation à lire | S-4 |
| Bornes | IRVE statique consolidée (déjà intégrée) | Licence Ouverte 2.0 | tarifs en texte libre, souvent absents ou ambigus | tarif de borne utilisé seulement s'il est lisible et marqué fiable |
| Disponibilité des bornes | IRVE dynamique | à vérifier | couverture partielle | S-4 ; jamais présentée comme certaine |
| Gabarit | OSM (`maxheight`, `maxweight`) dans nos propres cartes | ODbL | absent des cartes OM | dépend de S-1 |
| Immatriculation | aucune source ouverte et gratuite connue | — | API commerciales payantes | écarté sans validation |

## 6. Scénarios de référence

Chaque scénario a une version automatisée (JVM ou Robolectric, données figées) et, quand c'est possible, une version émulateur (trace GPS rejouée, PR #41). Les trajets réels utilisent la zone déjà mesurée (Somme, Pas-de-Calais) pour comparer avec le banc du Routing Engine.

| # | Scénario | Données figées | Automatisable |
|---|---|---|---|
| 1 | Petit trajet urbain (Amiens centre) | trace GPS + carte | émulateur |
| 2 | Trajet rural (Abbeville → Le Crotoy) | idem | émulateur |
| 3 | Autoroute (Amiens → Lille, A1) | idem | émulateur |
| 4 | Avec péage (Arras → Calais, A26) | table de péage de test | JVM + émulateur |
| 5 | Électrique sans recharge | profil e-208, 80 % | JVM |
| 6 | Électrique avec plusieurs recharges (Amiens → Lyon) | bornes IRVE figées | JVM |
| 7 | Électrique sans OBD2 | niveau saisi | JVM + émulateur |
| 8 | Correction manuelle de batterie | session de recharge simulée | JVM |
| 9 | Borne indisponible | borne marquée hors service | JVM |
| 10 | Trafic important | flux DATEX II figé | JVM |
| 11 | Ajout d'une étape | itinéraire choisi + étape | émulateur |
| 12 | Changement de véhicule | garage électrique + thermique | JVM |
| 13 | Sans Internet | réseau coupé | émulateur |
| 14 | Arrivée dépassée, stationnement | trace qui dépasse la destination | émulateur |
| 15 | Perte du GPS ou de l'OBD2 | trace avec trou, simulateur OBD | JVM + émulateur |
| 16 | Trajet impossible énergétiquement | batterie 10 %, pas de borne compatible | JVM |
| 17 | Tarifs inconnus (péage, borne) | tables vides | JVM |

Tests manuels obligatoires avant de déclarer une fonction opérationnelle : téléphone (S26 Ultra), Android Auto (voiture ou DHU), avec et sans OBD2.

## 7. Tests « première ouverture »

Trois à six personnes réelles, pseudonymisées comme dans `USER_FEEDBACK.md` : une habituée de Waze, une débutante en électrique, un conducteur thermique, une personne avec deux véhicules, une sans OBD2, une peu à l'aise avec le numérique. Cinq tâches chronométrées (ajouter son véhicule, préparer un trajet, comprendre le coût, corriger la batterie, relancer un guidage), sans aide. On note les blocages réels, pas les opinions. Rien n'est envoyé hors du téléphone.

## 8. Performances

Mesures avant/après pour toute PR concernée, sur l'APK x86_64 (émulateur, rapide) puis arm64 (téléphone) : démarrage à froid, première réponse de recherche, calcul d'itinéraire (série Somme/Pas-de-Calais, comparer des séries lancées l'une après l'autre : bruit ±15 %), recalcul, images perdues sur la carte, mémoire, taille de l'APK et des données. Une régression de plus de 5 % doit être justifiée dans la PR.

## 9. Décisions demandées à Guillaume

| # | Décision | Proposition |
|---|---|---|
| D1 | Périmètre de l'Alpha 3 | **décidé le 16/12** : boucle complète (§3), sans réduction pour livrer vite |
| D2 | Étape « Votre véhicule » facultative au premier lancement (changement d'expérience) | **décidé** (configuration initiale simple demandée) : ignorable, app complète sans véhicule ; depuis le 16/12 22h33 (autonomie J1-J7), captures dans le rapport de jalon au lieu d'une maquette préalable |
| D3 | Sources catalogue : OpenEV Data (CDLA-Permissive-2.0) et ADEME (Licence Ouverte 2.0) | **appliqué en J2** après lecture des fichiers exacts : licences compatibles avec une version payante, texte CDLA livré avec les données ([`VEHICLE_CATALOG.md`](VEHICLE_CATALOG.md)) |
| D4 | Tarifs APRR/AREA extraits par un particulier (Licence Ouverte 2.0) | oui comme premier réseau, recoupés avec les grilles officielles, mention de la source à l'écran |
| D5 | Immatriculation, communauté en ligne, prédictif, guidage gabarit | **décidé le 16/12** : limitations validées (§3) |

## 10. Démarré le 16/12/2026

Moteurs purs dans `android/libs/ev`, sans interface ni branchement dans l'app (donc rien n'est « terminé » au sens de la note) :

- `garage/Provenance.kt` : provenance commune (mesurée, constructeur, fournisseur, manuelle, estimée, simulée, inconnue), valeur sourcée, ordre de préférence.
- `garage/GarageVehicle.kt`, `garage/Garage.kt` : véhicule multi-motorisations (électrique, essence, diesel, hybride, hybride rechargeable ; voiture, utilitaire, camping-car), batterie, carburant, gabarit, classe de péage (déduite seulement quand les règles ne laissent aucun doute), tarifs, adaptateur OBD2 ; sélection sans changement silencieux en navigation ; courbe de charge prudente si inconnue ; passage vers `VehicleProfile` pour les moteurs existants.
- `garage/GarageFile.kt` : fichier `volt_garage.json` versionné et migration depuis le profil actuel.
- `cost/` : `Money` (connu ou inconnu, jamais zéro par défaut), tarifs par véhicule, coût électrique premier entré premier sorti (énergie utilisée, payé en route, conservé à l'arrivée), coût carburant, `TradeOff` (minutes gagnées contre euros).
- `toll/TollEngine.kt` : tables datées par réseau, classes, barrières ouvertes et systèmes fermés, estimation partielle jamais présentée comme un total.
- 33 tests JVM ; `:libs:ev:testDebugUnitTest`, `ktlintCheck`, `detektCheck` verts en local.

Jalon J1 (même PR, en cours) :

- Écran « Mes véhicules » (Réglages > Conduite) : liste, véhicule actif, ajout depuis le catalogue (3 profils VoltNav en attendant OpenEV Data) ou à la main (nom, énergie, capacité utile obligatoire en électrique, consommation en kWh ou l aux 100 km et puissance DC facultatives, remplacées par des estimations prudentes marquées « estimation »), renommer, supprimer ; provenance affichée à côté de chaque valeur.
- `VoltGarage` : fichier dans les fichiers de l'app ; premier garage construit à partir de l'existant (profil OBD2 choisi au laboratoire, ou e-208 2020 historique si le conducteur avait saisi un niveau ou un gabarit), gabarit repris une fois le cœur prêt ; un nouvel utilisateur garde un garage vide et VoltNav fonctionne comme avant.
- `VoltSetup` : le véhicule actif alimente les estimations (`GarageEntries.energyProfile`) ; un véhicule sans batterie n'a aucune donnée de batterie ; changer de véhicule efface le niveau saisi pour l'ancien ; en navigation, changement seulement après confirmation ; choisir un profil OBD2 au laboratoire choisit aussi ce véhicule dans le garage.
- `VoltVehicleSize` lit et écrit le gabarit du véhicule actif (l'ancien fichier reste écrit).
- Tests : `GarageEntriesTest`, `GarageMigrationTest` (JVM), `VoltGarageTest` (Robolectric, sans le cœur natif).
- Préparation du trajet : ligne « véhicule » au-dessus de la batterie à l'arrivée (`VoltRouteVehicle`), changement en un geste qui recalcule l'itinéraire planifié (autonomie, recharges) ; masquée pendant le guidage.
- L'adaptateur OBD2 choisi est associé au véhicule actif (`obdAdapter`).
- Option « Demander le véhicule avant chaque nouveau trajet » (écran « Mes véhicules », visible à partir de deux véhicules) : le choix s'ouvre une fois par nouvelle destination.
- L'adaptateur OBD2 n'est interrogé que pour le véhicule auquel il appartient (`ObdOwnership.mayRead`) : celui avec lequel il a été associé, ou, pour un adaptateur réglé avant le garage, le véhicule du profil OBD2 du laboratoire ; le profil OBD2 (les PID) doit être celui de ce véhicule. Sinon, aucune lecture : on n'affiche jamais comme « mesuré » le niveau d'une autre voiture.
- Reporté (hors J1, décision technique) : suggestion automatique du véhicule quand son adaptateur se connecte. Le téléphone ne retient qu'un adaptateur (laboratoire) et ne scanne pas les autres ; une détection fiable demanderait un scan Bluetooth en tâche de fond, coûteux pour le téléphone et inutile tant qu'un seul adaptateur est réglé. La logique pure existe (`Garage.suggestionForAdapter`), à brancher quand plusieurs adaptateurs seront gérés. Reste J1 : essai téléphone.

Jalon J2 (même PR, en cours) :

- Catalogue ouvert livré dans l'APK (`assets/volt/vehicle_catalog.json`, 0,36 Mo) : 760 électriques vendues en France (OpenEV Data) et 558 thermiques, hybrides et hybrides rechargeables (ADEME). Génération, format, licences et limites : [`VEHICLE_CATALOG.md`](VEHICLE_CATALOG.md).
- `VehicleCatalog` (`android/libs/ev`) : lecture, recherche tolérante (« e208 », « Kona 2024 », accents et tirets ignorés), profils VoltNav en tête ; création du véhicule avec la provenance de chaque valeur (« source de données » pour le catalogue, « estimation » pour la consommation tirée du WLTP × 1,2, la courbe prudente et les valeurs par défaut).
- Écran d'ajout : un seul champ de recherche dans un volet plein écran, deux gestes pour un véhicule listé ; « Mon véhicule n'est pas dans la liste » mène au formulaire manuel ; sources et licences affichées en bas.
- Première configuration : une seule fois, sur la carte, si le garage est vide et qu'aucun itinéraire n'est affiché, un volet « Quel véhicule conduisez-vous ? » (Choisir mon véhicule / Plus tard). « Plus tard » est définitif ; le garage reste dans Réglages.
- Constat critique : OpenEV Data est inégale (e-208 2023 avec les valeurs 2020, capacité brute pour 2024-2025, Kona 2023 de première génération). D'où la provenance affichée, la correction dans « Mes véhicules » et les profils VoltNav en tête.
- Correction des valeurs : bouton « Modifier » sur chaque véhicule (nom, capacité, consommation à 90 km/h, puissances DC et AC, ou consommation carburant), chaque champ prérempli avec sa provenance ; une valeur changée devient « saisie par vous » (`GarageVehicle.corrected`), une puissance DC corrigée remplace la courbe prudente mais jamais une courbe publiée ou mesurée.
- Flow Maestro `tools/volt-e2e/flows/garage.yaml` (offre, recherche « kona 2024 », véhicule listé avec sa provenance) ; les autres flows répondent « Plus tard » à l'offre (`sub/welcome.yaml`). À rejouer sur l'émulateur du PC (la CI ne lance que le smoke et les tests instrumentés).
- Tests : `VehicleCatalogTest` (JVM, dont le fichier livré entier), `VoltCatalogTest` (Robolectric : lecture de l'asset, électrique du catalogue qui alimente la batterie, hybride sans source de batterie, offre unique).

Jalon J3, Smart Range (même PR, en cours) :

- Apprentissage de la consommation **par véhicule** (`range/ConsumptionLearner.kt`) : le `SocEstimator` signale chaque tronçon entre deux niveaux fiables (OBD2 ou saisis) avec l'énergie prévue par le modèle ; les tronçons sont cumulés en fenêtres d'au moins 20 km et 8 points de batterie (l'arrondi d'un niveau pèse peu) ; une recharge, une conduite sans GPS de plus de 5 min ou un niveau non fiable ferment la fenêtre ; un écart observé/prévu hors 0,6-1,6 est ignoré (niveau mal saisi) ; chaque fenêtre déplace le facteur d'au plus 30 % de l'écart, borné à 0,75-1,4, appliqué seulement après deux fenêtres et 40 km. Fonctionne avec ou sans navigation, avec ou sans OBD2 ; appris sur des niveaux saisis, il reste une « estimation », jamais une mesure.
- Le facteur est enregistré avec le véhicule (`GarageVehicle.learned`, `volt_garage.json`) et appliqué sans relancer l'adaptateur. Correction d'un défaut existant : le facteur global de l'Alpha 2 (appris seulement en navigation avec OBD2) passait d'un véhicule à l'autre ; il est repris une fois sur le véhicule conduit alors, puis `TripEnergyMonitor` n'est plus branché.
- Saisie et correction du niveau en un geste (`ui/VoltBatteryPicker.kt`) : curseur 0-100 positionné sur la valeur que VoltNav croit, boutons − / + pour l'unité, « Valider ». Remplace l'ancienne boîte de saisie numérique partout (écran véhicule, laboratoire OBD2).
- Préparation du trajet : avec un véhicule électrique sans niveau utilisable, la ligne batterie devient « Niveau de batterie au départ ? Touchez pour l'indiquer » au lieu de disparaître ; avec un niveau, elle montre « Départ : 62 % · saisie par vous · il y a 3 min · touchez pour corriger ».
- Tests : `ConsumptionLearnerTest` (7, dont le passage par `SocEstimator`), `GarageFileTest` (persistance), `VoltGarageTest` (facteur propre à chaque véhicule, reprise de l'ancien facteur).
- Limite honnête : le critère « ±5 points après 100 km sur le banc de trajets enregistrés » n'est pas vérifié, faute de trajets enregistrés avec niveaux de référence ; la température n'est pas encore une entrée du modèle (le facteur appris mélange les saisons). À mesurer pendant les essais avec le nouvel adaptateur OBD2.

Jalon J4, accompagnement à la borne (même PR) :

- Moteur pur `charge/ChargeSession.kt` (`android/libs/ev`) : niveau estimé minute par minute à partir du niveau au branchement, de la puissance de la borne (AC plafonnée par le chargeur embarqué, ralentie au-delà de 95 % ; DC limitée par la courbe du véhicule) et du rendement (0,93 DC, 0,88 AC, les mêmes que le coût). L'incertitude grandit de 10 % de ce qui a été ajouté. La puissance réelle et le niveau visé se changent en cours de session sans fausser ce qui est déjà compté.
- Écran « Recharger » (`VoltChargeActivity`) : avant, puissance affichée sur la borne (3,7 à 300 kW), niveau visé, durée prévue ; pendant, niveau estimé avec son incertitude, temps restant, énergie tirée, rafraîchi toutes les 10 s ; « Je repars : confirmer le niveau » ouvre le curseur prérempli sur l'estimation, le niveau validé devient la référence de la batterie et l'arrêt est enregistré pour le coût du trajet (J5). « Arrêter sans enregistrer » annule. La session survit à un redémarrage (`VoltChargeStore`).
- Une recharge n'est jamais supposée : l'écran ne s'ouvre jamais tout seul. En navigation, quand la voiture atteint un arrêt de recharge ajouté par VoltNav, une barre discrète « Recharge à … ? Suivre » propose l'écran, prérempli avec la puissance de la borne et le niveau de départ du plan (`VoltChargeOffer`, une seule fois par arrêt, accroche d'une ligne dans `NavMenu.updateBattery`). Hors navigation : bouton « Recharger » de l'écran véhicule (électrique seulement).
- Limites : VoltNav ne lit pas la borne ; sans OBD2 pendant la charge, tout est estimé et affiché comme tel ; recalcul de l'itinéraire après une recharge plus courte ou plus longue que prévu non automatique (le niveau confirmé alimente l'estimation d'arrivée, pas encore un nouveau plan) ; Android Auto non concerné (l'écran se manipule à l'arrêt, sur le téléphone).
- Tests : `ChargeSessionTest` (6, JVM), `VoltChargeStoreTest` (3, Robolectric : reprise après redémarrage avec changement de puissance, arrêt enregistré, annulation), flow Maestro `charge.yaml` (à rejouer sur l'émulateur du PC).

Jalon J5, coûts (même PR) :

- Ligne « coût » sous la batterie dans la préparation d'un trajet en voiture (`ui/VoltRouteCost.kt`) : « ≈ 4,10 € d'énergie · sans péage » ou « · péage sur 85 km, prix inconnu », avec en dessous « Prix indicatifs · touchez pour mettre les vôtres » ou « Vos prix ». Énergie = consommation du modèle sur le profil réel de l'itinéraire (vitesses, apprentissage J3), répartie selon `TripCostEngine` (énergie de départ au prix maison, puis énergie des recharges prévues au prix des bornes, pertes comprises). Thermique : litres × prix à la pompe, sinon « coût inconnu ».
- Prix par véhicule (`ui/VoltTariffsDialog.kt`) : maison, heures creuses et leur part, borne AC, borne DC, ou carburant ; bouton « Prix » de « Modifier » dans Mes véhicules, ou toucher la ligne coût. Un champ laissé sur la valeur indicative reste une valeur par défaut, un champ modifié devient « votre prix », un champ vidé est inconnu.
- Prix indicatifs (`cost/RouteCostQuote.kt`, `TariffDefaults`) : électricité 0,2001 €/kWh (Tarif Bleu option Base 6 kVA TTC au 1er août 2026, CRE délibération 2026-147), bornes AC 0,30 et DC 0,60 €/kWh (milieu des fourchettes publiées, Electroverse avril 2026), toujours « estimation » avec leur source. Pas de prix de carburant par défaut : il varie trop d'une station à l'autre.
- Péages (A3-6) bloqués pour cette version : l'appariement des gares de l'itinéraire avec les grilles APRR/AREA demande un travail C++ (barrières et sorties sur la route, sens, système fermé) et la vérification des grilles extraites par un particulier ; non fait cette nuit. Ce qui est livré : la longueur à péage du trajet lue dans la carte, affichée « prix inconnu », et le total jamais calculé sans le péage. Une carte sans information ne vaut pas « sans péage » (« péages non vérifiés »).
- Recharges prévues : énergie de chaque arrêt du planificateur (niveaux d'arrivée et de départ, AC jusqu'à 22 kW, DC au-delà) mémorisée avec l'arrêt ; les recharges réellement faites (J4) sont enregistrées pour le bilan du trajet (J7).
- Tests : `RouteCostQuoteTest` (7 : défauts sourcés sans carburant inventé, trajet maison, péage inconnu = total inconnu, carte muette, arrêt au prix public avec pertes, carburant, saisie).

Jalon J6, comparaison des itinéraires (même PR) :

- Le moteur fournit déjà l'itinéraire actif et ses alternatives (bulles de durée sur la carte, toucher une bulle rend l'alternative active). Nouveau JNI `nativeGetRouteVariants` (résumé distance, temps, longueur à péage de chaque variante ; accesseur `RoutingSession::GetLastResult`) et `GetRouteSummary` accepte une alternative (`RouteBase`).
- Sous la ligne coût, une phrase compare l'itinéraire affiché à l'alternative la plus rapide (`cost/RouteVariant.kt`) : « Par rapport à l'autre itinéraire : 20 min plus rapide, 0,60 € d'énergie en plus, avec péage ». Seuls les écarts qui comptent sont dits (≥ 3 min, ≥ 0,50 €, péage ajouté ou évité) ; sinon « L'autre itinéraire prend à peu près le même temps et coûte à peu près autant ». Les deux routes sont chiffrées avec le même modèle simple (longueur, vitesse moyenne, mêmes prix) pour que la différence soit juste ; le coût détaillé de la route active reste celui de J5. Remplacé en 6.1 par les cartes d'itinéraire (`VoltDriveRoutes`, `VoltRouteCards`).
- Limites : pas encore dans Android Auto ; recharges prévues comptées seulement sur la route active ; le péage reste « avec / sans », pas un montant (A3-6). Qualité des routes (A3-8) : le profil Intelligent (−38 % de petites routes, +0,9 % de durée au banc Somme/Pas-de-Calais) reste derrière l'interrupteur « Moteur d'itinéraires expérimental », comme le prévoit le critère A3-8 (essai routier avant activation par défaut). À décider après les essais de Guillaume.
- Tests : `RouteVariantsTest` (5 : lecture du JNI, route unique, autoroute contre route sans péage, petits écarts tus, prix ou péage inconnus). Le C++ modifié se vérifie par la compilation de l'APK en CI (`volt_stops.cpp` et `routing_session.hpp` vérifiés en syntaxe localement).

Jalon J7, retours locaux et recette (même PR) :

- « Comment s'est passé votre trajet ? » (`ui/VoltTripFeedback.kt`, moteur `feedback/TripFeedback.kt`) : après un trajet guidé d'au moins 5 minutes, une seule fois, de retour sur la carte, un volet : Bien / Moyen / Mal, sujets facultatifs (itinéraire, batterie, recharge, guidage, coût, application), un mot facultatif. Deux gestes suffisent. Enregistré dans `volt_trip_feedback.jsonl` (une ligne par trajet, sans position ni adresse). « Pas maintenant » et « Ne plus demander ». Les recharges enregistrées (J4) sont comptées puis remises à zéro à la fin du trajet.
- Réglages > Retours de trajet : interrupteur « Demander après chaque trajet guidé », liste des notes, « Partager mes notes » (texte, par le partage Android, au choix du conducteur, pour le registre `USER_FEEDBACK.md`), « Tout effacer ». Rien n'est envoyé automatiquement.
- Cohérence visuelle : tous les boutons des écrans Alpha 3 passent au design system (`Volt.Button`, `.Text`, `.Outlined`) ; montants en euros dans la langue de l'app ; captures Robolectric clair, sombre et français des six nouveaux écrans (`VoltAlpha3Scenes`).
- Limites : le moment « fin de trajet » est la fin du guidage (arrivée ou arrêt par le conducteur), pas une arrivée détectée (l'Alpha 2 y travaille, PR 44) ; signalement d'un itinéraire précis non fait ; pas de flow Maestro (il faut 5 minutes de guidage).

Prochaines étapes, dans l'ordre : brancher le garage à la place de `VoltVehicle.profile` (A3-1, app), lecture des fichiers OpenEV Data et ADEME (A3-2), appariement des gares de péage sur l'itinéraire (A3-6, C++), coût dans `RouteOption` (A3-5 → A3-7).
