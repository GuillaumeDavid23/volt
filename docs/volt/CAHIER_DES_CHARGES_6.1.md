# VoltNav : liste unique des demandes, Alpha 6 et 6.1

Dernière vérification : 25/12/2026, version candidate `db68122d` (branche `claude/voltnav-61-candidate`).

**Demandes faites : 266 sur 540.** Checklist avant publication : 3 sur 23. Audits et contre-expertises : 100 points clos sur 197.

Rien de la 6.1 n'a encore été vu sur un vrai téléphone, en voiture ou dans Android Auto.

## Comment lire cette liste

- Une case est cochée seulement si la fonction a été vue sur émulateur, est en service sur le serveur ou le site, ou a déjà servi en voiture dans une version précédente. Une étude demandée est cochée quand elle est écrite. La pertinence de la recherche est cochée quand elle a été mesurée avec le vrai moteur et les vraies données.
- Une fonction prouvée seulement par des tests automatiques reste vide. Seuls les contrôles internes (un fichier abîmé refusé, par exemple) et les règles de travail sont cochés sur la base de tests ou d'une relecture du code.
- Une case cochée ne veut donc pas dire « validé sur téléphone ». Le niveau atteint est écrit sous chaque point : préparé, codé, intégré, vu sur émulateur, en service, vu sur téléphone, vu en voiture.
- « Preuve » donne le fichier, la modification (PR) ou l'essai. « Reste » dit ce qui manque.
- Les numéros comme 12.6 suivent l'ordre du texte de Guillaume. Aucun point n'a été regroupé ni retiré.

## Bilan par section

| N° | Section | Faits | Total |
| --- | --- | --- | --- |
| 1 | Moteur de navigation et calcul d'itinéraire | 7 | 17 |
| 2 | Itinéraires alternatifs | 2 | 13 |
| 3 | Trafic et conditions de circulation | 2 | 11 |
| 4 | Véhicules électriques et consommation | 6 | 17 |
| 5 | Fonctionnement sans OBD2 | 9 | 10 |
| 6 | Intégration OBD2 | 3 | 16 |
| 7 | Planificateur de recharge électrique | 11 | 22 |
| 8 | Suggestions intelligentes pendant le trajet | 1 | 7 |
| 9 | Véhicules thermiques | 6 | 21 |
| 10 | Véhicules hybrides et hybrides rechargeables | 0 | 10 |
| 11 | Gestion de plusieurs véhicules | 7 | 10 |
| 12 | Recherche d'adresses et de destinations | 20 | 31 |
| 13 | Points d'intérêt (Places) | 16 | 20 |
| 14 | Cartes et téléchargements | 15 | 22 |
| 15 | Refonte graphique de la carte | 13 | 25 |
| 16 | Thèmes graphiques | 3 | 4 |
| 17 | Refonte de l'interface utilisateur | 19 | 23 |
| 18 | Interface pendant la navigation | 9 | 14 |
| 19 | Cadrage de la carte et caméra | 6 | 12 |
| 20 | Reprise de navigation et stabilité des trajets | 10 | 16 |
| 21 | Android Auto | 1 | 17 |
| 22 | Synthèse vocale | 4 | 12 |
| 23 | Notifications Android | 4 | 8 |
| 24 | iPhone et CarPlay | 5 | 10 |
| 25 | Inscription et premier démarrage | 12 | 16 |
| 26 | Programme de testeurs privés | 8 | 19 |
| 27 | Télémétrie et diagnostics | 10 | 20 |
| 28 | Confidentialité et conformité | 9 | 15 |
| 29 | Infrastructure serveur et VPS | 13 | 23 |
| 30 | Site Internet VoltNav | 11 | 15 |
| 31 | Mises à jour et Google Play | 5 | 17 |
| 32 | Tests et qualité générale | 19 | 38 |
| 33 | Fonctionnalités évoquées pour plus tard | 0 | 9 |
| | **Total** | **266** | **540** |

# VoltNav — Cahier des charges Alpha 6 et 6.1 : texte de Guillaume, coché

Voici la synthèse de toutes les demandes que nous avons formulées pour VoltNav, en reprenant nos échanges, les retours de tes essais en voiture, les chantiers confiés à Claude et les différentes contre-expertises.

J'ai regroupé les demandes par chantier et supprimé les doublons. Certaines remontent à l'Alpha 5 et devaient être finalisées dans l'Alpha 6.

**Il s'agit de la liste des fonctionnalités et corrections attendues, et non de celles effectivement validées.** Je n'ai pas revérifié le dépôt GitHub dans cette réponse.

## 1. Moteur de navigation et calcul d'itinéraire

**7 faits sur 17**

- [x] **1.1** Moderniser et optimiser l'algorithme de navigation hérité d'Organic Maps.
  - Codé et intégré, mesuré au banc, vu sur émulateur. Preuve : Profils et zones dans `libs/routing/volt_weighting.cpp`, `libs/routing/volt_avoid.cpp` ; demi-tours corrigés ; 4 trajets de référence conformes au banc. À savoir : Le mode « Intelligent » reste expérimental, à comparer sur de vrais trajets.
- [ ] **1.2** Réduire significativement le temps de calcul des itinéraires.
  - Codé et intégré. Constat : Aucune mesure avant/après retenue. Reste : Mesurer le temps de calcul sur le S26, puis réduire. Aucun gain prouvé à ce jour.
- [ ] **1.3** Accélérer le recalcul en cas de changement de route.
  - Codé et intégré, vu sur émulateur. Preuve : Recalcul après sortie de route vu sur émulateur ; `libs/routing/routing_session.cpp`. Reste : Vitesse du recalcul jamais mesurée.
- [ ] **1.4** Proposer des itinéraires plus naturels et cohérents.
  - Codé et intégré, mesuré au banc. Constat : Banc : pas de demi-tour inutile sur les 4 trajets de référence. Reste : Juger sur route.
- [ ] **1.5** Privilégier les axes routiers principaux.
  - Codé et intégré, mesuré au banc. Preuve : `libs/routing/volt_weighting.cpp`, profil « Intelligent » : 38 % de petites routes en moins au banc. Reste : Profil éteint par défaut, essai sur route nécessaire.
- [ ] **1.6** Éviter les petites routes de campagne lorsqu'elles n'apportent pas de réel bénéfice.
  - Codé et intégré, mesuré au banc. Preuve : `libs/routing/volt_weighting.cpp`, profil « Intelligent » : 38 % de petites routes en moins au banc. Reste : Profil éteint par défaut, essai sur route nécessaire.
- [ ] **1.7** Ne pas reproduire les défauts de routage de Waze.
  - Codé et intégré, mesuré au banc. Preuve : Règles anti-détour écrites (`docs/volt/reviews/GLOBAL_REVIEW_PR11.md`). Reste : Aucune comparaison avec Waze sur route.
- [x] **1.8** Respecter les restrictions de circulation et de changement de direction.
  - Codé et intégré, vu sur émulateur, utilisé en voiture (Alpha 5). Preuve : Moteur d'Organic Maps, 468 tests `routing_tests` ; navigation réelle avec l'Alpha 5. À savoir : Dépend des données OpenStreetMap ; gabarit du véhicule non pris en compte.
- [ ] **1.9** Mieux gérer les terre-pleins, intersections et ronds-points.
  - Codé et intégré, mesuré au banc. Constat : Demi-tours aux terre-pleins corrigés, tests C++. Reste : Pas revu en voiture depuis.
- [ ] **1.10** Améliorer la précision des heures d'arrivée.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : Durée du moteur, recharges comprises (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeEta.kt`). Reste : Précision jamais mesurée avec la 6.1 ; pas de trafic dans la durée.
- [x] **1.11** Intégrer le dénivelé dans le calcul.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : Altitudes des cartes lues dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/RouteCorridor.kt` et utilisées par `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt` ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Sert à l'énergie, pas au choix de la route.
- [x] **1.12** Intégrer les conditions météorologiques lorsque disponibles.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltWeather.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/Weather.kt` : vent, pluie, température, repli hors ligne ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Sert à l'énergie, pas au choix de la route.
- [x] **1.13** Prendre en compte la consommation énergétique.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/EnergyEngine.kt` ; même niveau d'arrivée en préparation et en guidage (PR 182). À savoir : Le choix de la route la plus économe ne concerne que le profil économique.
- [ ] **1.14** Améliorer les calculs sur les très longues distances.
  - Codé et intégré, mesuré au banc. Constat : Trajet de près de 400 km calculé au banc. Reste : Temps et mémoire non mesurés sur téléphone.
- [x] **1.15** Assurer la continuité des itinéraires entre départements et pays.
  - Codé et intégré, vu sur émulateur. Preuve : Trajets entre départements vus sur émulateur ; Belgique et Luxembourg 61 cas sur 61 au banc. À savoir : Les cartes étrangères ne sont pas publiées.
- [x] **1.16** Conserver un moteur de navigation entièrement fonctionnel hors connexion.
  - Codé et intégré, vu sur émulateur. Preuve : Mode avion après arrêt forcé : recherche, itinéraire et recalcul.
- [ ] **1.17** Exploiter les données serveur pour enrichir la navigation lorsque Internet est disponible.
  - Codé et intégré. Preuve : Trafic, prix des carburants, météo et cartes lus sur le serveur (`android/app/src/main/java/fr/hexoria/volt/app/data/VoltLiveData.kt`). Reste : Le trafic n'influence pas l'itinéraire.

## 2. Itinéraires alternatifs

**2 faits sur 13**

- [ ] **2.1** Proposer jusqu'à trois itinéraires réellement différents.
  - Codé et intégré, vu sur émulateur. Preuve : L'app montre les variantes d'Organic Maps (`android/app/src/main/java/fr/hexoria/volt/app/VoltRouteAlternatives.kt`). Reste : Le choix raisonné de 3 routes (`libs/routing/volt_route_choice.cpp`) n'est appelé que par le banc.
- [ ] **2.2** Proposer deux itinéraires sans péage lorsque cela est pertinent.
  - Mesuré au banc. Constat : Même code, au banc seulement. Reste : À brancher dans l'app.
- [ ] **2.3** Proposer un itinéraire avec péage s'il présente un avantage.
  - Mesuré au banc. Constat : Même code, au banc seulement. Reste : À brancher dans l'app.
- [ ] **2.4** Autoriser un itinéraire avec péage de durée équivalente si la route est plus confortable.
  - Mesuré au banc. Constat : Même code, au banc seulement. Reste : À brancher dans l'app.
- [x] **2.5** Afficher la durée, la distance, la consommation et le pourcentage de batterie à l'arrivée pour chaque proposition.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripOption.kt`, `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltRouteSummary.kt` : durée, distance, énergie et batterie à l'arrivée.
- [ ] **2.6** Comparer le coût énergétique et les éventuels péages.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/cost/RouteComparison.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/toll/TollEngine.kt`. Reste : Péages chiffrés seulement pour APRR et AREA, « prix inconnu » ailleurs.
- [ ] **2.7** Proposer un itinéraire économique.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltEconomyRoute.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/routing/EconomyChoice.kt`. Reste : Essence, diesel et hybrides seulement ; jamais vu à l'écran.
- [x] **2.8** Proposer un itinéraire rapide.
  - Codé et intégré, vu sur émulateur, utilisé en voiture (Alpha 5). Preuve : Profil « Rapide », celui par défaut.
- [ ] **2.9** Étudier un itinéraire privilégiant les belles routes et le confort de conduite.
  - Absent. Constat : Rien dans le code. Reste : Étude à faire.
- [ ] **2.10** Permettre d'éviter Paris et les grandes agglomérations.
  - Codé et intégré, vu sur émulateur. Preuve : On peut éviter un secteur dessiné en cercle (`android/app/src/main/java/fr/hexoria/volt/app/VoltAvoidAreasActivity.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/routing/AvoidAreas.kt`), contourné sur émulateur. Reste : Pas de choix « éviter Paris » ni « éviter les grandes villes » tout prêt.
- [ ] **2.11** Permettre d'éviter les petites routes.
  - Codé et intégré, mesuré au banc. Constat : Profils expérimentaux. Reste : Pas de réglage simple « éviter les petites routes ».
- [ ] **2.12** Ne pas afficher plusieurs alternatives quasiment identiques.
  - Mesuré au banc. Preuve : Recouvrement mesuré dans `libs/routing/volt_route_choice.cpp`. Reste : Non branché dans l'app.
- [ ] **2.13** Revoir entièrement l'interface de sélection des itinéraires.
  - Codé et intégré, vu sur émulateur. Preuve : Panneau et comparaison refaits (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/RouteCardGrid.kt`). Reste : Dépend des alternatives raisonnées (2.1 à 2.4) ; avis de Guillaume attendu.

## 3. Trafic et conditions de circulation

**2 faits sur 11**

- [ ] **3.1** Intégrer les données de trafic disponibles.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/traffic/TrafficCenter.kt` ; événements affichés. Reste : Aucune vitesse de circulation dans la source ; éteint par défaut.
- [ ] **3.2** Exploiter les données publiques de Bison Futé.
  - Codé et intégré, en service. Preuve : Relais `tools/volt/traffic/relay` ; `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/NationalTraffic.kt`. Reste : Affichage pas encore vu dans l'application. Couverture limitée aux flux reçus.
- [x] **3.3** Utiliser le VPS comme relais et cache des données.
  - Codé et intégré, en service. Preuve : Relais en service depuis le 22/12, contrôlé le 23/12. À savoir : État non recontrôlé le 25/12.
- [ ] **3.4** Prendre en compte les routes fermées.
  - Codé et intégré. Preuve : Fermetures affichées, avec leur niveau de certitude (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficModel.kt`). Reste : L'itinéraire ne les évite pas : hors 6.1.
- [ ] **3.5** Prendre en compte les travaux.
  - Codé et intégré. Constat : Travaux affichés. Reste : L'itinéraire ne les évite pas.
- [ ] **3.6** Prendre en compte les incidents et perturbations.
  - Codé et intégré. Preuve : Incidents affichés et dits (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/RoadEventsAhead.kt`). Reste : L'itinéraire ne les évite pas ; affichage à voir sur téléphone.
- [ ] **3.7** Adapter les itinéraires en fonction des conditions réelles.
  - Préparé. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficRoutingGate.kt` prépare le lien, éteint. Reste : À faire après la 6.1.
- [x] **3.8** Étudier la prévision du trafic selon l'heure de passage.
  - Étude ou document. Preuve : Étude « Predictive Traffic » dans `docs/volt/ROADMAP.md`. À savoir : Étude seulement : aucun historique, aucun code actif.
- [ ] **3.9** Ne pas proposer un détour inutile pour un gain insignifiant.
  - Préparé. Constat : Règles écrites : gain d'au moins 5 min et 10 %. Reste : Sans effet tant que le trafic n'agit pas sur la route.
- [ ] **3.10** Gérer correctement l'indisponibilité des données de trafic.
  - Codé et intégré. Preuve : « Pas de données » distinct de « pas de trafic » (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficCache.kt`), la navigation n'en dépend pas. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Panne réelle du serveur non essayée.
- [ ] **3.11** Afficher les informations de circulation sur la carte.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/RoadEventMark.kt`, quatre états dessinés. Reste : Rendu sur ordinateur seulement ; pas de couleur de circulation sur les routes.

## 4. Véhicules électriques et consommation

**6 faits sur 17**

- [x] **4.1** Améliorer le moteur de calcul énergétique.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt` ; 96 plans de recharge de référence identiques à l'Alpha 5.
- [ ] **4.2** Fiabiliser le pourcentage de batterie estimé à l'arrivée.
  - Codé et intégré, vu sur émulateur, utilisé en voiture (Alpha 5). Constat : Alpha 5 : 40,8 % réels pour 40,9 % prévus sur un trajet ; Alpha 6 rejouée sur 5 trajets enregistrés. Reste : Un seul bon résultat ne prouve pas la fiabilité : refaire en voiture avec la 6.1.
- [ ] **4.3** Corriger les estimations de consommation incohérentes.
  - Codé et intégré, vu sur émulateur. Preuve : PR 158, 173, 178, 182, 183. Reste : À confirmer en voiture.
- [x] **4.4** Prendre en compte la capacité utile réelle de la batterie.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryCapacity.kt` : une seule capacité partout.
- [ ] **4.5** Prendre en compte la dégradation de la batterie (SOH).
  - Codé et intégré. Preuve : SoH appliqué une seule fois (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryCapacity.kt`), calcul vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **4.6** Prendre en compte la température de la batterie lorsque disponible.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/EnergyEnvironment.kt` utilise la valeur lue, sinon une estimation. Reste : Effet non vérifié en voiture.
- [x] **4.7** Prendre en compte la température extérieure.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/OutsideTemperature.kt` : capteur, météo, puis saison ; la source est dite ; utilisé dans le calcul sur les trajets réels de l'Alpha 5.
- [ ] **4.8** Prendre en compte le chauffage et la climatisation.
  - Codé et intégré. Preuve : Chauffage compté (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/VehicleEnergyParams.kt`). Reste : Ordres de grandeur, sans réglage du conducteur ; à caler sur route.
- [ ] **4.9** Prendre en compte la vitesse réelle et les limitations.
  - Codé et intégré. Preuve : Vitesses du trajet par tronçon, corrigées en route (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/InTripEnergy.kt`). Reste : À vérifier en voiture.
- [x] **4.10** Prendre en compte le dénivelé.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/RouteCorridor.kt` ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Un trajet en partie sans altitude est encore annoncé « avec altitude ».
- [x] **4.11** Prendre en compte la récupération d'énergie.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : Récupération dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt`, tests physiques ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Rendement à caler sur route.
- [ ] **4.12** Adapter les estimations à la consommation réellement observée.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/InTripEnergy.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/EnergyCalibration.kt`. Reste : Rejeu sur ordinateur seulement.
- [ ] **4.13** Développer un apprentissage progressif du véhicule.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/ConsumptionLearner.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/GaugeBehaviour.kt`. Reste : Effet à observer sur plusieurs vrais trajets.
- [ ] **4.14** Lisser le pourcentage estimé à l'arrivée pour éviter les variations brutales.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/SteadyArrival.kt` ; pire écart en route 4,4 → 2,8 points au rejeu. Reste : À voir en voiture.
- [ ] **4.15** Recalculer intelligemment l'autonomie pendant le trajet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/TripEnergyMonitor.kt`. Reste : À voir en voiture.
- [x] **4.16** Détecter les situations dans lesquelles la destination ne sera plus atteignable.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/EnRouteCharge.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripPreparation.kt` : alerte et nouvelle étape vues avec un niveau trop bas.
- [ ] **4.17** Corriger les anomalies observées sur ta e-208.
  - Codé et intégré. Constat : Défauts connus corrigés dans le code. Reste : Preuve en voiture attendue.

## 5. Fonctionnement sans OBD2

**9 faits sur 10**

- [x] **5.1** Rendre VoltNav utilisable sans aucun adaptateur OBD2.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ManualVehicleDataProvider.kt` ; tous les parcours émulateur sans boîtier.
- [x] **5.2** Permettre de renseigner manuellement le pourcentage de batterie au départ.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltBatteryPicker.kt`.
- [x] **5.3** Permettre de renseigner la consommation moyenne du véhicule.
  - Codé et intégré, vu sur émulateur. Preuve : Fiche du véhicule (`android/app/src/main/java/fr/hexoria/volt/app/VoltBatteryForm.kt`).
- [x] **5.4** Permettre de renseigner la santé de la batterie.
  - Codé et intégré, vu sur émulateur. Preuve : Fiche du véhicule (`android/app/src/main/java/fr/hexoria/volt/app/VoltBatteryForm.kt`).
- [x] **5.5** Permettre de renseigner la capacité utile réelle.
  - Codé et intégré, vu sur émulateur. Preuve : Même fiche ; l'origine de la valeur est gardée (PR 158).
- [x] **5.6** Estimer automatiquement la consommation pendant le trajet.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/SocEstimator.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/RangeEstimator.kt`. À savoir : Justesse à mesurer en voiture.
- [x] **5.7** Permettre de corriger manuellement le niveau de batterie.
  - Codé et intégré, vu sur émulateur. Preuve : Niveau modifiable depuis l'accueil et la recharge (PR 170).
- [x] **5.8** Conserver les paramètres du véhicule entre les trajets.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageFile.kt` ; gardés après la mise à niveau Alpha 5 → 6.1.
- [ ] **5.9** Permettre une transition propre entre fonctionnement manuel et OBD2.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/PriorityVehicleDataProvider.kt` ; essai avec boîtier simulé, coupure et retour. Reste : Passage réel à faire avec le Vgate.
- [x] **5.10** Ne pas bloquer les fonctionnalités principales en l'absence d'adaptateur.
  - Codé et intégré, vu sur émulateur. Preuve : Recherche, trajet, recharge et guidage vus sans boîtier.

## 6. Intégration OBD2

**3 faits sur 16**

- [x] **6.1** Unifier l'architecture de communication OBD2.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdTransport.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleDataProvider.kt` : un seul chemin pour BLE, Bluetooth classique et simulateur.
- [ ] **6.2** Améliorer la compatibilité avec les différents adaptateurs.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/BleSerialProfiles.kt`, `docs/volt/OBD2_COMPATIBILITY.md`. Reste : Un seul boîtier réellement essayé.
- [ ] **6.3** Fiabiliser le Vgate iCar Pro.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Lecture réelle avec l'Alpha 5. Reste : À refaire avec la 6.1 (`docs/volt/OBD2_RECONNECT_TEST_S26.md`).
- [ ] **6.4** Corriger les problèmes de connexion Bluetooth.
  - Codé et intégré. Preuve : 8 défauts corrigés, PR 73 (`docs/volt/reviews/OBD2_BLUETOOTH_AUDIT.md`). Reste : Jamais prouvé sur le S26.
- [ ] **6.5** Permettre la reconnexion automatique.
  - Codé et intégré. Preuve : Nouvel essai à 2, 5, 10, 20 puis 30 s (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleDataProvider.kt`). Reste : Jamais prouvé sur le S26.
- [ ] **6.6** Éviter de devoir dissocier et réappairer l'adaptateur à chaque utilisation.
  - Codé et intégré. Preuve : Une seule connexion gardée (`android/app/src/main/java/fr/hexoria/volt/app/BluetoothSppTransport.kt`). Reste : Jamais prouvé sur le S26.
- [ ] **6.7** Gérer les pertes de connexion pendant un trajet.
  - Codé et intégré, vu sur émulateur. Constat : Coupure puis retour vus avec le simulateur, réponse abîmée comprise. Reste : À faire avec le vrai boîtier.
- [ ] **6.8** Gérer la mise en veille du véhicule.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdWatchdog.kt`. Reste : À faire en voiture.
- [x] **6.9** Détecter les données invalides ou obsolètes.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdModel.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/LinkQuality.kt` ; réponses abîmées vues sur émulateur (PR 158).
- [ ] **6.10** Récupérer le SOC réel.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Lu sur la e-208 avec l'Alpha 5. Reste : À refaire avec la 6.1.
- [ ] **6.11** Récupérer la température de batterie.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Lu sur la e-208 avec l'Alpha 5. Reste : À refaire ; pas d'autre voiture.
- [ ] **6.12** Récupérer le SOH lorsque le véhicule le permet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleProfile.kt`. Reste : Selon la voiture ; non prouvé sur la 6.1.
- [ ] **6.13** Exploiter les données de consommation et de puissance.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/MeasuredEnergy.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/EnergyCheck.kt`. Reste : Contrôle sur 3 niveaux à faire en voiture.
- [ ] **6.14** Améliorer les profils OBD2 spécifiques aux véhicules.
  - Codé et intégré. Preuve : e-208, Kona et OBD standard (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/StandardObd.kt`). Reste : Kona, essence et diesel : simulateur seulement.
- [x] **6.15** Permettre l'export des diagnostics.
  - Codé et intégré, vu sur émulateur. Preuve : Laboratoire et export (`android/app/src/main/java/fr/hexoria/volt/app/obd/ObdLabActivity.kt`), journal limité à 50 Mo.
- [ ] **6.16** Intégrer les données techniques utiles à la télémétrie consentie.
  - Codé et intégré, en service. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/EnergyTripTelemetry.kt`, niveau « énergie » du consentement. Reste : Envoi depuis une vraie voiture non vu.

## 7. Planificateur de recharge électrique

**11 faits sur 22**

- [x] **7.1** Planifier automatiquement les arrêts de recharge sur les longs trajets.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltAutoStops.kt`.
- [x] **7.2** Optimiser le nombre d'arrêts.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/StopPruning.kt`.
- [x] **7.3** Optimiser la durée totale du trajet, recharge comprise.
  - Codé et intégré, vu sur émulateur. Preuve : Temps réel et pénalités séparés dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`.
- [x] **7.4** Prendre en compte la puissance réellement acceptée par le véhicule.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingCurve.kt`, puissance utile affichée. À savoir : Durées réelles à comparer.
- [x] **7.5** Prendre en compte les courbes de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingCurve.kt`. À savoir : Durées réelles à comparer.
- [x] **7.6** Prendre en compte les connecteurs compatibles.
  - Codé et intégré, vu sur émulateur. Preuve : Filtre des prises dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`.
- [ ] **7.7** Prendre en compte les tarifs des bornes lorsque disponibles.
  - Codé et intégré. Preuve : Prix QualiCharge embarqués (`android/app/src/main/java/fr/hexoria/volt/app/VoltChargeTariffs.kt`). Reste : Couverture partielle ; prix absents dits « inconnus ».
- [ ] **7.8** Permettre de privilégier certaines enseignes.
  - Codé et intégré, vu sur émulateur. Preuve : Réseaux préférés et évités (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`, `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltChargeChoiceDialog.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Une préférence, pas une interdiction.
- [ ] **7.9** Permettre de définir un prix maximal souhaité au kWh.
  - Codé et intégré, vu sur émulateur. Preuve : `maxEurPerKwh` dans la même fenêtre. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Une borne plus chère reste possible si le trajet l'exige.
- [ ] **7.10** Ne pas faire un détour disproportionné pour économiser quelques centimes.
  - Codé et intégré. Preuve : 30 s, 2 min ou 4 min acceptées par euro selon le réglage (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`), vérifié sur des plans de référence. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **7.11** Comparer le coût réel du détour.
  - Codé et intégré. Constat : Détour compté en temps et en énergie. Reste : Coût en euros du détour pas affiché pour une borne.
- [x] **7.12** Améliorer le calcul de l'accès routier aux bornes.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/StationAccess.kt`, `libs/routing/volt_access.cpp` ; Kona : 1 arrêt, 0 « à confirmer » (PR 178).
- [ ] **7.13** Éviter les bornes situées de l'autre côté d'une autoroute sans accès direct.
  - Codé et intégré. Constat : Accès réel calculé par la route. Reste : Cas des aires opposées à revoir dans l'app sur les longs trajets de référence.
- [ ] **7.14** Prendre en compte les horaires et restrictions d'accès.
  - Codé et intégré. Preuve : Bornes en accès réservé retirées (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/IrveCsv.kt`). Reste : Les horaires des bornes ne sont pas utilisés.
- [ ] **7.15** Afficher les informations de disponibilité lorsque fiables.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeAvailability.kt` : jamais « libre » sans source fraîche. Reste : Aucune disponibilité en direct généralisée.
- [x] **7.16** Proposer des bornes alternatives.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltStopReplace.kt`.
- [ ] **7.17** Recalculer les arrêts en cours de trajet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeReplanner.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltChargeReplan.kt`. Reste : Rejeu des PR 183 en cours.
- [x] **7.18** Permettre de modifier ou supprimer un arrêt.
  - Codé et intégré, vu sur émulateur. Preuve : Remplacer ou retirer, borne retirée non reproposée.
- [ ] **7.19** Fiabiliser la reprise de navigation après une recharge.
  - Codé et intégré, vu sur émulateur. Constat : Charge reprise après deux arrêts de l'app ; départ avec alerte. Reste : Dernières corrections (PR 183, 187) en cours de rejeu ; voiture à faire.
- [x] **7.20** Gérer la fermeture de l'application pendant une recharge.
  - Codé et intégré, vu sur émulateur. Preuve : App tuée deux fois pendant la charge, reprise correcte (PR 133).
- [ ] **7.21** Gérer le redémarrage du téléphone pendant une recharge.
  - Codé et intégré. Preuve : État écrit sur le téléphone (`android/app/src/main/java/fr/hexoria/volt/app/VoltChargeStore.kt`). Reste : Redémarrage complet du téléphone non joué.
- [x] **7.22** Ne pas relancer plusieurs fois la même procédure de reprise.
  - Codé et intégré, vu sur émulateur. Preuve : Une seule reprise vue après deux arrêts forcés.

## 8. Suggestions intelligentes pendant le trajet

**1 fait sur 7**

- [x] **8.1** Détecter lorsqu'une recharge devient nécessaire.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/EnRouteCharge.kt` ; alerte vue au départ. À savoir : En roulant : à revoir.
- [ ] **8.2** Afficher un bandeau simple proposant une recharge avec les choix Oui/Non.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltQuestionCard.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ask/DriverQuestion.kt`. Reste : PR 187 en cours de rejeu.
- [ ] **8.3** Ne pas interrompre inutilement la navigation.
  - Codé et intégré. Preuve : Le guidage n'est pas quitté ; aucune saisie demandée en roulant (PR 187). Reste : À voir sur émulateur puis en voiture.
- [ ] **8.4** Permettre de déclarer les lieux où l'utilisateur peut recharger.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltUsualCharge.kt` : recharge à domicile ou au travail et sa puissance. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Pas relevé dans les essais émulateur.
- [ ] **8.5** Identifier notamment le domicile, le travail et les lieux habituels.
  - Codé et intégré. Constat : Domicile et travail. Reste : Les autres lieux habituels ne sont pas reconnus.
- [ ] **8.6** Éviter de proposer une recharge intermédiaire inutile si la destination dispose d'une solution de recharge et reste atteignable.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/DestinationCharge.kt`. Reste : PR 183 en cours de rejeu.
- [ ] **8.7** Respecter les marges de sécurité définies par l'utilisateur.
  - Codé et intégré, vu sur émulateur. Preuve : Réserve d'arrivée souple ou stricte (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.

## 9. Véhicules thermiques

**6 faits sur 21**

Tu avais explicitement demandé que ce chantier soit intégré dès l'Alpha 6, et non repoussé à une future version.

- [x] **9.1** Ajouter un véritable mode véhicule thermique.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. À savoir : Aucun vrai véhicule thermique essayé.
- [x] **9.2** Configurer le type de carburant.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelForm.kt`.
- [x] **9.3** Configurer la capacité du réservoir.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/FuelTank.kt`, niveau limité à la taille du réservoir.
- [ ] **9.4** Configurer la consommation moyenne.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/FuelTank.kt`, niveau limité à la taille du réservoir. Reste : Pas relevé dans les essais.
- [ ] **9.5** Estimer le carburant consommé sur un trajet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. Reste : Aucun trajet réel.
- [ ] **9.6** Estimer le coût du trajet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/cost/TripCostEngine.kt`. Reste : Pas relevé dans les essais.
- [x] **9.7** Estimer l'autonomie restante.
  - Codé et intégré, vu sur émulateur. Preuve : Risque de panne sèche dit, sans inventer de station. À savoir : Justesse à mesurer sur un vrai véhicule.
- [ ] **9.8** Proposer des itinéraires économes en carburant.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltEconomyRoute.kt`. Reste : Jamais vu à l'écran.
- [ ] **9.9** Prendre en compte le dénivelé, la météo et la vitesse.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. Reste : Calcul non confronté à un vrai trajet.
- [ ] **9.10** Apprendre progressivement la consommation réelle.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/LearnedFuel.kt`. Reste : Aucun trajet réel.
- [ ] **9.11** Exploiter les données OBD2 compatibles.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/StandardObd.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelObd.kt`. Reste : Simulateur seulement.
- [x] **9.12** Intégrer les stations-service.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelStops.kt`, stations les plus proches.
- [ ] **9.13** Intégrer les prix des carburants.
  - Codé et intégré, en service. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelPrices.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPrices.kt` : fichier officiel servi par le VPS. Reste : Affichage pas encore vu. Affichage à confirmer sur téléphone.
- [x] **9.14** Actualiser régulièrement les tarifs.
  - En service. Preuve : Collecte automatique chaque heure depuis le 23/12.
- [ ] **9.15** Identifier correctement les enseignes.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelBrands.kt` : niveau de confiance par enseigne. Reste : Publication du fichier des enseignes non confirmée.
- [ ] **9.16** Afficher les horaires lorsqu'ils sont connus.
  - Codé et intégré. Preuve : Horaires lus et utilisés pour écarter une station fermée (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/FuelStops.kt`). Reste : Heures jamais affichées en clair pour les stations ; « horaires inconnus » est dit.
- [ ] **9.17** Ne jamais déclarer une station ouverte sans information suffisante.
  - Codé et intégré. Preuve : Inconnu reste inconnu (`android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelText.kt`), jamais « ouvert » ; règle vérifiée par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **9.18** Proposer les stations les plus intéressantes selon le trajet.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`. Reste : Pas vu sur émulateur avec de vrais prix.
- [ ] **9.19** Calculer le coût réel du détour jusqu'à une station.
  - Codé et intégré. Preuve : Temps, distance et économie nette du détour (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`). Reste : Pas vu à l'écran.
- [ ] **9.20** Permettre le fonctionnement hors connexion avec les dernières données disponibles.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPricesCache.kt`, âge du fichier dit. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Pas relevé en mode avion.
- [ ] **9.21** Intégrer ces fonctionnalités dans Android Auto et, à terme, CarPlay.
  - Codé et intégré. Preuve : Stations et niveau dans Android Auto (`android/libs/car/src/main/java/app/organicmaps/car/screens/CategoriesScreen.java`). Reste : Jamais vu dans Android Auto ; CarPlay plus tard.

## 10. Véhicules hybrides et hybrides rechargeables

**0 fait sur 10**

- [ ] **10.1** Ajouter les profils hybrides.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt`. Reste : Pas relevé dans les essais.
- [ ] **10.2** Ajouter les profils hybrides rechargeables (PHEV).
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/VehicleCatalog.kt`. Reste : Absents de la saisie manuelle « Autre ».
- [ ] **10.3** Distinguer les consommations électriques et thermiques.
  - Codé et intégré. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Aucun vrai véhicule.
- [ ] **10.4** Gérer simultanément le carburant et la batterie.
  - Codé et intégré. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : Pas relevé dans les essais.
- [ ] **10.5** Estimer l'autonomie électrique.
  - Codé et intégré. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : Capacité estimée d'après l'ADEME quand elle manque.
- [ ] **10.6** Estimer l'autonomie totale.
  - Codé et intégré. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : Pas relevé dans les essais.
- [ ] **10.7** Adapter le calcul énergétique au type de motorisation.
  - Codé et intégré. Preuve : Un calcul par motorisation (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/TripEnergyOutlook.kt`), vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **10.8** Corriger les incohérences de calcul des profils PHEV.
  - Codé et intégré. Preuve : PR 97 : la batterie n'est plus ignorée. Reste : Aucun trajet réel ou rejoué.
- [ ] **10.9** Proposer les stations-service et bornes pertinentes.
  - Codé et intégré. Preuve : Bornes et stations selon la motorisation (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/nearest/NearestStops.kt`). Reste : Pas relevé pour un hybride rechargeable.
- [ ] **10.10** Adapter l'interface au type de véhicule sélectionné.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`, carburant ou batterie. Reste : Vu en essence, pas en hybride rechargeable.

## 11. Gestion de plusieurs véhicules

**7 faits sur 10**

- [x] **11.1** Permettre d'enregistrer plusieurs véhicules.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/Garage.kt`.
- [x] **11.2** Passer facilement d'un véhicule à un autre.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltVehicleSwitch.kt` ; question posée si une charge est en cours.
- [x] **11.3** Disposer de paramètres propres à chaque véhicule.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageFile.kt`.
- [ ] **11.4** Enregistrer les préférences énergétiques par véhicule.
  - Codé et intégré, vu sur émulateur. Constat : Préférences et tarifs par véhicule. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **11.5** Enregistrer les paramètres OBD2 par véhicule.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt` : boîtier et profil gardés par voiture. Reste : Changement réel de voiture non essayé.
- [ ] **11.6** Conserver les données d'apprentissage séparément.
  - Codé et intégré. Constat : Apprentissage rangé par véhicule, isolement vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [x] **11.7** Simplifier l'ajout d'un véhicule.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltVehiclePicker.kt`, recherche en un champ.
- [x] **11.8** Proposer une sélection par marque, modèle, année et motorisation.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/VehicleCatalog.kt` : 3 819 voitures. À savoir : Thermiques retirées de la vente entre 2016 et 2025 absentes.
- [x] **11.9** Étudier l'identification du véhicule par immatriculation.
  - Étude ou document. Preuve : `docs/volt/PLATE_LOOKUP.md` : aucune source libre, offres payantes. À savoir : Étude faite, non retenu pour la 6.1.
- [x] **11.10** Éviter de demander à l'utilisateur des caractéristiques techniques qu'il ne connaît pas.
  - Codé et intégré, vu sur émulateur. Preuve : Valeurs du catalogue par défaut, chacune corrigeable, avec son origine.

## 12. Recherche d'adresses et de destinations

**20 faits sur 31**

C'était l'un des plus gros chantiers, notamment à cause de la lenteur et du mélange des résultats en ligne et hors ligne.

- [ ] **12.1** Accélérer fortement la recherche.
  - Codé et intégré, vu sur émulateur. Constat : « parking amiens » : 7,2 → environ 2,2 s ; premiers résultats en 0,5 s sur émulateur. Reste : Objectif de 300 ms non atteint ; aucune mesure sur téléphone.
- [x] **12.2** Améliorer la recherche hors connexion.
  - Codé et intégré, vu sur émulateur. Preuve : Packs de lieux et d'adresses, `android/app/src/main/java/fr/hexoria/volt/app/places/VoltPlacesStore.kt` ; banc : 293 bons premiers résultats sur 360.
- [ ] **12.3** Améliorer la recherche en ligne.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/search/VoltOnlineSearch.kt`, `docs/volt/ONLINE_SEARCH.md`. Reste : Codée mais coupée : aucun service en ligne.
- [ ] **12.4** Mettre en place une véritable recherche hybride.
  - Codé et intégré. Constat : Cartes, adresses, lieux et communes réunis hors ligne. Reste : La partie Internet est coupée.
- [x] **12.5** Éviter le mélange désordonné des résultats Internet et hors ligne.
  - Codé et intégré, vu sur émulateur. Preuve : Une seule liste ; aucun résultat Internet mélangé, puisque la recherche en ligne est coupée. À savoir : À reprouver si elle est activée un jour.
- [ ] **12.6** Éviter que les résultats changent brutalement pendant la saisie.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/StableResults.kt` ; les correctifs précédents ne suffisaient pas sur émulateur. Reste : Correctif 0024 vu OK sur émulateur ; dernier réglage (0025) intégré, à rejouer.
- [ ] **12.7** Stabiliser l'ordre des résultats.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/StableResults.kt` ; les correctifs précédents ne suffisaient pas sur émulateur. Reste : Correctif 0024 vu OK sur émulateur ; dernier réglage (0025) intégré, à rejouer.
- [x] **12.8** Fusionner intelligemment les résultats des différentes sources.
  - Codé et intégré, vu sur émulateur. Preuve : Fusion en C++ (`libs/search`), une ligne par lieu.
- [x] **12.9** Supprimer les doublons.
  - Codé et intégré, vu sur émulateur. Preuve : Doublons carte et pack corrigés ; dernier cas connu (correctif 0024) rejoué sur émulateur le 25/12.
- [x] **12.10** Annuler les anciennes requêtes lorsqu'une nouvelle recherche est lancée.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/SearchThrottle.kt`, réponse d'une ancienne recherche ignorée.
- [x] **12.11** Améliorer la pertinence géographique.
  - Codé et intégré, vu sur émulateur. Preuve : Corpus gelé : 407 bons premiers résultats sur 534.
- [x] **12.12** Prioriser les résultats proches lorsque pertinent.
  - Codé et intégré, vu sur émulateur. Preuve : Tri par distance à qualité égale (correctif 0017), vu sur émulateur.
- [ ] **12.13** Rechercher dans toute la France.
  - Codé et intégré, en service. Constat : Adresses : 94 départements en service ; lieux détaillés : 36. Reste : Dernier lot vérifié mais non publié, accord de Guillaume requis.
- [x] **12.14** Permettre de trouver une commune dont la carte n'est pas encore téléchargée.
  - Codé et intégré, vu sur émulateur. Preuve : Index national des communes et proposition de télécharger la carte (`android/app/src/main/java/fr/hexoria/volt/app/search/VoltMissingMapBar.kt`). À savoir : Bandeau parfois montré pour un nom de rue.
- [x] **12.15** Améliorer la recherche par code postal.
  - Codé et intégré, mesuré au banc. Preuve : 300 variantes saisies, code postal compris : 97 % en tête au banc (`docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md`). À savoir : Pas relevé séparément sur émulateur.
- [x] **12.16** Améliorer la recherche par adresse complète.
  - Codé et intégré, vu sur émulateur. Preuve : Adresse complète trouvée, hors ligne comprise.
- [x] **12.17** Améliorer la recherche par numéro de rue.
  - Codé et intégré, mesuré au banc. Preuve : 300 adresses jamais vues : 98,3 % avec le numéro exact en tête au banc (`docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md`).
- [x] **12.18** Gérer les accents.
  - Codé et intégré, mesuré au banc. Preuve : Accents ignorés, corpus de recherche.
- [ ] **12.19** Gérer les fautes de frappe.
  - Codé et intégré, mesuré au banc. Constat : Fautes courantes gérées. Reste : Faute dans un nom de commune : 83 % en tête, à améliorer.
- [ ] **12.20** Gérer les noms de communes similaires.
  - Codé et intégré, mesuré au banc. Constat : Départagées par distance et importance. Reste : Homonymes lointains encore faibles.
- [x] **12.21** Ne jamais corriger automatiquement le nom d'une véritable commune vers une autre.
  - Codé et intégré, mesuré au banc. Preuve : Une commune exacte reste devant une commune proche ; cas dans les corpus.
- [x] **12.22** Corriger les listes de résultats vides.
  - Codé et intégré, vu sur émulateur. Preuve : Liste gardée en haut, message « lieu introuvable » (`android/app/src/main/java/fr/hexoria/volt/app/search/VoltSearchNotFoundView.kt`).
- [x] **12.23** Corriger les crashs liés à la recherche.
  - Codé et intégré, vu sur émulateur. Preuve : Aucun plantage de recherche sur la campagne. À savoir : Téléphone à confirmer.
- [x] **12.24** Exploiter l'index national des communes.
  - Codé et intégré, vu sur émulateur. Preuve : Index embarqué dans l'application.
- [x] **12.25** Exploiter les données de la Base Adresse Nationale.
  - Codé et intégré, en service. Preuve : 94 fichiers d'adresses en service.
- [x] **12.26** Optimiser les index locaux.
  - Codé et intégré, vu sur émulateur. Preuve : Lecture des villes filtrée (correctifs 0009 et 0010).
- [ ] **12.27** Exploiter le VPS pour les recherches nécessitant davantage de données.
  - Préparé. Preuve : Prototype `tools/volt/search_server`, non déployé. Reste : Accord et choix du service à faire.
- [ ] **12.28** Réduire la latence perçue par l'utilisateur.
  - Codé et intégré, vu sur émulateur. Constat : Premiers résultats en 0,5 à 1,4 s sur émulateur. Reste : Mesurer sur le S26.
- [ ] **12.29** Corriger les différences de classement entre les moteurs Python et C++.
  - Mesuré au banc. Constat : L'écart du banc a été corrigé le 20/12 ; le C++ fait mieux sur le corpus de développement. Reste : Reste la faute dans un nom de commune : 83 % en C++ contre 95 % en Python.
- [x] **12.30** Intégrer les corrections génériques validées sur les corpus de recherche.
  - Codé et intégré, mesuré au banc. Preuve : Règles gardées seulement si les corpus ne baissent pas.
- [x] **12.31** Finaliser et contrôler le patch de recherche 0027.
  - Codé et intégré, mesuré au banc. Preuve : Intégré (`7bc99b9e`), comparé avant et après avec et sans packs. À savoir : Seul changement : « wc » passe de 1er à 2e.

## 13. Points d'intérêt (Places)

**16 faits sur 20**

- [ ] **13.1** Disposer de points d'intérêt récents et régulièrement actualisés.
  - Codé et intégré, en service. Constat : Packs du 24/12. Reste : Pas d'actualisation automatique.
- [x] **13.2** Créer un index dédié aux points d'intérêt.
  - Codé et intégré, vu sur émulateur. Preuve : `docs/volt/PLACES_PACK_FORMAT.md`, packs séparés des cartes.
- [x] **13.3** Améliorer la recherche des commerces.
  - Codé et intégré, vu sur émulateur. Preuve : Commerces trouvés avec les packs ; corpus mesuré. À savoir : Selon le département servi.
- [x] **13.4** Améliorer la recherche des restaurants.
  - Codé et intégré, vu sur émulateur. Preuve : Restauration rapide et enseignes vues sur émulateur. À savoir : Même limite.
- [x] **13.5** Améliorer la recherche des supermarchés.
  - Codé et intégré, mesuré au banc. Preuve : Corpus de recherche. À savoir : Même limite.
- [x] **13.6** Améliorer la recherche des entreprises.
  - Codé et intégré, mesuré au banc. Preuve : Source SIRENE, corpus. À savoir : Même limite.
- [x] **13.7** Améliorer la recherche des stations-service.
  - Codé et intégré, vu sur émulateur. Preuve : Stations les plus proches.
- [x] **13.8** Améliorer la recherche des bornes de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltNearestChargers.kt`, trois choix triés par distance.
- [ ] **13.9** Améliorer la reconnaissance des enseignes.
  - Codé et intégré, mesuré au banc. Constat : Enseignes reconnues au banc. Reste : Publication des enseignes de stations non confirmée.
- [x] **13.10** Gérer les variantes de noms commerciaux.
  - Codé et intégré, mesuré au banc. Preuve : Variantes dans l'index des lieux, corpus.
- [x] **13.11** Gérer les fautes de frappe dans les enseignes.
  - Codé et intégré, mesuré au banc. Preuve : Fautes de frappe, corpus.
- [x] **13.12** Croiser plusieurs sources de données lorsque possible.
  - Codé et intégré, en service. Preuve : Overture, SIRENE, OpenStreetMap, IRVE, prix officiels, chacun avec sa licence.
- [x] **13.13** Dédupliquer les établissements.
  - Codé et intégré, vu sur émulateur. Preuve : Doublons retirés à la fabrication et à l'affichage. À savoir : Dernier cas d'affichage : voir 12.9.
- [x] **13.14** Éviter d'inventer des établissements inexistants.
  - Codé et intégré, mesuré au banc. Preuve : Aucun lieu créé : chaque ligne vient d'une source. À savoir : Un établissement mal nommé connu, à corriger à la prochaine fabrication.
- [x] **13.15** Utiliser des niveaux de confiance pour les données incertaines.
  - Codé et intégré, vu sur émulateur. Preuve : Mention « à vérifier » sur les lieux incertains.
- [x] **13.16** Améliorer le classement des résultats.
  - Codé et intégré, vu sur émulateur. Preuve : 293 premiers résultats justes sur 360, contre 282 avant les correctifs 6.1.
- [x] **13.17** Conserver une base de points d'intérêt utilisable hors connexion.
  - Codé et intégré, vu sur émulateur. Preuve : Lecture hors ligne en mode avion.
- [ ] **13.18** Enrichir les résultats avec les données serveur.
  - Codé et intégré, en service. Constat : Packs, prix et événements viennent du serveur. Reste : Pas d'enrichissement en direct de la recherche.
- [ ] **13.19** Mettre en place une actualisation indépendante des cartes lorsque possible.
  - Codé et intégré, en service. Constat : Packs publiés à part des cartes. Reste : Fabrication encore manuelle.
- [x] **13.20** Valider les résultats sur des corpus indépendants des données de développement.
  - Mesuré au banc. Preuve : Corpus gelés : 534 et 151 recherches, jamais utilisés pour régler.

## 14. Cartes et téléchargements

**15 faits sur 22**

- [x] **14.1** Générer les propres cartes de VoltNav.
  - En service. Preuve : 89 régions de France fabriquées par notre chaîne (`tools/volt/maps_pipeline`).
- [x] **14.2** Réduire la dépendance aux serveurs Organic Maps.
  - Codé et intégré, en service. Preuve : Serveurs d'Organic Maps coupés dans VoltNav, contrôle automatique. À savoir : Capture réseau encore à faire.
- [x] **14.3** Héberger les cartes sur le VPS.
  - En service. Preuve : Cartes du 23/12 servies par le VPS.
- [ ] **14.4** Héberger les index de recherche.
  - En service. Constat : 36 départements de lieux détaillés en service. Reste : Dernier lot à publier.
- [x] **14.5** Héberger les données BAN.
  - En service. Preuve : 94 fichiers BAN en service.
- [x] **14.6** Mettre en place un catalogue signé.
  - Codé et intégré, en service. Preuve : Ed25519 : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/Ed25519.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackManifest.kt`.
- [ ] **14.7** Publier les cartes françaises actualisées.
  - En service. Constat : Cartes du 23/12 publiées. Reste : Elles n'ont pas les radars : régénération des 89 cartes décidée le 25/12, publication sur nouvel accord.
- [x] **14.8** Gérer les packs de cartes.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/data/VoltDataManager.kt`, `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltNearbyMapsActivity.kt`.
- [ ] **14.9** Permettre le choix des packs lors de l'inscription ou de l'invitation des testeurs.
  - Codé et intégré, vu sur émulateur. Constat : Cartes proposées au premier lancement, avec ou sans invitation. Reste : Un administrateur ne peut pas choisir des cartes dans l'invitation. Proposé après la 6.1 : cela dirait au serveur où vit à peu près le testeur.
- [x] **14.10** Simplifier le téléchargement initial.
  - Codé et intégré, vu sur émulateur. Preuve : Cartes et recherche en une action (`android/app/src/main/java/fr/hexoria/volt/app/maps/VoltOfflineDownload.kt`).
- [x] **14.11** Proposer les cartes des départements voisins.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/maps/NearbyMaps.kt` : 25, 50 ou 100 km.
- [ ] **14.12** Améliorer la gestion des zones frontalières.
  - Codé et intégré, mesuré au banc. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/UnknownArea.kt` ; frontières contrôlées avant publication. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **14.13** Gérer les trajets entre plusieurs pays.
  - Codé et intégré, mesuré au banc. Constat : Banc Belgique et Luxembourg 61 cas sur 61. Reste : Cartes non publiées, donc rien à utiliser pour un testeur.
- [ ] **14.14** Intégrer les cartes Belgique et Luxembourg selon leur disponibilité.
  - Mesuré au banc. Constat : Cartes fabriquées et vérifiées. Reste : Non publiées ; elles n'ont pas les radars, à refaire.
- [x] **14.15** Télécharger conjointement les cartes et leurs données de recherche.
  - Codé et intégré, vu sur émulateur. Preuve : 56 Mo pour la Somme, cartes et recherche ensemble.
- [x] **14.16** Éviter les incompatibilités entre versions de cartes et d'index.
  - Codé et intégré, vu sur émulateur. Preuve : Versions contrôlées dans le catalogue signé.
- [x] **14.17** Reprendre automatiquement un téléchargement interrompu.
  - Codé et intégré, vu sur émulateur. Preuve : Reprise après arrêt forcé et retour du Wi-Fi.
- [x] **14.18** Gérer les coupures Internet.
  - Codé et intégré, vu sur émulateur. Preuve : Wi-Fi coupé : aucune donnée mobile utilisée, « En attente du Wi-Fi ».
- [x] **14.19** Vérifier l'intégrité des fichiers.
  - Codé et intégré, vu sur émulateur. Preuve : Fichier abîmé refusé, empreintes contrôlées.
- [ ] **14.20** Permettre un retour à une version fonctionnelle en cas d'échec.
  - Codé et intégré. Preuve : Remplacement d'un bloc ou pas du tout (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackTransaction.kt`), vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [x] **14.21** Gérer proprement le manque d'espace de stockage.
  - Codé et intégré, vu sur émulateur. Preuve : Disque presque plein : message clair, reprise possible.
- [x] **14.22** Étudier les mises à jour différentielles, sans en faire un blocage immédiat.
  - Étude ou document. Preuve : Étude faite : garder les cartes identiques d'une version à l'autre. À savoir : Pas commencé : aujourd'hui, une nouvelle version fait tout retélécharger.

## 15. Refonte graphique de la carte

**13 faits sur 25**

C'est l'un des points sur lesquels tu avais particulièrement insisté pour la 6.1 : **obtenir un véritable effet WOW**, et pas simplement une carte Organic Maps légèrement modifiée.

- [x] **15.1** Créer une identité visuelle propre à VoltNav.
  - Codé et intégré, vu sur émulateur. Preuve : `docs/volt/MAP_THEMES.md`, couleurs et formes propres. À savoir : Avis de Guillaume sur le S26.
- [ ] **15.2** Moderniser profondément le rendu cartographique.
  - Codé et intégré, vu sur émulateur. Preuve : PR 141 et 163, rendu refait. Reste : « Effet WOW » : à juger par Guillaume sur le S26.
- [x] **15.3** Améliorer les couleurs des routes.
  - Codé et intégré, vu sur émulateur. Preuve : Vu dans les trois thèmes.
- [x] **15.4** Améliorer la hiérarchie visuelle des axes routiers.
  - Codé et intégré, vu sur émulateur. Preuve : Grands axes affirmés, bretelles plus claires (`docs/volt/reviews/CARTE_61.md`).
- [x] **15.5** Améliorer les contrastes.
  - Codé et intégré, vu sur émulateur. Preuve : Contrôle automatique des couleurs. À savoir : Bâtiments de nuit encore peu contrastés.
- [ ] **15.6** Améliorer le rendu des bâtiments.
  - Codé et intégré, vu sur émulateur. Constat : Bâtiments distincts de nuit dans les 3 thèmes. Reste : Contraste faible ; hauteur réelle connue pour 0,2 à 2 % des bâtiments, estimée ailleurs.
- [ ] **15.7** Améliorer la carte 3D.
  - Codé et intégré. Preuve : `libs/drape_frontend/building_light.hpp`. Reste : En guidage, l'émulateur retire la 3D : à voir sur le S26.
- [ ] **15.8** Améliorer la perspective pendant la navigation.
  - Codé et intégré. Constat : 50° en ville, 30° sur autoroute. Reste : À voir sur le S26.
- [ ] **15.9** Travailler le relief et la profondeur visuelle.
  - Codé et intégré. Constat : Ombres et volumes. Reste : Relief du terrain non affiché : hors 6.1.
- [x] **15.10** Améliorer le rendu des intersections.
  - Codé et intégré, vu sur émulateur. Preuve : Flèche dans le tracé, aucun nom ni feu posé dessus (PR 141, 163, 174).
- [x] **15.11** Améliorer la représentation des espaces naturels.
  - Codé et intégré, vu sur émulateur. Preuve : Thème Nature et couleurs refaites.
- [x] **15.12** Améliorer les noms de villes et de rues.
  - Codé et intégré, vu sur émulateur. Preuve : Villages nommés sur les vues larges (PR 163).
- [x] **15.13** Réduire la surcharge visuelle.
  - Codé et intégré, vu sur émulateur. Preuve : `libs/drape_frontend/map_context.cpp` : contenu selon la situation.
- [x] **15.14** Masquer les numéros de maisons inutiles.
  - Codé et intégré, vu sur émulateur. Preuve : Masqués en exploration et en guidage.
- [ ] **15.15** Conserver les numéros lorsqu'ils sont pertinents pour une adresse recherchée.
  - Codé et intégré. Constat : Numéros de la rue d'arrivée si une adresse précise est demandée. Reste : Pas relevé sur émulateur.
- [x] **15.16** Améliorer l'apparence des points d'intérêt.
  - Codé et intégré, vu sur émulateur. Preuve : Pictogrammes par famille.
- [x] **15.17** Améliorer l'apparence des bornes de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : Hexagone, comme dans l'app.
- [ ] **15.18** Améliorer la représentation du trafic.
  - Codé et intégré. Constat : Quatre états d'événement. Reste : Rendu ordinateur seulement ; pas de densité de circulation.
- [x] **15.19** Améliorer la lisibilité de l'itinéraire.
  - Codé et intégré, vu sur émulateur. Preuve : Bordure sombre, alternatives distinctes. À savoir : Carte brièvement blanche au départ du guidage : corrigée (PR 188 intégrée), à revoir sur émulateur.
- [x] **15.20** Améliorer l'apparence du véhicule sur la carte.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VehicleMarkerPainter.kt`, choix du véhicule affiché.
- [ ] **15.21** Lisser l'animation du véhicule.
  - Codé et intégré. Preuve : `libs/map/extrapolation/vehicle_motion.hpp` : images figées 50,7 → 1,5 % à 10 km/h en simulation. Reste : Fluidité à voir en voiture.
- [ ] **15.22** Lisser les mouvements de caméra.
  - Codé et intégré. Constat : Caméra selon vitesse et manœuvre, tests. Reste : Fluidité à voir en voiture.
- [ ] **15.23** Éviter les déplacements et rotations brusques.
  - Codé et intégré. Preuve : Rotation limitée, cap ignoré à l'arrêt (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/HeadingPolicy.kt`). Reste : Fluidité à voir en voiture.
- [ ] **15.24** Conserver de bonnes performances graphiques.
  - Codé et intégré. Preuve : Repli automatique (`libs/drape_frontend/follow_frame_rate.hpp`). Reste : Aucune mesure sur téléphone.
- [ ] **15.25** Vérifier la stabilité du rendu Vulkan.
  - Codé et intégré. Preuve : Plantage de caméra corrigé (PR 154). Reste : Vulkan jamais éprouvé sur le S26 avec la 6.1.

## 16. Thèmes graphiques

**3 faits sur 4**

**Clarté — thème par défaut**

- [x] **16.1** Carte claire, moderne, épurée et lisible en journée.
  - Codé et intégré, vu sur émulateur. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut.

**Graphite**

- [x] **16.2** Carte sombre, premium, adaptée à la conduite nocturne.
  - Codé et intégré, vu sur émulateur. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut. À savoir : Bâtiments de nuit peu contrastés.

**Nature**

- [x] **16.3** Carte privilégiant les espaces naturels et les couleurs douces.
  - Codé et intégré, vu sur émulateur. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut.

Illustrations de principe des trois directions graphiques, pas des captures réelles de VoltNav.

- [ ] **16.4** Les trois thèmes devaient rester accessibles dans les réglages, avec Clarté sélectionné par défaut et une gestion cohérente des modes jour et nuit.
  - Codé et intégré, vu sur émulateur. Constat : Trois thèmes dans les réglages, Clarté par défaut. Reste : Jour et nuit mêlés après un changement de thème : corrigé (PR 188 intégrée), à revoir sur émulateur.

## 17. Refonte de l'interface utilisateur

**19 faits sur 23**

- [x] **17.1** Revoir l'ensemble des menus.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/home/VoltHomeSheet.kt`, réglages en rubriques.
- [ ] **17.2** Supprimer progressivement l'apparence héritée d'Organic Maps.
  - Codé et intégré, vu sur émulateur. Constat : Écrans principaux refaits. Reste : Restent des écrans d'origine : favoris, éditeur, aide.
- [x] **17.3** Simplifier l'organisation des réglages.
  - Codé et intégré, vu sur émulateur. Preuve : Réglages regroupés, recherche conservée.
- [x] **17.4** Réduire le nombre de manipulations nécessaires.
  - Codé et intégré, vu sur émulateur. Preuve : Cartes et recherche en une action, véhicule en un champ.
- [x] **17.5** Moderniser les boutons.
  - Codé et intégré, vu sur émulateur. Preuve : Style commun de l'app.
- [x] **17.6** Moderniser les icônes.
  - Codé et intégré, vu sur émulateur. Preuve : Icônes VoltNav, manœuvres comprises.
- [x] **17.7** Harmoniser les couleurs.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltSettingsCards.kt` et thème global.
- [x] **17.8** Harmoniser la typographie.
  - Codé et intégré, vu sur émulateur. Preuve : Thème global.
- [x] **17.9** Harmoniser les espacements.
  - Codé et intégré, vu sur émulateur. Preuve : Thème global.
- [x] **17.10** Moderniser les panneaux inférieurs.
  - Codé et intégré, vu sur émulateur. Preuve : Accueil, trajet et bornes proches ; boutons atteignables en paysage (PR 153).
- [x] **17.11** Moderniser les fenêtres modales.
  - Codé et intégré, vu sur émulateur. Preuve : Fenêtres du thème VoltNav.
- [x] **17.12** Revoir les écrans de sélection des véhicules.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltGarageActivity.kt`.
- [x] **17.13** Revoir les écrans de recherche.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/search/VoltSearchResultRow.kt`.
- [x] **17.14** Revoir les fiches de destinations.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/places/VoltPlaceActionBar.kt`.
- [x] **17.15** Revoir les fiches de bornes de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltChargerCard.kt`.
- [ ] **17.16** Revoir les fiches de stations-service.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelStopsDialog.kt`. Reste : Liste vue ; fiche avec prix à confirmer.
- [x] **17.17** Revoir les écrans de téléchargement.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltOfflineCard.kt`.
- [x] **17.18** Revoir l'écran de préparation d'un itinéraire.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltTripSheetView.kt`.
- [x] **17.19** Revoir les écrans d'erreur.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltRouteFailure.kt`, `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltNoMap.kt`.
- [ ] **17.20** Améliorer les animations et transitions.
  - Codé et intégré. Constat : Transitions ajoutées. Reste : Fluidité à juger sur le S26.
- [x] **17.21** Adapter l'interface aux différentes tailles d'écran.
  - Codé et intégré, vu sur émulateur. Preuve : Petit écran, paysage, texte à 200 %. À savoir : Tablette et pliable non essayés.
- [x] **17.22** Remplacer l'ancien splash screen Organic Maps.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltSplash.kt`.
- [ ] **17.23** Donner une impression d'application commerciale aboutie.
  - Codé et intégré, vu sur émulateur. Constat : Captures avant et après sur émulateur. Reste : Avis de Guillaume et des testeurs.

## 18. Interface pendant la navigation

**9 faits sur 14**

- [x] **18.1** Améliorer le panneau d'instructions.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltNavPanelView.kt` ; « Vous arriverez à destination » au lieu d'une arrivée annoncée trop tôt (PR 171).
- [x] **18.2** Améliorer la lisibilité des prochaines manœuvres.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltManeuverText.kt`, virages rapprochés vus.
- [x] **18.3** Afficher clairement l'heure d'arrivée.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`.
- [x] **18.4** Afficher clairement la distance restante.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`.
- [x] **18.5** Afficher clairement la durée restante.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`.
- [x] **18.6** Afficher le pourcentage de batterie estimé à l'arrivée.
  - Codé et intégré, vu sur émulateur. Preuve : Même niveau qu'en préparation (PR 182). À savoir : Justesse à mesurer en voiture.
- [ ] **18.7** Adapter les informations aux véhicules thermiques.
  - Codé et intégré. Constat : Carburant à la place de la batterie. Reste : Pas relevé en guidage.
- [x] **18.8** Rendre les panneaux plus compacts.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltCompactPanel.kt`.
- [x] **18.9** Laisser davantage de place à la carte.
  - Codé et intégré, vu sur émulateur. Preuve : Panneau compact, vu en portrait et paysage.
- [ ] **18.10** Améliorer l'affichage des limitations de vitesse.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/radar/SpeedAssist.kt`, vitesse masquée sans position. Reste : À voir sur téléphone.
- [ ] **18.11** Améliorer les alertes.
  - Codé et intégré, vu sur émulateur. Preuve : Alertes gardées même sans droit de notifier (PR 160). Reste : Zones de danger inutilisables avec les cartes actuelles, sans radars.
- [ ] **18.12** Éviter les informations redondantes.
  - Codé et intégré, vu sur émulateur. Constat : Panneaux allégés. Reste : Double attribution sur la carte : corrigée (PR 188 intégrée), à revoir sur émulateur.
- [x] **18.13** Améliorer l'affichage des prochains arrêts de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingStopMarks.kt`, prochain arrêt affiché.
- [ ] **18.14** Permettre une consultation rapide sans distraire le conducteur.
  - Codé et intégré. Preuve : Questions reportées tant que la voiture roule (PR 187). Reste : À juger en voiture.

## 19. Cadrage de la carte et caméra

**6 faits sur 12**

- [x] **19.1** Afficher correctement l'ensemble de l'itinéraire après son calcul.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/PlanningCamera.kt`. À savoir : S26 à confirmer : défaut signalé sur ce téléphone.
- [ ] **19.2** Corriger le mauvais cadrage observé lors de la sélection d'une destination.
  - Codé et intégré, vu sur émulateur. Preuve : Corrigé (PR 106). Reste : Le défaut venait du S26 : à y revoir.
- [x] **19.3** Ne pas obliger l'utilisateur à déplacer manuellement la carte.
  - Codé et intégré, vu sur émulateur. Preuve : Vue gardée si le conducteur a bougé la carte (PR 150).
- [x] **19.4** Améliorer le recentrage automatique.
  - Codé et intégré, vu sur émulateur. Preuve : Retour au suivi vu.
- [x] **19.5** Améliorer la vue d'ensemble du trajet.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/RouteOverview.kt`, bouton « Voir tout le trajet ».
- [ ] **19.6** Adapter le zoom à la vitesse.
  - Codé et intégré. Constat : Zoom continu de 20 à 130 km/h. Reste : À voir en voiture.
- [ ] **19.7** Adapter le zoom aux prochaines intersections.
  - Codé et intégré. Constat : Rapprochement pendant les 18 dernières secondes. Reste : À voir en voiture.
- [ ] **19.8** Améliorer le comportement lorsque le véhicule est immobile.
  - Codé et intégré. Constat : Zoom et cap gardés à l'arrêt, tests C++. Reste : À voir en voiture.
- [ ] **19.9** Améliorer le comportement lorsque l'utilisateur est à pied.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Comportement d'origine à pied. Reste : Pas d'amélioration ni d'essai propres à la 6.1.
- [x] **19.10** Gérer l'absence de position GPS.
  - Codé et intégré, vu sur émulateur. Preuve : « Position perdue » au bandeau et en notification, puis retour.
- [x] **19.11** Gérer la rotation de l'écran.
  - Codé et intégré, vu sur émulateur. Preuve : Rotation en préparation, échec, recharge et zones.
- [ ] **19.12** Améliorer la transition entre exploration libre et navigation.
  - Codé et intégré. Constat : Transitions de caméra. Reste : Départ du guidage corrigé (PR 188 intégrée), à revoir sur émulateur puis sur le S26.

## 20. Reprise de navigation et stabilité des trajets

**10 faits sur 16**

C'est un chantier critique identifié dans les contre-expertises de la 6 et de la 6.1.

- [x] **20.1** Restaurer correctement un trajet interrompu.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltTripResume.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripKeeper.kt`.
- [x] **20.2** Restaurer correctement un trajet après fermeture de l'application.
  - Codé et intégré, vu sur émulateur. Preuve : Deux arrêts forcés, GPS absent.
- [ ] **20.3** Restaurer correctement un trajet après redémarrage du téléphone.
  - Codé et intégré. Constat : Trajet écrit sur le téléphone. Reste : Redémarrage complet du téléphone non joué.
- [x] **20.4** Associer chaque reprise au bon itinéraire.
  - Codé et intégré, vu sur émulateur. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripResume.kt` : arrivée, étapes et véhicule comparés.
- [ ] **20.5** Empêcher qu'un trajet B reprenne accidentellement le trajet A.
  - Codé et intégré. Preuve : Le départ automatique n'existe plus (PR 132) : seul « Démarrer » lance le guidage du trajet affiché. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [x] **20.6** Gérer un échec de calcul sans restaurer un ancien trajet incorrect.
  - Codé et intégré, vu sur émulateur. Preuve : Échec dit une fois, trajet gardé (PR 145, 150, 152).
- [ ] **20.7** Gérer une position GPS ancienne.
  - Codé et intégré. Preuve : Âge de la position contrôlé (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/ResumeOrigin.kt`), vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **20.8** Gérer le départ manuel.
  - Codé et intégré. Constat : Départ manuel gardé, vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **20.9** Restaurer correctement la progression.
  - Codé et intégré. Constat : Progression comptée une seule fois. Reste : Pas relevé sur émulateur.
- [x] **20.10** Restaurer les étapes intermédiaires.
  - Codé et intégré, vu sur émulateur. Preuve : Étapes gardées dans l'ordre.
- [x] **20.11** Restaurer les arrêts de recharge.
  - Codé et intégré, vu sur émulateur. Preuve : Arrêts de recharge gardés.
- [ ] **20.12** Gérer une sortie de borne pendant une reprise.
  - Codé et intégré, vu sur émulateur. Preuve : Charge fermée au départ de la borne (PR 123, 127, 133). Reste : En voiture.
- [x] **20.13** Gérer la fermeture de l'application lorsque le véhicule est immobile.
  - Codé et intégré, vu sur émulateur. Preuve : Charge à l'arrêt non prise pour un trajet en cours.
- [x] **20.14** Éviter les doubles fenêtres de reprise.
  - Codé et intégré, vu sur émulateur. Preuve : Une seule feuille de reprise.
- [x] **20.15** Refaire graphiquement la modale de reprise, que tu trouvais particulièrement mauvaise.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltResumeSheet.kt`. À savoir : Avis de Guillaume sur le S26.
- [x] **20.16** Vérifier conjointement les corrections des PR 123 et 125.
  - Codé et intégré, vu sur émulateur. Preuve : Les deux sont dans la candidate ; cas de reprise 1 à 7 joués sur émulateur.

## 21. Android Auto

**1 fait sur 17**

- [ ] **21.1** Rendre VoltNav réellement utilisable sur Android Auto.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Guidage affiché en voiture avec l'Alpha 5. Reste : Jamais vu dans la 6.1, même sur le simulateur d'Android Auto.
- [x] **21.2** Permettre les essais via King Installer pendant le développement.
  - Codé et intégré, utilisé en voiture (Alpha 5). Preuve : Installation par ce moyen réussie avec l'Alpha 5.
- [ ] **21.3** Améliorer l'affichage de la carte sur l'écran du véhicule.
  - Codé et intégré. Preuve : Rendus refaits (PR 155). Reste : Simulateur puis voiture.
- [ ] **21.4** Adapter les instructions de navigation.
  - Codé et intégré. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/NavigationScreen.java`. Reste : Simulateur puis voiture.
- [ ] **21.5** Afficher les informations énergétiques pertinentes.
  - Codé et intégré. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/VoltCarTrip.java`. Reste : Simulateur puis voiture.
- [ ] **21.6** Afficher le pourcentage estimé à l'arrivée.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/CarTripText.kt`. Reste : Simulateur puis voiture.
- [ ] **21.7** Intégrer les arrêts de recharge.
  - Codé et intégré. Preuve : Même durée que sur le téléphone, recharges comprises (PR 159). Reste : Simulateur puis voiture.
- [ ] **21.8** Intégrer les stations-service.
  - Codé et intégré. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/CategoriesScreen.java`. Reste : Simulateur puis voiture.
- [ ] **21.9** Améliorer la recherche de destinations.
  - Codé et intégré. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/search/SearchScreen.java`. Reste : Simulateur puis voiture.
- [ ] **21.10** Corriger la recherche vocale qui ne fonctionnait pas lors de tes essais.
  - Codé et intégré. Preuve : Réécrite : `android/libs/car/src/main/java/app/organicmaps/car/screens/search/VoltCarVoice.java`. Reste : Preuve seulement en voiture.
- [ ] **21.11** Vérifier la réception des résultats de reconnaissance vocale.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/CarSearchTrace.kt` note ce qui est reçu, sans le texte dicté. Reste : Preuve seulement en voiture.
- [ ] **21.12** Gérer les connexions et déconnexions Android Auto.
  - Codé et intégré. Preuve : PR 134. Reste : Preuve seulement en voiture.
- [ ] **21.13** Synchroniser correctement le téléphone et l'écran du véhicule.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ask/QuestionAlert.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltCarPreparationSource.kt`. Reste : Preuve seulement en voiture.
- [ ] **21.14** Gérer les changements de trajet depuis les deux interfaces.
  - Codé et intégré. Preuve : Un ancien appui est refusé (PR 134). Reste : Preuve seulement en voiture.
- [ ] **21.15** Vérifier la reprise après une déconnexion.
  - Codé et intégré. Preuve : `restoreInCar` dans `android/app/src/main/java/fr/hexoria/volt/app/VoltTripResume.kt`. Reste : Preuve seulement en voiture.
- [ ] **21.16** Effectuer de véritables essais en voiture.
  - Utilisé en voiture (Alpha 5). Constat : Alpha 5 seulement. Reste : Essai de la 6.1 par Guillaume.
- [ ] **21.17** Préparer la conformité nécessaire à une future distribution officielle Android Auto.
  - Préparé. Preuve : Règles relues dans `docs/volt/ANDROID_AUTO.md`. Reste : Dossier de distribution à faire après un essai réussi.

## 22. Synthèse vocale

**4 faits sur 12**

- [ ] **22.1** Remplacer ou améliorer la voix robotique habituelle des GPS.
  - Codé et intégré. Preuve : Voix naturelle codée (`android/app/src/main/java/fr/hexoria/volt/app/voice/natural/NaturalVoice.kt`). Reste : Éteinte et en pause ; la voix du système reste utilisée.
- [x] **22.2** Exploiter les moteurs TTS Android compatibles.
  - Codé et intégré, vu sur émulateur, utilisé en voiture (Alpha 5). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/NavSpeechEngine.kt`.
- [ ] **22.3** Permettre l'utilisation de moteurs vocaux installés séparément.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/VoiceSettingsActivity.kt`. Reste : Derrière un interrupteur éteint ; essai sur téléphone à faire.
- [ ] **22.4** Tester les moteurs vocaux plus naturels.
  - Mesuré au banc. Preuve : Mesures sur ordinateur (`docs/volt/VOICE.md`). Reste : Écoute sur le S26.
- [x] **22.5** Conserver le laboratoire vocal expérimental.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/VoiceLabActivity.kt` conservé.
- [ ] **22.6** Améliorer la prononciation française.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/voice/SpeechNormalizer.kt`, tests. Reste : À écouter.
- [ ] **22.7** Améliorer la formulation des instructions.
  - Codé et intégré. Constat : Textes revus. Reste : À écouter.
- [ ] **22.8** Améliorer le timing des annonces.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/voice/SpeechQueue.kt`. Reste : À juger en roulant.
- [ ] **22.9** Éviter les annonces répétitives.
  - Codé et intégré, vu sur émulateur. Preuve : Une zone annoncée une seule fois ; consigne non coupée (PR 159). Reste : À juger en roulant.
- [ ] **22.10** Vérifier la diffusion audio sur Android Auto.
  - Codé et intégré, utilisé en voiture (Alpha 5). Constat : Entendue avec l'Alpha 5 ; le son est bien rendu sur émulateur. Reste : À refaire avec la radio de la voiture.
- [x] **22.11** Respecter les licences des moteurs vocaux.
  - Étude ou document. Preuve : `docs/volt/licenses`, `docs/volt/VOICE.md`. À savoir : Accord écrit sur une voix expérimentale encore à demander.
- [x] **22.12** Ne pas compromettre la licence de VoltNav en embarquant des composants incompatibles.
  - Codé et intégré. Preuve : Aucun moteur GPL dans l'application.

## 23. Notifications Android

**4 faits sur 8**

- [x] **23.1** Moderniser les notifications de navigation.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/notification/VoltNavigationNotification.kt`.
- [x] **23.2** Afficher les informations essentielles pendant un trajet.
  - Codé et intégré, vu sur émulateur. Preuve : Manœuvre, arrivée, batterie, position perdue.
- [x] **23.3** Gérer correctement les notifications lorsque l'application est en arrière-plan.
  - Codé et intégré, vu sur émulateur. Preuve : Guidage gardé en arrière-plan. À savoir : Longue durée sur le S26.
- [ ] **23.4** Permettre de reprendre rapidement la navigation.
  - Codé et intégré. Constat : Appui sur la notification. Reste : Pas relevé dans les essais.
- [ ] **23.5** Intégrer les alertes de recharge pertinentes.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/alerts/DrivingAlertNotifier.kt`. Reste : Éteintes par défaut ; à voir en voiture.
- [x] **23.6** Gérer les notifications de téléchargement.
  - Codé et intégré, vu sur émulateur. Preuve : Avancement et attente du Wi-Fi (PR 175).
- [ ] **23.7** Gérer les notifications de mises à jour.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/update/VoltUpdates.kt`. Reste : APK privée seulement ; aucune mise à jour réelle essayée.
- [ ] **23.8** Éviter les notifications inutiles ou répétitives.
  - Codé et intégré. Constat : Une alerte n'est pas répétée. Reste : À juger sur plusieurs jours.

## 24. iPhone et CarPlay

**5 faits sur 10**

Ce chantier avait été demandé en parallèle, mais ne devait pas bloquer la stabilisation Android.

- [x] **24.1** Étudier et préparer le portage iOS.
  - Étude ou document. Preuve : `docs/volt/IOS.md`, `docs/volt/reviews/PORTABILITY_IOS.md`.
- [ ] **24.2** Préparer la compilation de VoltNav sur iPhone.
  - Codé. Preuve : PR 88 : compile et démarre dans le simulateur, 410 tests sur 410. Reste : PR pas intégrée ; jamais lancée sur un vrai iPhone.
- [x] **24.3** Identifier les dépendances spécifiques à Apple.
  - Étude ou document. Preuve : `docs/volt/IOS.md`.
- [ ] **24.4** Préparer l'intégration CarPlay.
  - Codé. Preuve : Code CarPlay relu et corrigé dans la PR 88. Reste : Jamais vu à l'écran ; autorisation Apple nécessaire.
- [x] **24.5** Réutiliser autant que possible le moteur commun.
  - Codé. Preuve : C++ commun et `android/libs/ev` compilé pour l'iPhone.
- [ ] **24.6** Conserver les mêmes fonctionnalités énergétiques.
  - Codé. Constat : Calculs communs. Reste : Écrans énergie, garage et recharge absents sur iPhone.
- [ ] **24.7** Préparer la gestion des signatures Apple.
  - Étude ou document. Constat : Démarches décrites. Reste : Compte Apple payant, décision de Guillaume.
- [x] **24.8** Identifier les besoins en matériel macOS.
  - Étude ou document. Preuve : Compilation gratuite sur les Mac de GitHub.
- [ ] **24.9** Préparer une future distribution TestFlight.
  - Étude ou document. Constat : Étapes décrites. Reste : Compte Apple nécessaire.
- [x] **24.10** Ne pas introduire de régressions dans la version Android.
  - Codé et intégré. Preuve : Travail isolé dans la PR 88, tests Android inchangés.

## 25. Inscription et premier démarrage

**12 faits sur 16**

- [x] **25.1** Créer un véritable écran de bienvenue VoltNav.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/onboarding/VoltFirstRunActivity.kt`, jour et nuit.
- [x] **25.2** Créer un parcours d'inscription simple et rapide.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Vue de bout en bout avec le vrai serveur et une invitation jetable. À savoir : S26 à faire.
- [ ] **25.3** Demander un pseudo unique obligatoire.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Unique : oui, le serveur refuse un doublon (`tools/volt/testers/store.py`). Reste : Pas obligatoire aujourd'hui : demandé seulement pour créer un profil, et le profil est facultatif. À trancher par Guillaume.
- [x] **25.4** Rendre l'adresse e-mail facultative.
  - Codé et intégré, vu sur émulateur, en service. Preuve : E-mail facultatif.
- [x] **25.5** Attribuer un identifiant unique à chaque testeur.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Identifiant créé par le serveur.
- [x] **25.6** Simplifier la configuration du véhicule.
  - Codé et intégré, vu sur émulateur. Preuve : Un champ de recherche.
- [x] **25.7** Étudier la configuration par immatriculation.
  - Étude ou document. Preuve : `docs/volt/PLATE_LOOKUP.md`. À savoir : Étude faite, non retenu.
- [x] **25.8** Proposer les cartes à télécharger.
  - Codé et intégré, vu sur émulateur. Preuve : Dès la première position.
- [x] **25.9** Expliquer clairement le fonctionnement hors connexion.
  - Codé et intégré, vu sur émulateur. Preuve : Texte du premier lancement.
- [ ] **25.10** Présenter les fonctionnalités principales.
  - Codé et intégré, vu sur émulateur. Constat : Présentation courte. Reste : À juger par Guillaume et ses testeurs.
- [x] **25.11** Présenter la télémétrie et demander le consentement nécessaire.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Cinq partages, tous éteints au départ.
- [x] **25.12** Permettre de refuser la télémétrie sans bloquer inutilement l'application.
  - Codé et intégré, vu sur émulateur. Preuve : Navigation complète sans partage ni inscription.
- [ ] **25.13** Gérer l'ouverture depuis un lien d'invitation.
  - Codé et intégré, vu sur émulateur, en service. Constat : Lien et code prérempli vus sur émulateur. Reste : Depuis Google Play : attend l'empreinte de signature.
- [x] **25.14** Gérer les utilisateurs ayant déjà installé une ancienne version.
  - Codé et intégré, vu sur émulateur. Preuve : Mise à niveau Alpha 5 → 6.1 sans perte.
- [ ] **25.15** Corriger le problème de l'écran d'inscription qui ne s'était pas affiché sur ton téléphone.
  - Codé et intégré, vu sur émulateur. Preuve : L'écran ne s'ouvrait que dans la version Google Play ; corrigé (`71add8a4`). Reste : Preuve sur le S26 de Guillaume.
- [x] **25.16** Éviter de recommencer l'inscription à chaque mise à jour.
  - Codé et intégré, vu sur émulateur. Preuve : Données gardées après une mise à niveau.

## 26. Programme de testeurs privés

**8 faits sur 19**

- [ ] **26.1** Permettre d'inviter facilement les amis et la famille.
  - Codé et intégré, vu sur émulateur, en service. Constat : Invitations prêtes. Reste : Attend le lien Google Play et l'essai de Guillaume.
- [x] **26.2** Créer un système d'invitations.
  - Codé et intégré, vu sur émulateur, en service. Preuve : `tools/volt/testers` : une place par invitation.
- [x] **26.3** Créer des liens d'inscription.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Page d'invitation en ligne.
- [x] **26.4** Associer chaque installation à un testeur.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Une installation, un accès.
- [ ] **26.5** Permettre la sélection de packs de cartes.
  - Codé et intégré, vu sur émulateur. Constat : Choix fait dans l'application au premier lancement. Reste : Pas possible dans l'invitation. Proposé après la 6.1 : cela dirait au serveur où vit à peu près le testeur.
- [ ] **26.6** Centraliser les versions utilisées.
  - Codé et intégré, en service. Constat : Versions installées : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.7** Identifier les testeurs actifs.
  - Codé et intégré, en service. Constat : Téléphones actifs sur 7 jours : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [x] **26.8** Faciliter les remontées de bugs.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltReportActivity.kt`.
- [x] **26.9** Permettre de signaler un problème depuis l'application.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltReportActivity.kt`.
- [x] **26.10** Associer les diagnostics techniques aux signalements.
  - Codé et intégré, vu sur émulateur. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/ReportContext.kt`, avec accord propre à chaque envoi.
- [ ] **26.11** Suivre les crashs.
  - Codé et intégré, en service. Constat : Plantages groupés : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.12** Suivre les performances.
  - Codé et intégré, en service. Constat : Mesures de fluidité : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.13** Suivre les problèmes de recherche.
  - Codé et intégré, en service. Constat : Temps, recherches vides et rang choisi : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.14** Suivre les problèmes de calcul d'itinéraire.
  - Codé et intégré, en service. Constat : Temps et échecs de calcul : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.15** Suivre les erreurs d'estimation énergétique.
  - Codé et intégré, en service. Constat : Écarts d'énergie : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore.
- [ ] **26.16** Informer les testeurs des nouvelles versions.
  - Préparé. Constat : Notes prévues avec Google Play. Reste : Rien d'envoyé.
- [x] **26.17** Permettre de quitter le programme.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Départ vu sur émulateur.
- [x] **26.18** Permettre de supprimer ses données.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Testeur jetable effacé, rien ne restait. À savoir : Répétition complète avec le compte pilote à faire.
- [ ] **26.19** Préparer l'ouverture du programme aux testeurs internes Google Play.
  - Préparé. Preuve : `docs/volt/PLAY_INTERNAL_TEST_PREP.md`. Reste : Fichier final à reconstruire, signer et déposer.

## 27. Télémétrie et diagnostics

**10 faits sur 20**

- [x] **27.1** Centraliser les données techniques sur le VPS.
  - Codé et intégré, en service. Preuve : Service en ligne.
- [x] **27.2** Utiliser l'identifiant unique du testeur.
  - Codé et intégré, en service. Preuve : Pseudonyme lié à l'accès (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/Pseudonym.kt`).
- [x] **27.3** Respecter le consentement de l'utilisateur.
  - Codé et intégré, vu sur émulateur, en service. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/ConsentLevels.kt` et filtre identique côté serveur. À savoir : Capture réseau de preuve à faire.
- [x] **27.4** Collecter uniquement les informations nécessaires.
  - Codé et intégré, en service. Preuve : Liste fermée de champs par niveau (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TelemetryPolicy.kt`). À savoir : Capture réseau de preuve à faire.
- [x] **27.5** Identifier la version exacte de l'application.
  - Codé et intégré, en service. Preuve : Version et commit joints.
- [x] **27.6** Identifier les caractéristiques techniques utiles du téléphone.
  - Codé et intégré, en service. Preuve : Modèle et version d'Android, selon l'accord.
- [ ] **27.7** Mesurer les temps de calcul.
  - Codé et intégré, en service. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/RouteTimeline.kt`. Reste : Mesuré avec des données d'essai seulement.
- [ ] **27.8** Mesurer les performances de recherche.
  - Codé et intégré, en service. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/SearchQualityMeter.kt`. Reste : Mesuré avec des données d'essai seulement.
- [ ] **27.9** Identifier les erreurs de téléchargement.
  - Codé et intégré. Constat : Erreurs notées sur le téléphone. Reste : Envoi non vérifié.
- [ ] **27.10** Identifier les erreurs de navigation.
  - Codé et intégré. Constat : Échecs de calcul notés. Reste : Envoi réel non vérifié.
- [ ] **27.11** Identifier les erreurs OBD2.
  - Codé et intégré. Constat : Journal du boîtier. Reste : Envoi réel non vérifié.
- [ ] **27.12** Identifier les écarts de consommation.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/ArrivalJournal.kt`. Reste : Attend de vrais trajets.
- [x] **27.13** Identifier les crashs.
  - Codé et intégré, en service. Preuve : Un vrai plantage est arrivé complet et a été lu (`docs/volt/reviews/CRASH_NATIF_CAMERA.md`).
- [ ] **27.14** Gérer l'envoi différé en l'absence de connexion.
  - Codé et intégré. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/PersistentQueue.kt`, vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Vraie coupure à jouer.
- [x] **27.15** Éviter les doublons.
  - Codé et intégré, en service. Preuve : Un même envoi répété n'est compté qu'une fois (`tools/volt/telemetry/store.py`).
- [ ] **27.16** Éviter la perte de données lors d'une coupure réseau.
  - Codé et intégré. Constat : File écrite sur le téléphone, vérifiée par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Vraie coupure à jouer.
- [ ] **27.17** Limiter la conservation des données.
  - Codé et intégré, en service. Constat : 30 jours, ou 12 mois pour les trajets d'essai avec accord séparé. Reste : Première purge sur de vraies données attendue en janvier.
- [x] **27.18** Sécuriser les échanges avec le serveur.
  - Codé et intégré, en service. Preuve : HTTPS obligatoire, accès par appareil, clés dans le coffre d'Android (`android/app/src/main/java/fr/hexoria/volt/app/testers/SecretBox.kt`).
- [x] **27.19** Éviter la collecte injustifiée de données personnelles.
  - Codé et intégré, en service. Preuve : Pas de plaque, VIN ni numéro de série ; 500 m masqués au départ et à l'arrivée (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TraceGuard.kt`).
- [ ] **27.20** Mettre en place des mécanismes de suppression fiables.
  - Codé et intégré, vu sur émulateur, en service. Constat : Effacement prouvé avec un testeur jetable. Reste : Répétition complète avec le compte pilote à jouer.

## 28. Confidentialité et conformité

**9 faits sur 15**

- [ ] **28.1** Finaliser la politique de confidentialité.
  - En service. Constat : En ligne, sans passage « à valider » (relu le 25/12). Reste : Guillaume doit confirmer l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation.
- [ ] **28.2** Finaliser les conditions d'utilisation.
  - En service. Constat : En ligne, sans passage « à valider » (relu le 25/12). Reste : Guillaume doit confirmer l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation.
- [x] **28.3** Documenter les données collectées.
  - En service. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`.
- [x] **28.4** Documenter leur finalité.
  - En service. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`.
- [x] **28.5** Documenter leur durée de conservation.
  - En service. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`.
- [x] **28.6** Déterminer la base légale des signalements.
  - Codé et intégré, en service. Preuve : Consentement : case jamais cochée d'avance, refus du serveur sans elle, écrit sur la page en ligne des testeurs.
- [x] **28.7** Permettre le retrait du consentement.
  - Codé et intégré, vu sur émulateur, en service. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltTesterActivity.kt`.
- [x] **28.8** Permettre la suppression des données.
  - Codé et intégré, vu sur émulateur, en service. Preuve : Testeur jetable vraiment effacé, rien ne restait. À savoir : Répétition complète avec le compte pilote à faire.
- [ ] **28.9** Corriger les suppressions interrompues.
  - Codé et intégré, en service. Preuve : Demande gardée et rejouée (`android/app/src/main/java/fr/hexoria/volt/app/testers/VoltDataDeletion.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [ ] **28.10** Gérer les réponses serveur perdues pendant une suppression.
  - Codé et intégré. Constat : Rejeu sans double effet, vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application.
- [x] **28.11** Fournir un moyen de contact.
  - En service. Preuve : Adresse affichée sur le site.
- [ ] **28.12** Vérifier la conformité du site et de l'application.
  - Codé et intégré, en service. Constat : Pages et app alignées. Reste : Capture réseau avec et sans accord à faire.
- [ ] **28.13** Vérifier les déclarations de sécurité des données Google Play.
  - Préparé. Preuve : Réponses et fichier CSV rédigés (`tools/volt/play_data_safety.py`). Reste : Non soumis ; capture réseau avec et sans accord à faire.
- [x] **28.14** Respecter les licences des cartes et composants utilisés.
  - Codé et intégré. Preuve : `docs/volt/licenses`, mentions dans « À propos ».
- [x] **28.15** Ne pas présenter comme anonyme une donnée simplement pseudonymisée.
  - En service. Preuve : Le mot « pseudonyme » est utilisé, pas « anonyme ».

## 29. Infrastructure serveur et VPS

**13 faits sur 23**

- [x] **29.1** Héberger les services VoltNav sur ton VPS IONOS.
  - En service. Preuve : Services sur le VPS.
- [x] **29.2** Séparer les différents services Docker.
  - En service. Preuve : Un conteneur par service.
- [x] **29.3** Héberger le service de télémétrie.
  - En service. Preuve : En service.
- [x] **29.4** Héberger le service de gestion des testeurs.
  - En service. Preuve : En service, sur invitation.
- [x] **29.5** Héberger le service de cartes.
  - En service. Preuve : En service.
- [ ] **29.6** Héberger le service de recherche et de données.
  - En service. Constat : Données de recherche servies. Reste : Aucun service de recherche en ligne.
- [x] **29.7** Héberger le service de trafic.
  - En service. Preuve : Relais Bison Futé en service depuis le 22/12. À savoir : État non recontrôlé le 25/12.
- [ ] **29.8** Héberger le service de mises à jour.
  - En service. Constat : Emplacement prêt. Reste : Aucune mise à jour publiée.
- [x] **29.9** Héberger le site vitrine.
  - En service. Preuve : Contrôlé en ligne le 25/12.
- [ ] **29.10** Optimiser les ressources du VPS.
  - Préparé. Constat : Limites de mémoire par service. Reste : Pas de bilan de charge.
- [x] **29.11** Mettre en cache les données externes.
  - En service. Preuve : Trafic et prix gardés par le relais.
- [ ] **29.12** Automatiser les actualisations.
  - En service. Constat : Prix chaque heure, trafic en continu. Reste : Lieux et cartes fabriqués à la main.
- [ ] **29.13** Surveiller la disponibilité des services.
  - Préparé. Constat : Contrôle de la sauvegarde chaque jour. Reste : Aucune surveillance continue de disponibilité.
- [ ] **29.14** Surveiller les erreurs.
  - Préparé. Constat : Journaux lisibles. Reste : Aucune alerte d'erreur automatique.
- [ ] **29.15** Limiter la taille des journaux Docker.
  - Préparé. Constat : Limites écrites pour cartes, trafic, testeurs et télémétrie. Reste : Site et mises à jour : conteneurs à recréer, accord de Guillaume.
- [ ] **29.16** Mettre en place une rotation des journaux.
  - Préparé. Constat : Limites écrites pour cartes, trafic, testeurs et télémétrie. Reste : Site et mises à jour : conteneurs à recréer, accord de Guillaume.
- [ ] **29.17** Appliquer la politique de conservation des données.
  - Codé et intégré, en service. Constat : Purge horaire de la télémétrie, purge des sauvegardes à 12 jours. Reste : Première vraie purge à contrôler.
- [x] **29.18** Sécuriser les accès.
  - En service. Preuve : Accès par invitation, administration non publique.
- [x] **29.19** Ne pas perturber Hexoria et Brindille.
  - En service. Preuve : Autres sites non touchés lors de chaque mise en service.
- [x] **29.20** Mettre en place les sauvegardes Restic vers ton NAS.
  - En service. Preuve : Chaque nuit depuis le 23/12, chiffrée. À savoir : Réception de l'e-mail d'alerte à confirmer par Guillaume.
- [x] **29.21** Séparer les sauvegardes VoltNav des autres sauvegardes.
  - En service. Preuve : Dépôt réservé à VoltNav.
- [x] **29.22** Vérifier la possibilité de restauration.
  - En service. Preuve : Restauration réussie une fois le 23/12, contrôles compris.
- [ ] **29.23** Tester les comportements en cas d'indisponibilité du VPS.
  - Codé et intégré. Constat : L'app garde les dernières données connues. Reste : Panne du serveur non jouée.

## 30. Site Internet VoltNav

**11 faits sur 15**

- [x] **30.1** Disposer d'un véritable site de présentation.
  - En service. Preuve : Site en ligne.
- [x] **30.2** Présenter l'identité de VoltNav.
  - En service. Preuve : Site en ligne.
- [x] **30.3** Présenter les fonctionnalités électriques.
  - En service. Preuve : Site en ligne.
- [ ] **30.4** Présenter les fonctionnalités thermiques.
  - Préparé. Preuve : trois fiches essence, diesel et hybrides écrites sur la branche du site (`a56250cb`), avec la mention qu'aucun vrai véhicule n'a été essayé. Reste : Mise en ligne avec l'accord de Guillaume.
- [x] **30.5** Présenter les avantages du fonctionnement hors connexion.
  - En service. Preuve : Accent mis sur l'électrique.
- [x] **30.6** Présenter les fonctionnalités de navigation intelligente.
  - En service. Preuve : Accent mis sur l'électrique.
- [ ] **30.7** Présenter les captures de l'application.
  - En service. Constat : Démonstration et visuels. Reste : Captures de la 6.1 à mettre.
- [x] **30.8** Proposer l'accès au programme de testeurs.
  - En service. Preuve : Page testeurs.
- [x] **30.9** Gérer les liens d'invitation.
  - En service. Preuve : Page d'invitation.
- [ ] **30.10** Proposer les informations de téléchargement.
  - En service. Constat : Page des versions. Reste : Lien Google Play absent tant que rien n'est déposé.
- [x] **30.11** Présenter la politique de confidentialité.
  - En service. Preuve : En ligne.
- [x] **30.12** Présenter les conditions d'utilisation.
  - En service. Preuve : En ligne.
- [x] **30.13** Présenter les modalités de suppression des données.
  - En service. Preuve : En ligne.
- [ ] **30.14** Synchroniser l'ouverture du site et du programme de testeurs.
  - En service. Constat : Pages et serveur prêts. Reste : Ouverture réelle après Google Play.
- [x] **30.15** Ne pas présenter des fonctionnalités non validées comme pleinement opérationnelles.
  - En service. Preuve : Limites dites sur le site. À savoir : À relire à la sortie de la 6.1.

## 31. Mises à jour et Google Play

**5 faits sur 17**

- [x] **31.1** Mettre en place une gestion propre des versions.
  - Codé et intégré. Preuve : Numéros croissants contrôlés (`tools/volt/release_guard.py`).
- [x] **31.2** Identifier précisément les builds distribués.
  - Codé et intégré. Preuve : Commit, numéro et empreinte (`docs/volt/RELEASES.md`).
- [ ] **31.3** Permettre les mises à jour des testeurs.
  - Préparé. Constat : Google Play ou canal privé. Reste : Aucun testeur mis à jour réellement.
- [ ] **31.4** Mettre en place les mises à jour privées lorsque nécessaires.
  - Codé et intégré. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/update/UpdateInstaller.kt`. Reste : Jamais publiée ni essayée de bout en bout.
- [ ] **31.5** Préparer les signatures Android définitives.
  - Préparé. Constat : Clé d'envoi Google Play créée par Guillaume. Reste : Clé de signature Google au premier dépôt ; bascule des APK privées non faite.
- [ ] **31.6** Éviter les incompatibilités de signature entre versions.
  - Codé et intégré. Constat : Versions privée et Google Play côte à côte, certificats contrôlés. Reste : Passage des APK privées à la clé définitive.
- [x] **31.7** Générer les bundles AAB.
  - Codé et intégré. Preuve : `tools/volt/play_bundle.py`. À savoir : Dernier fichier périmé : à refaire sur la version finale.
- [ ] **31.8** Préparer la fiche Google Play.
  - Préparé. Preuve : fiche écrite en brouillon dans la PR 190. Reste : Relecture de Guillaume, icône carrée et image de présentation à faire.
- [ ] **31.9** Préparer les captures d'écran.
  - Préparé. Preuve : liste de 8 captures et règles de prise de vue dans la PR 190. Reste : Captures à prendre sur la version finale.
- [ ] **31.10** Préparer les descriptions.
  - Préparé. Preuve : descriptions courte et complète écrites dans la PR 190. Reste : Relecture de Guillaume.
- [ ] **31.11** Vérifier les exigences de confidentialité.
  - Préparé. Preuve : Audit P1 à P7 traité (`docs/volt/AUDIT_CONFIDENTIALITE_PLAY.md`). Reste : Capture réseau, puis envoi du formulaire.
- [x] **31.12** Vérifier les autorisations Android.
  - Codé et intégré. Preuve : `docs/volt/PLAY_INTERNAL_TEST_PREP.md`, contrôle automatique du bundle.
- [ ] **31.13** Vérifier la compatibilité des versions Android prises en charge.
  - Codé et intégré. Constat : Android 6 et suivants déclarés. Reste : Essais sur Android 17 seulement.
- [ ] **31.14** Publier l'Alpha 6.1 sur le canal de test interne Google Play.
  - Absent. Constat : Rien de déposé. Reste : Dépôt par Guillaume.
- [ ] **31.15** Permettre aux testeurs d'installer et de mettre à jour VoltNav simplement.
  - Absent. Constat : Rien de déposé. Reste : Dépôt par Guillaume.
- [x] **31.16** Préserver les données et réglages lors d'une mise à jour.
  - Codé et intégré, vu sur émulateur. Preuve : Alpha 5 → 6.1 sur émulateur et en CI. À savoir : S26 à faire.
- [ ] **31.17** Prévoir une procédure de correction rapide en cas de version défectueuse.
  - Étude ou document. Preuve : Procédure écrite (`docs/volt/PLAY_INTERNAL_TEST_PREP.md`). Reste : Jamais essayée.

## 32. Tests et qualité générale

**19 faits sur 38**

- [ ] **32.1** Réunir tous les chantiers dans une branche cohérente.
  - Codé et intégré. Preuve : Branche `claude/voltnav-61-candidate`. Reste : PR 88 (iPhone) encore dehors.
- [ ] **32.2** Éviter les fonctionnalités développées mais jamais intégrées.
  - Codé et intégré. Constat : Points codés mais non branchés listés ici (2.1, 3.7, 12.3, 22.1). Reste : À brancher ou à retirer.
- [x] **32.3** Vérifier les conflits entre PR.
  - Codé et intégré. Preuve : Un seul fil intègre, conflits réglés à chaque fusion.
- [ ] **32.4** Vérifier les régressions après fusion.
  - Codé et intégré, vu sur émulateur. Constat : Campagne puis rejeux. Reste : Rejeu des dernières fusions en cours.
- [x] **32.5** Compiler l'application Android complète.
  - Codé et intégré, vu sur émulateur. Preuve : Compilée à chaque version candidate.
- [x] **32.6** Vérifier la compilation native C++.
  - Codé et intégré, vu sur émulateur. Preuve : Compilée pour arm64 et x86_64. À savoir : Les tests C++ ne tournent pas dans la CI.
- [ ] **32.7** Vérifier les APK ARM64.
  - Codé et intégré. Constat : APK arm64 compilées. Reste : La 6.1 n'a jamais été lancée sur un téléphone.
- [ ] **32.8** Vérifier les bundles Google Play.
  - Préparé. Constat : Contrôle automatique prêt. Reste : À refaire sur la version finale.
- [ ] **32.9** Tester les anciennes versions Android.
  - Absent. Constat : Seul Android 17 a été essayé. Reste : Essayer au moins Android 8, 10 et 13.
- [x] **32.10** Corriger les crashs.
  - Codé et intégré, vu sur émulateur. Preuve : Plantages connus corrigés, aucun ouvert à la dernière campagne. À savoir : Téléphone à surveiller.
- [x] **32.11** Tester les installations neuves.
  - Vu sur émulateur. Preuve : Installation neuve vue. À savoir : Pas depuis Google Play.
- [x] **32.12** Tester les mises à jour depuis les anciennes Alpha.
  - Vu sur émulateur. Preuve : Alpha 5 → 6.1.
- [ ] **32.13** Tester les inscriptions.
  - Vu sur émulateur. Constat : Vu avec une invitation jetable. Reste : Nouveau passage complet à faire sur la dernière candidate.
- [x] **32.14** Tester les téléchargements interrompus.
  - Vu sur émulateur. Preuve : Wi-Fi coupé, app tuée, disque presque plein.
- [ ] **32.15** Tester les recherches en ligne et hors ligne.
  - Vu sur émulateur. Constat : Hors ligne : oui. Reste : En ligne : coupée.
- [x] **32.16** Tester les itinéraires courts et longs.
  - Vu sur émulateur. Preuve : Trajets de quelques kilomètres à plus de 80 km, et longs trajets au banc.
- [ ] **32.17** Tester les itinéraires transfrontaliers.
  - Mesuré au banc. Constat : Banc seulement. Reste : Cartes étrangères non publiées.
- [x] **32.18** Tester les véhicules électriques.
  - Vu sur émulateur. Preuve : e-208 et Kona. À savoir : En voiture : non.
- [ ] **32.19** Tester les véhicules thermiques.
  - Vu sur émulateur. Constat : Risque de panne sèche. Reste : Aucun vrai véhicule.
- [ ] **32.20** Tester les véhicules hybrides rechargeables.
  - Absent. Constat : Tests automatiques seulement. Reste : Parcours émulateur à faire.
- [ ] **32.21** Tester le fonctionnement avec et sans OBD2.
  - Vu sur émulateur. Constat : Avec simulateur et sans boîtier. Reste : Vrai boîtier avec la 6.1.
- [x] **32.22** Tester les arrêts de recharge.
  - Vu sur émulateur. Preuve : Plan, remplacement, retrait, charge interrompue.
- [x] **32.23** Tester les reprises de navigation.
  - Vu sur émulateur. Preuve : 7 cas, plus deux arrêts forcés.
- [x] **32.24** Tester les changements d'orientation.
  - Vu sur émulateur. Preuve : Écrans et trajet.
- [x] **32.25** Tester les pertes de GPS.
  - Vu sur émulateur. Preuve : Perte puis retour.
- [x] **32.26** Tester les pertes de connexion Internet.
  - Vu sur émulateur. Preuve : 15 minutes sans Wi-Fi, 0 octet mobile.
- [ ] **32.27** Tester les performances graphiques.
  - Absent. Constat : Aucune mesure utile : l'émulateur n'a pas de carte graphique. Reste : S26.
- [ ] **32.28** Tester la consommation de mémoire.
  - Absent. Constat : Rien de mesuré. Reste : S26.
- [x] **32.29** Tester sur émulateur.
  - Vu sur émulateur. Preuve : Niveaux A et B joués ; Android 17. À savoir : Niveau C et rejeux en cours.
- [ ] **32.30** Tester sur ton Samsung Galaxy S26 Ultra.
  - Absent. Constat : Rien de la 6.1. Reste : Guillaume.
- [ ] **32.31** Tester dans ta e-208.
  - Absent. Constat : Rien de la 6.1. Reste : Guillaume.
- [ ] **32.32** Tester Android Auto en conditions réelles.
  - Absent. Constat : Rien de la 6.1. Reste : Guillaume.
- [ ] **32.33** Vérifier la suppression des données.
  - Vu sur émulateur, en service. Constat : Testeur jetable effacé, 0 reste. Reste : Répétition en 9 étapes avec le compte pilote à jouer.
- [ ] **32.34** Vérifier les services serveur.
  - En service. Constat : Contrôles externes le 24/12, pages revues le 25/12. Reste : Trafic et purge à recontrôler.
- [x] **32.35** Effectuer une contre-expertise indépendante du code.
  - Étude ou document. Preuve : Contre-expertises d'Astra du 15 au 24/12, suivies plus bas. À savoir : Celle de la version finale reste à demander.
- [x] **32.36** Documenter les défauts P0, P1 et P2.
  - Étude ou document. Preuve : Revues du 25/12 et partie « Audits » de ce fichier.
- [x] **32.37** Distinguer ce qui est codé, intégré, compilé et réellement testé.
  - Étude ou document. Preuve : Ce fichier. À savoir : À tenir à jour.
- [x] **32.38** Ne pas considérer une fonctionnalité comme validée uniquement parce que ses tests unitaires passent.
  - Étude ou document. Preuve : Règle appliquée ici aux fonctions ; les calculs cochés sur tests seuls le disent.

## 33. Fonctionnalités évoquées pour plus tard

**0 fait sur 9**

Ces idées avaient également été discutées, mais je ne les considère pas comme des obligations bloquantes pour la 6.1, faute d'engagement explicite sur cette version.

- [ ] **33.1** Planifier des pauses repas sur les longs trajets.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.2** Détecter les horaires habituels de déjeuner et de dîner.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.3** Demander si l'utilisateur souhaite prévoir une pause.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.4** Choisir entre fast-food, restaurant ou commerce alimentaire.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.5** Permettre de sélectionner une enseigne précise, comme Burger King.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.6** Combiner une pause repas avec une recharge.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.7** Optimiser les pauses selon le temps total de trajet.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.8** Approfondir les itinéraires touristiques et panoramiques.
  - Absent. Constat : Rien dans le code. Reste : Après la 6.1.
- [ ] **33.9** Déployer les mises à jour différentielles des cartes.
  - Absent. Constat : Étude faite (14.22). Reste : Après la 6.1.

# Différence entre l'Alpha 6 et l'Alpha 6.1

| Chantier             | Alpha 6                       | Alpha 6.1                         |
| -------------------- | ----------------------------- | --------------------------------- |
| Moteur de navigation | Évolution majeure             | Optimisation et fiabilisation     |
| Recherche            | Nouvelle architecture hybride | Rapidité, stabilité et pertinence |
| Points d'intérêt     | Nouvelles données             | Qualité et actualisation          |
| Électrique           | Nouveau moteur énergétique    | Correction des estimations        |
| Thermique            | Intégration complète          | Stabilisation                     |
| Hybride              | Intégration                   | Correction des calculs            |
| OBD2                 | Architecture unifiée          | Reconnexion et fiabilité          |
| Recharge             | Planification intelligente    | Reprise et cas limites            |
| Carte                | Nouveaux styles et 3D         | Effet WOW et finitions            |
| Interface            | Refonte générale              | Cohérence et finition premium     |
| Android Auto         | Intégration améliorée         | Corrections et essais réels       |
| Testeurs             | Infrastructure et inscription | Ouverture effective               |
| Télémétrie           | Mise en place                 | Fiabilisation                     |
| Google Play          | Préparation technique         | Distribution interne              |
| iOS                  | Préparation parallèle         | Sans bloquer Android              |
| Serveur              | Déploiement des services      | Sécurisation et validation        |
| Qualité              | Intégration des chantiers     | Stabilisation complète            |

# Checklist de validation avant publication de la 6.1

**3/23 validés**

- [ ] Tous les chantiers Alpha 6 intégrés
  - Route au choix de la section 2 pas branchée, iPhone à part.

- [ ] Aucun défaut P0 bloquant
  - Aucun connu ouvert sur émulateur, mais le plantage natif de l'Alpha 5 n'a pas été rejoué et rien n'a été vu sur le S26.

- [ ] Défauts P1 critiques corrigés
  - Corrigés dans le code, le rejeu sur émulateur n'est pas fini.

- [ ] Recherche rapide et stable
  - 2,2 s au lieu de 7,2 s sur émulateur. Le correctif 0024 de stabilité est vu OK, le dernier réglage (0025) est à rejouer.

- [ ] Navigation et recalcul fiables
  - Vus sur émulateur, pas en voiture avec la 6.1.

- [ ] Estimations énergétiques cohérentes
  - Même niveau avant et pendant le guidage. Il manque de nouveaux trajets réels.

- [x] Reprise après recharge fonctionnelle
  - Vue sur émulateur, même après un arrêt forcé pendant la charge. À confirmer sur le S26.

- [x] Reprise après fermeture fonctionnelle
  - Vue sur émulateur, même après deux arrêts forcés sans GPS. À confirmer sur le S26.

- [ ] OBD2 avec reconnexion automatique
  - Reconnexion vue avec un simulateur, pas avec le vrai boîtier.

- [ ] Android Auto testé en voiture
  - Jamais vu, ni au simulateur DHU ni en voiture.

- [ ] Recherche vocale fonctionnelle
  - Réécrite, jamais essayée avec une vraie voix.

- [ ] Carte 3D et design réellement peaufinés
  - Refaits et vus sur émulateur. La 3D en guidage et la fluidité se jugent sur le S26.

- [ ] Menus et modales modernisés
  - Écrans principaux faits. Favoris, éditeur et aide gardent l'ancien style.

- [ ] Inscription visible et fonctionnelle
  - Vue sur émulateur avec le vrai serveur. Pas encore vue sur le S26 de Guillaume.

- [x] Téléchargements fiables
  - Vus sur émulateur avec le vrai serveur : coupure, reprise, Wi-Fi, fichier abîmé, disque presque plein. À confirmer sur le S26.

- [ ] Télémétrie et consentement fonctionnels
  - En service, partages éteints au départ. La capture réseau avec et sans accord manque.

- [ ] Confidentialité et suppression des données validées
  - Un testeur jetable a été effacé. La répétition complète avec le compte pilote manque.

- [ ] Serveurs et sauvegardes opérationnels
  - En service, une restauration réussie. Surveillance continue et limites de journaux à finir.

- [ ] Installation et mise à jour testées
  - Mise à niveau Alpha 5 vers 6.1 vue sur émulateur. Jamais installée depuis Google Play.

- [ ] Bundle Google Play validé
  - À refaire sur la version finale, puis à signer par Guillaume.

- [ ] Essai réel sur le S26 Ultra
  - Pas fait avec la 6.1.

- [ ] Essai réel dans la e-208
  - Pas fait avec la 6.1.

- [ ] Distribution interne Google Play ouverte
  - Aucun dépôt fait.

**Pour moi, la 6.1 ne devait pas être une simple Alpha 6 avec quelques corrections.** Elle devait être la convergence de tous les chantiers précédents, avec une application stable, une identité graphique forte, une navigation fiable et une expérience suffisamment aboutie pour que tu puisses la distribuer à tes proches sans devoir leur expliquer comment contourner chaque bug.

Avant de lancer une Alpha 7, je ferais reprendre cette liste par Claude, point par point, avec pour chaque demande un statut, une preuve dans le code, les tests effectués et les éventuels travaux restants. Cela éviterait que des fonctionnalités soient oubliées au fil des versions ou considérées comme terminées alors qu'elles n'ont jamais été essayées dans l'application.

# Audits et contre-expertises

Tous les audits reçus depuis le 15/12 sont ici. Une demande qui revient dans plusieurs audits est notée une fois, à sa première date ou dans le registre. Les demandes voisines d'un même audit sont réunies sur une ligne, et les consignes d'organisation ne sont pas reprises. Certains intitulés décrivent le défaut signalé : la case cochée veut dire qu'il est corrigé.

197 points : 97 faits, 33 corrigés mais à voir, 60 ouverts, 4 en attente de Guillaume, 3 sans objet.

### 15/12 : mise à jour des bornes IRVE (PR 1), 12 points

- [x] **I1** État « mise à jour en cours » toujours remis à zéro, même en cas d'erreur
  - Fait. `android/app/src/main/java/fr/hexoria/volt/app/IrvePackStore.kt`, réponse point par point dans `docs/volt/IRVE_REVIEW_REPORT.md`.
- [x] **I2** Repli automatique si le pack téléchargé est abîmé
  - Fait. Même rapport, tests d'échec.
- [x] **I3** Nouveau pack validé en entier avant de remplacer l'ancien
  - Fait. Un seul renommage, `docs/volt/IRVE_REVIEW_REPORT.md`.
- [x] **I4** Progression et fin visibles après un changement d'écran
  - Fait. État observable dans `android/app/src/main/java/fr/hexoria/volt/app/IrvePackStore.kt`.
- [x] **I5** Aucune mise à jour lancée deux fois en même temps
  - Fait. `docs/volt/IRVE_REVIEW_REPORT.md` point 5.
- [x] **I6** Fichier CSV coupé refusé
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/CsvReader.kt`.
- [x] **I7** Dates des sources contrôlées, pack ancien refusé
  - Fait. `docs/volt/IRVE_REVIEW_REPORT.md` point 7.
- [ ] **I8** Progression, phase de conversion et annulation
  - Corrigé, à voir. Codé et testé. Reste : Pas relevé dans les essais émulateur du 25/12.
- [ ] **I9** Mesure du fichier national complet (durée, mémoire)
  - Ouvert. Fait sur PC : 2,1 s, environ 80 Mo. Reste : Jamais mesuré sur téléphone.
- [x] **I10** Ressources de compression libérées
  - Fait. `docs/volt/IRVE_REVIEW_REPORT.md` point 10.
- [x] **I11** Même résultat entre les convertisseurs Python et Kotlin
  - Fait. Test `IrvePackUpdateTest`, fichier national identique.
- [x] **I12** Tests de fichiers tronqués, abîmés, dates fausses, échec de remplacement
  - Fait. `IrvePackUpdateTest`.

### 16/12 : interface 2.0 (PR 8) et coordination générale

- [ ] **U1** Fiche de borne : une seule station décrite, jamais un mélange de plusieurs
  - Corrigé, à voir. `docs/volt/reviews/GLOBAL_REVIEW_PR8.md`. Reste : À regarder sur téléphone.
- [x] **U2** Réglages déplacés gardés avec leurs valeurs
  - Fait. `SettingsTreeTest`.
- [x] **U3** Cap GPS : valeurs invalides refusées, pas d'oscillation autour de 5 km/h
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/HeadingPolicy.kt`.
- [ ] **U4** Même filtrage du cap dans Android Auto
  - Ouvert. Même code pour les deux écrans. Reste : Jamais essayé.
- [ ] **U5** Écran de démarrage à froid, à chaud et sans animations
  - Ouvert. Codé. Reste : À vérifier sur le S26.
- [ ] **U6** Anciennes références visuelles à Organic Maps retirées
  - Ouvert. Textes et logos principaux remplacés. Reste : Des icônes pour Android 7 et moins et des liens d'aide restent d'origine.
- [ ] **U7** Grandes polices, paysage, tablettes
  - Ouvert. Vu sur émulateur en paysage à 200 %. Reste : Tablette non essayée.
- [ ] **U8** Transitions téléphone vers Android Auto et retour sans perdre la navigation
  - Ouvert. Codé. Reste : DHU puis voiture.
- [ ] **U9** Même source pour les états mesuré, saisi, estimé, ancien sur le téléphone et la voiture
  - Ouvert. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryState.kt`. Reste : Vu sur émulateur côté téléphone seulement.
- [x] **U10** Une session Bluetooth ancienne ne peut pas perturber la suivante
  - Fait. `android/app/src/main/java/fr/hexoria/volt/app/BleObdTransport.kt`.
- [x] **U11** OBD2 en lecture seule
  - Fait. Liste fermée de commandes dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/Elm327.kt`.
- [x] **U12** Une source inconnue n'entre pas dans les calculs
  - Fait. `TelemetrySource.UNKNOWN` interdit, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryState.kt`.
- [ ] **U13** Voix : pas de doublon, pas d'annonce périmée après un recalcul, bonne cohabitation avec les appels et la musique
  - Ouvert. Codé et testé. Reste : Écoute sur téléphone et en voiture.
- [ ] **U14** Comparaison des moteurs Valhalla, OSRM, GraphHopper et BRouter
  - Ouvert. Étude faite, `docs/volt/reviews/GLOBAL_REVIEW_ROUTING.md`; moteur actuel gardé. Reste : Les gains de temps de calcul restent à prouver.
- [ ] **U15** Notifications : priorités, délais, jamais une donnée simulée ou périmée
  - Corrigé, à voir. `docs/volt/reviews/GLOBAL_REVIEW_NOTIFICATIONS.md`. Reste : À voir pendant une vraie navigation.

### 16/12 : trafic (PR 11)

- [x] **T1** Un serveur joignable au contenu figé ne passe pas pour récent
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficCache.kt`, tests dédiés.
- [x] **T2** Placement sur la bonne route par score, une confiance moyenne ne ferme jamais une route
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficMatcher.kt`.
- [x] **T3** Horaires de fermeture interprétés, sinon jamais confirmés
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/Datex2Parser.kt`.
- [x] **T4** Certitude inconnue traitée comme inconnue
  - Fait. Même fichier.
- [x] **T5** Dernière copie valide gardée avec son vrai âge
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficCache.kt`.
- [x] **T6** Protection contre les fichiers XML piégés et trop gros
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/Datex2Parser.kt`, limite de 8 Mo.
- [x] **T7** Plusieurs fournisseurs : choix par confiance et âge, contradictions signalées
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficOverlay.kt`.
- [ ] **T8** Performance mesurée sur de vraies routes
  - Ouvert. Non faite. Reste : À mesurer sur téléphone.
- [ ] **T9** Itinéraire qui évite vraiment un bouchon ou une fermeture
  - Ouvert. Information affichée seulement. Reste : Voir la section 3.

### 16/12 au 17/12 : essais des Alpha 2 et 3

- [ ] **R1** Véhicule par immatriculation
  - Ouvert. Aucune source ouverte et gratuite retenue. Reste : Limite acceptée le 16/12, choix par marque et modèle à la place.
- [x] **R2** Configuration du véhicule au premier lancement, facultative
  - Fait. Vu sur émulateur.
- [ ] **R3** Coût du trajet selon la motorisation, péages compris quand ils sont connus
  - Corrigé, à voir. `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltRouteCost.kt`. Reste : Péages connus seulement chez APRR et AREA.
- [x] **R4** Recherche pendant la frappe
  - Fait. Vu sur émulateur.
- [ ] **R5** Zoom automatique sans à-coups
  - Ouvert. Utilisé en voiture en Alpha 5, retouché depuis. Reste : Fluidité à juger sur le S26.
- [ ] **R6** Annonces superflues au rond-point
  - Ouvert. Codé et testé. Reste : Écoute en voiture.
- [ ] **R7** Recherche vocale
  - Ouvert. Réécrite. Reste : Jamais prouvée sur téléphone ni en voiture.
- [ ] **R8** Vue des sorties d'autoroute avec voies
  - Ouvert. Panneau et voies affichés quand la carte les donne. Reste : Cas complexes à essayer sur route.
- [ ] **R9** Fin de guidage à l'arrivée, drapeau conservé, retour à la carte
  - Corrigé, à voir. Vu sur émulateur en Alpha 2. Reste : À revoir sur la 6.1.

### 17/12 : planificateur électrique et choix des bornes

- [x] **P1** Une seule préparation visible, démarrage possible seulement avec le résultat final
  - Fait. `docs/volt/reviews/ALPHA3_PLANNER_REVIEW.md`, vu sur émulateur.
- [x] **P2** Niveau de batterie demandé avant le calcul, puis calcul relancé à chaque changement
  - Fait. Vu sur émulateur.
- [x] **P3** Un résultat ancien n'est jamais appliqué à un autre trajet
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripPreparation.kt`.
- [x] **P4** Arrêts de recharge reconnus par un identifiant, pas par leur nom
  - Fait. `android/app/src/main/java/fr/hexoria/volt/app/VoltAutoStops.kt`.
- [x] **P5** Pas d'arrêt sans recharge, une borne hors de portée ne masque plus les suivantes
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`, test dédié.
- [x] **P6** Plan revérifié portion par portion sur la route finale
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/PlanCheck.kt`.
- [x] **P7** Durée totale avec les recharges
  - Fait. Vu sur émulateur.
- [ ] **P8** Temps de calcul complet mesuré
  - Ouvert. Mesures sur PC seulement. Reste : À mesurer sur le S26.
- [ ] **P9** Réseaux préférés, réseaux évités, abonnements, prix maximal
  - Ouvert. Codé et testé (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`). Reste : L'effet sur un vrai trajet reste à voir.
- [ ] **P10** Phrase qui explique le choix (« économise 4,50 € pour 2 minutes »)
  - Ouvert. Codé en partie. Reste : À revoir avec de vrais tarifs.
- [ ] **P11** Disponibilité des bornes utilisée quand elle est récente
  - Ouvert. Codé, état inconnu si trop vieux. Reste : Couverture réelle à mesurer.

### 17/12 au 18/12 : exports OBD2, énergie, télémétrie et stabilité (Alpha 4)

- [ ] **O1** Température de batterie mal décodée
  - Ouvert. Décodage corrigé. Reste : À comparer à la voiture.
- [x] **O2** Pertes de liaison distinguées des arrêts normaux
  - Fait. `docs/volt/reviews/ALPHA4_OBD2_EXPORTS.md`.
- [x] **O3** Écouteurs et appareils audio exclus de la liste des boîtiers
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdSetup.kt`.
- [ ] **O4** Sens de l'énergie disponible et du SoH
  - Ouvert. Formules isolées, jamais appliquées comme certaines. Reste : Comparaison sur trois niveaux de batterie.
- [x] **O5** SoH jamais compté deux fois
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryCapacity.kt`.
- [ ] **O6** Moteur trop optimiste
  - Ouvert. Corrigé et rejoué en privé sur les trajets réels. Reste : Nouveaux trajets avec la 6.1.
- [x] **O7** Un trajet interrompu n'est pas comparé à la prévision complète
  - Fait. Tests dédiés.
- [x] **O8** Télémétrie de bout en bout jusqu'au tableau de bord
  - Fait. En service depuis l'Alpha 5.
- [ ] **O9** Plantage natif au premier plan
  - Ouvert. Cause du signal trouvée, garde-fou ajouté (`docs/volt/reviews/CRASH_NATIF_CAMERA.md`). Reste : Déclencheur non prouvé.
- [ ] **O10** Mémoire Java, native et graphique mesurée
  - Ouvert. Aucune mesure sur la 6.1. Reste : À faire sur le S26.
- [x] **O11** Reprise après fermeture sans lancer le guidage tout seul
  - Fait. Vu sur émulateur.
- [x] **O12** Symboles natifs gardés avec chaque APK livrée
  - Fait. Procédure appliquée, a servi à lire un vrai plantage.

### 18/12 au 19/12 : rendu réel, planches et OBD2

- [ ] **G1** Plus de « ? » après le pourcentage, dates humaines
  - Corrigé, à voir. Codé et testé. Reste : Pas relevé dans les essais du 25/12.
- [ ] **G2** Fiche lieu refaite
  - Corrigé, à voir. Codée. Reste : À juger sur le S26.
- [ ] **G3** Aucun texte coupé de 320 à 480 dp, jusqu'à 200 %
  - Ouvert. Vu en paysage à 200 % et à 360 dp. Reste : Toutes les largeurs non rejouées.
- [x] **G4** Routes principales à la bonne couleur
  - Fait. Vu sur émulateur.
- [ ] **G5** Position et destination bien distinguées
  - Corrigé, à voir. Codé. Reste : Pas relevé dans les essais du 25/12.
- [ ] **G6** Contraste des boutons bleu clair
  - Corrigé, à voir. Corrigé. Reste : À juger en plein soleil.
- [x] **G7** Énergie visible en paysage à 200 %
  - Fait. Vu sur émulateur.
- [ ] **G8** Volet déplié à 320 dp qui empiète sur le bandeau
  - Ouvert. Repli prévu. Reste : Pas rejoué à 320 dp sur la 6.1.
- [ ] **G9** Phrase de l'écran de démarrage
  - Attend Guillaume. Aujourd'hui « Le GPS qui connaît votre voiture ». Reste : L'audit demandait « Votre GPS électrique » : décision de Guillaume attendue.
- [x] **G10** Carrefour d'Abbeville au terre-plein, cause générale corrigée sans exception
  - Fait. Banc de routage permanent `tools/volt/routing_bench/scenarios.tsv`.
- [x] **G11** Réponses 401, 400 et 413 du serveur de télémétrie
  - Fait. `tools/volt/telemetry/test_server.py`, en service.
- [ ] **G12** Connexion OBD2 en un geste, sans jumelage forcé
  - Ouvert. Audit D1 à D8 traité dans le code (`docs/volt/reviews/OBD2_BLUETOOTH_AUDIT.md`). Reste : Essai avec le vrai boîtier.
- [x] **G13** Pages légales sans brouillon ni mention interne
  - Fait. Relu en ligne le 25/12.

### 19/12 au 20/12 : audit du planificateur (D1 à D7)

- [ ] **D1** Bornes de l'autre côté de l'autoroute
  - Corrigé, à voir. Accès calculé par les vraies routes (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/StationAccess.kt`). Reste : Aller et retour à rejouer.
- [x] **D2** Détours de chaque nouveau plan revérifiés
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripPreparation.kt`, rejoué sur 60 cas.
- [ ] **D3** Seule la marge en défaut est relevée
  - Corrigé, à voir. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripPreparation.kt`. Reste : Longs trajets à rejouer sur PC.
- [ ] **D4** Borne inatteignable écartée au lieu de déclarer le trajet impossible
  - Corrigé, à voir. Vu sur émulateur avec bornes refusées. Reste : Les 5 anciens échecs restent à rejouer.
- [ ] **D5** Réserve d'arrivée unique, dernière recharge gardée si utile
  - Corrigé, à voir. Tests dédiés. Reste : Longs trajets à rejouer.
- [x] **D6** Écart d'un demi-point toléré, sans marge gonflée
  - Fait. Rejoué sur 60 cas.
- [ ] **D7** Nouveau calcul sur la route réelle quand elle diffère
  - Corrigé, à voir. Tests dédiés. Reste : Un long trajet sans autoroute à rejouer.
- [ ] **D8** Comparaison avant et après sur les longs trajets, surcoût de calcul, recharges inutiles
  - Ouvert. Non faite. Reste : PC, `docs/volt/reviews/PLANNER_AUDIT.md` section 14.

### 20/12 au 21/12 : recherche, Places et destinations

- [x] **S1** Index national léger dans l'APK
  - Fait. Vu sur émulateur.
- [x] **S2** Commune trouvée même sans sa carte
  - Fait. Vu sur émulateur.
- [x] **S3** Entrepôts et sièges écartés, enseigne préférée au nom juridique
  - Fait. Mesuré sur les corpus Places.
- [ ] **S4** Horaires des établissements (couverture d'origine 10 %)
  - Ouvert. Affichés quand la source les donne. Reste : Couverture encore faible, sources à trouver.
- [ ] **S5** 90 % de bons résultats en tête
  - Ouvert. Corpus gelé : 407 sur 534 en tête, 510 dans les cinq premiers. Reste : Objectif non atteint.
- [x] **S6** Écart entre les moteurs Python et C++
  - Fait. Venait du banc, corrigé.
- [ ] **S7** Faute dans un nom de commune
  - Ouvert. C++ 83 %, Python 95 %. Reste : Écart non soldé.
- [ ] **S8** Première suggestion sous 100 ms, premier bon résultat sous 300 ms, stable sous 700 ms
  - Ouvert. Mesures sur PC au-dessus des objectifs. Reste : À mesurer sur le S26.
- [x] **S9** Recherches dépassées annulées sans effacer les bons résultats
  - Fait. Vu sur émulateur.
- [ ] **S10** Rien ne bouge sous le doigt
  - Corrigé, à voir. Correctifs 0022 à 0024, 0022 vu OK et 0023 en partie KO. Reste : 0024 vu OK, dernier réglage (0025) à rejouer sur émulateur.
- [ ] **S11** La ligne touchée ouvre le bon lieu
  - Corrigé, à voir. Codé et testé. Reste : Pas relevé seul dans les essais du 25/12.
- [x] **S12** Magasins de même nom distingués
  - Fait. Règles de fusion testées sur corpus.
- [ ] **S13** Arrivée à la bonne entrée (objectif 90 %)
  - Ouvert. Étude q3h et corpus 7, rien d'activé. Reste : Seuil de confiance non atteint, volontairement pas abaissé.
- [ ] **S14** Parkings, accès clients, bornes souterraines, barrières
  - Ouvert. Étude seulement. Reste : Après la 6.1.
- [ ] **S15** Accès appris grâce aux trajets des volontaires
  - Ouvert. Demandé comme étude, rien de collecté. Reste : Après la 6.1.
- [x] **S16** Données OpenStreetMap séparées, AllThePlaces exclu de la version commerciale
  - Fait. `docs/volt/LEGAL_ALPHA6.md`.

### 22/12 midi : contre-expertise avant installation

- [x] **M1** Statut d'accès de chaque borne (vérifié, trop loin, inaccessible, sans réponse)
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/StationAccess.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingStation.kt`.
- [x] **M2** « Accès à confirmer » affiché quand ce n'est pas vérifié
  - Fait. Vu sur émulateur.
- [ ] **M3** Chiffres publiés pour Lille, A1, A16, Paris et les longs trajets
  - Ouvert. En partie. Reste : À compléter sur PC.
- [ ] **M4** Téléchargement privé : coupure, reprise, redémarrage, espace insuffisant
  - Ouvert. Coupure, reprise, redémarrage et disque presque plein vus sur émulateur. Reste : Identifiants refusés jamais essayés.
- [ ] **M5** Retour à une version précédente des cartes
  - Ouvert. Refus des versions anciennes et retour contrôlé codés. Reste : Jamais joué de bout en bout.
- [x] **M6** Catalogue signé, manifeste et cartes liés
  - Fait. Contrôles testés, serveur en service.
- [x] **M7** Pas de clé privée dans Git
  - Fait. Vérifié dans le dépôt.
- [x] **M8** Identifiants chiffrés sur le téléphone
  - Fait. Android Keystore, `SecretBox.kt`.
- [ ] **M9** Trajets France-Belgique dans les deux sens
  - Ouvert. Cartes préparées au banc. Reste : Rien publié, hors de la 6.1 française.
- [ ] **M10** Décomposition du cas Kona avec 13 minutes de plus
  - Ouvert. Accès des bornes corrigé, un arrêt au lieu de deux sur émulateur. Reste : Longs trajets à rejouer.
- [ ] **M11** Alternative gardée si elle évite un péage, Paris ou une recharge
  - Ouvert. Codée en partie. Reste : Le choix détaillé de la section 2 n'est pas branché.
- [ ] **M12** Trois décisions séparées : S26, route, proches
  - Ouvert. S26 proposé. Reste : Route et proches attendent les essais.

### 22/12 soir : revue indépendante de l'Alpha 6

- [x] **N1** Contrôle automatique sur la branche commune
  - Fait. `.github/workflows/volt-android.yaml`.
- [x] **N2** 500 premiers et derniers mètres vraiment masqués
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TraceGuard.kt`, filtre serveur testé.
- [x] **N3** Une rupture de carburant est publiée et prise en compte
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPrices.kt`, collecteur horaire en service.
- [x] **N4** Le détour et le réservoir plein comptent dans le plan de carburant
  - Fait. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelPlanner.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`.
- [ ] **N5** Jamais un carburant incompatible, même en urgence
  - Ouvert. Liste par motorisation dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`. Reste : SP98 vers SP95 et E85 vers essence à valider avec Guillaume.
- [ ] **N6** Mesure du niveau réellement affiché, pas seulement du calcul
  - Corrigé, à voir. Codé. Reste : Pas encore de trajet réel avec la 6.1.
- [ ] **N7** Pic d'optimisme en cours de trajet
  - Ouvert. Rejeu privé : pire écart ramené de 4,4 à 2,8 points. Reste : Nouveaux trajets avec la 6.1.
- [ ] **N8** Recharge en route proposée sans harceler
  - Corrigé, à voir. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/EnRouteCharge.kt`. Reste : À jouer avec un refus puis une aggravation.
- [ ] **N9** Retour après une visite avec recharge
  - Ouvert. Codé, retour approché. Reste : Cas à jouer sur émulateur.
- [x] **N10** Journal OBD2 limité en taille
  - Fait. 50 Mo au plus.
- [ ] **N11** Reconnexion après trois coupures de contact
  - Ouvert. Testé en simulation. Reste : Vrai boîtier.
- [ ] **N12** Dictée Android Auto : répéter la même recherche après un échec
  - Ouvert. Réécrite. Reste : DHU puis voiture.
- [ ] **N13** Hybride rechargeable dans la planification
  - Ouvert. Calcul prêt. Reste : Pas vu sur émulateur, absent du choix « Autre ».
- [ ] **N14** Économie annoncée avec « péage non compris »
  - Corrigé, à voir. `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelText.kt`. Reste : Pas relevé sur émulateur.
- [ ] **N15** Images par seconde, chauffe, pauses
  - Ouvert. Outil prêt. Reste : Jamais mesurées sur téléphone.
- [x] **N16** Recherche en ligne éteinte par défaut
  - Fait. `android/app/src/main/java/fr/hexoria/volt/app/search/VoltOnlineSearch.kt`.
- [ ] **N17** Pause-repas, enseigne de restauration, trafic prédit selon l'heure
  - Ouvert. Non demandés pour la 6.1. Reste : Feuille de route.
- [ ] **N18** CarPlay et iPhone
  - Ouvert. Travail séparé (PR 88). Reste : Hors de la 6.1 Android.

### 23/12 : essai sur le S26

- [ ] **F1** Itinéraire entier visible entre les panneaux
  - Corrigé, à voir. Vu sur émulateur, portrait et paysage. Reste : Essai de Guillaume sur le S26.
- [ ] **F2** Fenêtre de reprise compacte, « Nouveau trajet » confirmé
  - Corrigé, à voir. Vu sur émulateur. Reste : Essai de Guillaume sur le S26.
- [ ] **F3** Préparation compacte, détails à la demande
  - Corrigé, à voir. Vu sur émulateur. Reste : Essai de Guillaume sur le S26.

### 23/12 au 24/12 : points absents du registre

- [ ] **C1** Une seule carte étrangère ne compte plus comme couverture au premier lancement
  - Corrigé, à voir. Codé et testé. Reste : Pas joué avec une carte étrangère.
- [ ] **C2** Reprise après une erreur partielle de téléchargement
  - Corrigé, à voir. Codé et testé. Reste : À jouer sur émulateur.
- [x] **C3** Pause de deux régions conservée
  - Fait. Vu sur émulateur.
- [ ] **C4** Confirmation d'effacement liée à la bonne installation
  - Corrigé, à voir. Tests du serveur. Reste : Répétition complète avec le compte pilote.
- [ ] **C5** Accès de test historique à remplacer
  - Attend Guillaume. Remplacement prêt. Reste : Accord de Guillaume attendu.
- [ ] **C6** Test du compte pilote en 9 étapes
  - Ouvert. Procédure écrite (`docs/volt/TESTERS.md`). Reste : À jouer avant d'inviter.
- [ ] **C7** Comparaison de la recherche avant et après par catégorie
  - Ouvert. Corpus identiques, « wc » passe de 1er à 2e. Reste : Accepté, à surveiller.

### Registre du 21/12 au 24/12, 52 points

#### A. Reprise, départ et échec de route

- [x] **A1** A peut démarrer B, y compris par variante, options ou étapes
  - Sans objet. Le départ automatique n'existe plus : seul « Démarrer » lance le guidage.
- [x] **A2** Points natifs de B sauvegardés avec la fiche de A
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [ ] **A3** Véhicule supprimé pendant la reprise
  - Corrigé, à voir. Codé et testé. Reste : Pas joué sur émulateur.
- [x] **A4** Départ différé vers une route irréalisable
  - Sans objet. Le départ automatique n'existe plus : seul « Démarrer » lance le guidage.
- [x] **A5** Premier échec natif qui bloque la reprise
  - Fait. Vu sur émulateur.
- [x] **A6** Erreur et réparation concurrentes, un seul message
  - Fait. Trois essais de borne refusée sur émulateur.
- [x] **A7** Résultat tardif de A appliqué à B
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [x] **A8** Dialogue d'échec perdu pendant une rotation
  - Fait. Vu sur émulateur.
- [x] **A9** Restauration : deux chemins différents, double arrêt forcé pendant l'attente GPS
  - Fait. Vu sur émulateur.
- [ ] **A10** Position ancienne effaçant le trajet ; départ manuel sans GPS ; rotation pendant le calcul ; progression comptée plusieurs fois
  - Corrigé, à voir. Codé et testé. Reste : À jouer sur émulateur.
- [x] **A11** Recalcul natif d'une route déjà suivie
  - Fait. Garde-fou interne prouvé par des tests automatiques.

#### B. Recharge et énergie

- [x] **A12** Voiture immobile en charge enregistrée comme roulant
  - Fait. Vu sur émulateur.
- [x] **A13** Réessayer qui réarme le départ pendant une charge (P0-C)
  - Sans objet. Le départ automatique n'existe plus : seul « Démarrer » lance le guidage.
- [x] **A14** Écriture interrompue à la clôture
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [x] **A15** Confirmation tardive du niveau, double enregistrement
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [x] **A16** Changement de voiture pendant la recharge
  - Fait. Vu sur émulateur.
- [ ] **A17** Départ sans vitesse GPS, feu rouge après la borne
  - Corrigé, à voir. Codé et testé. Reste : À voir en voiture.
- [x] **A18** Même % d'arrivée en préparation et en guidage
  - Fait. Vu sur émulateur.
- [ ] **A19** Estimation cohérente avec l'OBD2
  - Ouvert. Codé. Reste : Il faut la voiture et le boîtier.

#### C. Cartes, téléchargement et hors ligne

- [x] **A20** Cartes et recherche en une action, progression par région
  - Fait. Vu sur émulateur.
- [x] **A21** Pause contournée au redémarrage
  - Fait. Vu sur émulateur.
- [ ] **A22** Couverture mixte devenue « prête » (Somme et Oise)
  - Corrigé, à voir. Codé et testé. Reste : Somme et Oise ensemble à jouer.
- [ ] **A23** Raccourci de reprise caché si la recherche est bloquée
  - Corrigé, à voir. Codé et testé. Reste : À jouer sur émulateur.
- [x] **A24** Carte impossible à écrire, bloquée sans message
  - Fait. Vu sur émulateur.
- [x] **A25** Hors ligne complet après redémarrage à froid
  - Fait. Vu sur émulateur.
- [ ] **A26** Carte étrangère ou belge après migration depuis l'Alpha 5
  - Ouvert. Mise à niveau Alpha 5 vers 6.1 vue sur émulateur. Reste : Le cas d'une carte belge n'a pas été vu.
- [ ] **A27** Recherche détaillée France entière
  - Attend Guillaume. Adresses de 94 départements et lieux détaillés de 36 départements en service. Reste : Dernier lot vérifié mais non publié : accord de Guillaume attendu.
- [x] **A28** Contrôle des frontières qui accepte leur absence
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [x] **A29** Réutilisation des cartes identiques (BLAKE3)
  - Fait. Garde-fou interne prouvé par des tests automatiques.

#### D. Recherche et bornes

- [x] **A30** « hopital » avec et sans packs
  - Fait. Vu sur émulateur.
- [x] **A31** « hopital abb »
  - Fait. Vu sur émulateur.
- [x] **A32** Seuil des 5 parkings nommés, « parking amiens »
  - Fait. Vu sur émulateur au centre d'Amiens.
- [x] **A33** Libellés en français dans l'app en anglais, et l'inverse
  - Fait. Vu sur émulateur au centre d'Amiens.
- [ ] **A34** Stabilité pendant la frappe, pas de ligne qui bouge sous le doigt
  - Corrigé, à voir. 0022 vu OK, 0023 en partie KO sur émulateur. Reste : 0024 vu OK, dernier réglage (0025) à rejouer.
- [x] **A35** Latence de la recherche
  - Fait. « parking amiens » : 7,2 s ramenées à 2,2 s sur émulateur. À savoir : Temps réel à mesurer sur le S26.
- [x] **A36** Bornes proches : un instantané, un tri, « Voir tout » identique
  - Fait. Vu sur émulateur.
- [ ] **A37** Bornes : position imprécise ou ancienne, puissance aberrante, nombre réel de choix
  - Corrigé, à voir. Codé et testé. Reste : Non vérifiable sur émulateur.

#### E. Testeurs, confidentialité et Play

- [x] **A38** Effacement incomplet après transfert ou renouvellement
  - Fait. Vérifié contre le vrai serveur.
- [x] **A39** Un code personnel relie deux installations
  - Fait. Vérifié contre le vrai serveur.
- [ ] **A40** Réinscription après perte d'accès, rappel de l'ancienne demande
  - Corrigé, à voir. Codé et testé. Reste : À jouer avec le compte pilote.
- [ ] **A41** Alerte NAS silencieuse
  - Attend Guillaume. Installée, e-mail d'essai envoyé. Reste : Réception à confirmer par Guillaume.
- [x] **A42** play_bundle compare à 0
  - Fait. Garde-fou interne prouvé par des tests automatiques.
- [x] **A43** Inscription par lien, code prérempli, partages éteints
  - Fait. Vérifié contre le vrai serveur.
- [x] **A44** Pages de confidentialité alignées sur ce qui est servi
  - Fait. Pages en ligne relues.
- [ ] **A45** Capture réseau avec et sans consentement
  - Ouvert. Procédure prête. Reste : Capture à faire avec et sans accord.
- [ ] **A46** App Links : domaine associé au certificat de signature Play
  - Ouvert. Domaine prêt. Reste : Il faut l'empreinte donnée par Google après le premier dépôt.
- [x] **A47** Sauvegarde Android : contenu réel de settings.ini
  - Fait. Vu sur émulateur.
- [ ] **A48** Fiche de livraison Play, notes testeurs, plan de retrait
  - Ouvert. Modèle prêt. Reste : À remplir sur la version finale.

#### F. Interface et Android Auto

- [x] **A49** Écrans 6.1 : premier lancement, guidage, paysage, 200 %, jour et nuit
  - Fait. Vu sur émulateur.
- [x] **A50** Geste avant le premier tracé ignoré
  - Fait. Vu sur émulateur.
- [x] **A51** Petit écran : repli sans boutons
  - Fait. Vu sur émulateur.
- [ ] **A52** Android Auto : dictée, boutons, perte GPS, reprise au DHU
  - Ouvert. Codé. Reste : Jamais vu : DHU puis voiture.

# Ce qui dépend de Guillaume

- Essayer la version candidate sur le S26, puis en voiture avec le boîtier OBD2, puis avec Android Auto.
- Donner son accord pour publier le dernier lot de recherche détaillée et, plus tard, les cartes régénérées avec les radars.
- Signer et déposer la première version sur Google Play. L'empreinte donnée par Google débloque les liens d'invitation.
- Dire si le pseudo doit être obligatoire, et choisir la phrase de l'écran de démarrage.
- Confirmer la réception de l'e-mail d'alerte de la sauvegarde.
- Accepter le remplacement de l'ancien accès de test et la recréation de deux conteneurs avec une limite de journaux.
- Confirmer dans les pages légales l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation.
- Accepter la mise en ligne des fiches essence, diesel et hybrides du site.
