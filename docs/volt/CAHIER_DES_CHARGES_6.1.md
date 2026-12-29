# VoltNav : cahier des charges unique, Alpha 6 et 6.1

Dernière mise à jour : 25/12/2026, version candidate `8915b7a9` (branche `claude/voltnav-61-candidate`). Vue par chantier, défauts restants et reports : [CONVERGENCE_6.1.md](CONVERGENCE_6.1.md). Essai regroupé : [ESSAI_PHYSIQUE_6.1.md](ESSAI_PHYSIQUE_6.1.md).

**Rien de la 6.1 n'a encore été vu sur un vrai téléphone, en voiture ou dans Android Auto.**

> La suite est dans [CAHIER_DES_CHARGES_6.2.md](CAHIER_DES_CHARGES_6.2.md) (29/12/2026). Les états ci-dessous sont ceux de la 6.1, pas ceux de la 6.2.

## Comment lire cette liste

« État » donne l'étape la plus avancée qui est prouvée, et une seule :

| État | Ce que cela veut dire |
| --- | --- |
| Non commencé | Rien n'est fait. |
| En développement | Il manque du code ou une partie de la demande, un fil y travaille ou va y travailler. |
| Codé mais non intégré | Le code existe, mais l'application de la version candidate ne s'en sert pas. |
| Intégré | Dans la branche candidate, pas encore compilé. |
| Compilé | Dans une application compilée. Rien ne prouve encore que cela marche. |
| Testé automatiquement | Un test automatique ou un banc de mesure couvre la règle ou le calcul. L'écran n'a pas été vu. |
| Validé sur émulateur | Vu fonctionner dans l'application, sur émulateur. |
| Validé sur téléphone | Vu sur un vrai téléphone avec la 6.1. |
| Validé en voiture | Vu en roulant avec la 6.1. |
| Bloqué | Dépend de quelque chose que nous ne maîtrisons pas : un compte, un service, une donnée, un essai physique. |
| Reporté | Pas dans la 6.1, avec la raison. |

Deux états en plus, pour ce qui n'est pas dans l'application : **En service** (serveur ou site en ligne) et **Document livré** (étude ou dossier écrit).

- Une modification fusionnée n'est pas une preuve : elle donne « Intégré » ou « Compilé », pas plus.
- « Testé automatiquement » veut dire qu'au moins un test ou un banc touche le code cité. Ce n'est pas la preuve que toute la demande est couverte.
- « Suite » donne la prochaine étape. « Nature » signale une demande redondante, exploratoire ou prévue pour plus tard. Rien n'est retiré de la liste.
- « Modules » relie la demande au code et à ses tests : les identifiants sont ceux de `tools/volt/modules.json`. Un acquis le reste d'une version à l'autre ; `tools/volt/cahier.py --review COMMIT` donne ceux à revoir parce que leur module a changé, et ceux dont les tests suffisent.
- La case reste cochée quand la demande a été vue fonctionner (émulateur, service en ligne, Alpha 5 en voiture) ou quand le document demandé est livré. Le nombre de cases n'est pas un objectif.
- Les tableaux entre les marques « cahier » sont recalculés par `tools/volt/cahier.py`.

<!-- cahier:bilan -->

## Bilan

540 demandes, 285 cases cochées.

| État | Demandes |
| --- | --- |
| Non commencé | 1 |
| En développement | 20 |
| Codé mais non intégré | 3 |
| Intégré | 0 |
| Compilé | 43 |
| Testé automatiquement | 152 |
| Validé sur émulateur | 222 |
| Validé sur téléphone | 0 |
| Validé en voiture | 0 |
| Bloqué | 11 |
| Reporté | 2 |
| En service | 69 |
| Document livré | 17 |

| Suite | Demandes |
| --- | --- |
| développement | 19 |
| essai émulateur | 93 |
| essai téléphone | 224 |
| essai voiture | 78 |
| geste ou décision de Guillaume | 29 |
| dépendance externe | 11 |
| après la 6.1 | 2 |
| rien | 84 |

<!-- /cahier:bilan -->

# VoltNav — Cahier des charges Alpha 6 et 6.1 : texte de Guillaume, coché

Voici la synthèse de toutes les demandes que nous avons formulées pour VoltNav, en reprenant nos échanges, les retours de tes essais en voiture, les chantiers confiés à Claude et les différentes contre-expertises.

J'ai regroupé les demandes par chantier et supprimé les doublons. Certaines remontent à l'Alpha 5 et devaient être finalisées dans l'Alpha 6.

**Il s'agit de la liste des fonctionnalités et corrections attendues, et non de celles effectivement validées.** Je n'ai pas revérifié le dépôt GitHub dans cette réponse.

## 1. Moteur de navigation et calcul d'itinéraire

- [x] **1.1** Moderniser et optimiser l'algorithme de navigation hérité d'Organic Maps.
  - État : **Validé sur émulateur** (mesuré au banc). Preuve : Profils et zones dans `libs/routing/volt_weighting.cpp`, `libs/routing/volt_avoid.cpp` ; demi-tours corrigés ; 4 trajets de référence conformes au banc. À savoir : Le mode « Intelligent » reste expérimental, à comparer sur de vrais trajets. Suite : essai voiture. Modules : routing.
- [ ] **1.2** Réduire significativement le temps de calcul des itinéraires.
  - État : **Compilé**. Constat : L'app montre la première route tout de suite et ajoute les variantes ensuite. Au banc, première route en 1,3 à 5,2 s, comme avant ; toutes les variantes en 4 à 21 s. Plus long autour de Paris : première route en 7 s et toutes en 26 s sur Beauvais-Évry. Reste : La première route n'est pas plus rapide ; à mesurer sur le S26. Suite : essai téléphone. Modules : routing.
- [ ] **1.3** Accélérer le recalcul en cas de changement de route.
  - État : **Validé sur émulateur**. Preuve : Recalcul après sortie de route vu sur émulateur ; `libs/routing/routing_session.cpp`. À savoir : Après une sortie manquée, nouvel itinéraire 57 s (électrique) et 77 s (thermique) plus tard, sur un émulateur sans carte graphique (version livrée 30519988, émulateur, run 52222779569). Reste : Vitesse à mesurer sur téléphone. Suite : essai téléphone. Modules : routing.
- [ ] **1.4** Proposer des itinéraires plus naturels et cohérents.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Banc : pas de demi-tour inutile sur les 4 trajets de référence. Reste : Juger sur route. Suite : essai voiture. Modules : routing.
- [ ] **1.5** Privilégier les axes routiers principaux.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : `libs/routing/volt_weighting.cpp`, profil « Intelligent » : 38 % de petites routes en moins au banc. Reste : Profil éteint par défaut, essai sur route nécessaire. Suite : essai voiture. Modules : routing.
- [ ] **1.6** Éviter les petites routes de campagne lorsqu'elles n'apportent pas de réel bénéfice.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : `libs/routing/volt_weighting.cpp`, profil « Intelligent » : 38 % de petites routes en moins au banc. Reste : Profil éteint par défaut, essai sur route nécessaire. Suite : essai voiture. Modules : routing.
- [ ] **1.7** Ne pas reproduire les défauts de routage de Waze.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Règles anti-détour écrites (`docs/volt/reviews/GLOBAL_REVIEW_PR11.md`). Reste : Aucune comparaison avec Waze sur route. Suite : essai voiture. Modules : routing.
- [x] **1.8** Respecter les restrictions de circulation et de changement de direction.
  - État : **Validé sur émulateur** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Moteur d'Organic Maps, 468 tests `routing_tests` ; navigation réelle avec l'Alpha 5. À savoir : Dépend des données OpenStreetMap ; gabarit du véhicule non pris en compte. Suite : essai téléphone. Modules : routing.
- [ ] **1.9** Mieux gérer les terre-pleins, intersections et ronds-points.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Demi-tours aux terre-pleins corrigés, tests C++. Reste : Pas revu en voiture depuis. Suite : essai voiture. Modules : routing.
- [ ] **1.10** Améliorer la précision des heures d'arrivée.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Durée du moteur, recharges comprises (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeEta.kt`). Reste : Précision jamais mesurée avec la 6.1 ; pas de trafic dans la durée. Suite : essai voiture. Modules : routing, navigation.
- [x] **1.11** Intégrer le dénivelé dans le calcul.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Altitudes des cartes lues dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/RouteCorridor.kt` et utilisées par `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt` ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Sert à l'énergie, pas au choix de la route. Suite : essai téléphone. Modules : routing.
- [x] **1.12** Intégrer les conditions météorologiques lorsque disponibles.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltWeather.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/Weather.kt` : vent, pluie, température, repli hors ligne ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Sert à l'énergie, pas au choix de la route. Suite : essai téléphone. Modules : routing, energy.
- [x] **1.13** Prendre en compte la consommation énergétique.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/EnergyEngine.kt` ; même niveau d'arrivée en préparation et en guidage (PR 182). À savoir : Le choix de la route la plus économe ne concerne que le profil économique. Suite : essai téléphone. Modules : routing, energy.
- [ ] **1.14** Améliorer les calculs sur les très longues distances.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Trajet de près de 400 km calculé au banc. Reste : Temps et mémoire non mesurés sur téléphone. Suite : essai téléphone. Modules : routing.
- [x] **1.15** Assurer la continuité des itinéraires entre départements et pays.
  - État : **Validé sur émulateur**. Preuve : Trajets entre départements vus sur émulateur ; Belgique et Luxembourg 61 cas sur 61 au banc. À savoir : Les cartes étrangères ne sont pas publiées. Suite : essai téléphone. Modules : routing, maps.
- [x] **1.16** Conserver un moteur de navigation entièrement fonctionnel hors connexion.
  - État : **Validé sur émulateur**. Preuve : Mode avion après arrêt forcé : recherche, itinéraire et recalcul. Suite : essai téléphone. Modules : routing.
- [ ] **1.17** Exploiter les données serveur pour enrichir la navigation lorsque Internet est disponible.
  - État : **Compilé**. Preuve : Trafic, prix des carburants, météo et cartes lus sur le serveur (`android/app/src/main/java/fr/hexoria/volt/app/data/VoltLiveData.kt`). Reste : Le trafic n'influence pas l'itinéraire. Suite : développement. Nature : exploratoire. Modules : routing, delivery.

## 2. Itinéraires alternatifs

- [x] **2.1** Proposer jusqu'à trois itinéraires réellement différents.
  - État : **Validé sur émulateur**. Preuve : Trois routes au plus, la première montrée tout de suite ; comparaison des trois vue sur émulateur, hybride rechargeable compris, et retrouvée après un calcul annulé (candidate c155733c) ; autre itinéraire choisi puis suivi sur 10 km, en thermique (version livrée 30519988, émulateur, run 52222779569). À savoir : Un trajet repris avec des bornes déjà en route n'a pas d'alternatives. Sur émulateur, les autres routes arrivent après environ une minute. Suite : essai téléphone. Modules : routing, trip.
- [x] **2.2** Proposer deux itinéraires sans péage lorsque cela est pertinent.
  - État : **Validé sur émulateur**. Preuve : Route sans péage proposée avec son écart de durée, vue sur émulateur (candidate 052d7cbb). Au banc sur ordinateur, 13 trajets avant et après, dont 10 calculables : alternatives sans péage sur 8 trajets au lieu de 3, première route inchangée. Suite : essai téléphone. Modules : routing, trip.
- [ ] **2.3** Proposer un itinéraire avec péage s'il présente un avantage.
  - État : **Testé automatiquement**. Preuve : Route à péage proposée quand elle vaut le coup (PR 202, `Volt_Choice_*`). Reste : À voir sur émulateur. Suite : essai émulateur. Modules : routing, trip.
- [ ] **2.4** Autoriser un itinéraire avec péage de durée équivalente si la route est plus confortable.
  - État : **Testé automatiquement**. Preuve : Même choix que 2.3 (PR 202). Reste : À voir sur émulateur. Suite : essai émulateur. Modules : routing, trip.
- [x] **2.5** Afficher la durée, la distance, la consommation et le pourcentage de batterie à l'arrivée pour chaque proposition.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripOption.kt`, `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltRouteSummary.kt` : durée, distance, énergie et batterie à l'arrivée. Suite : essai téléphone. Modules : routing, trip.
- [ ] **2.6** Comparer le coût énergétique et les éventuels péages.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/cost/RouteComparison.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/toll/TollPricer.kt`. Reste : Péages chiffrés sur les grilles 2026 des principales sociétés (`TOLLS.md`), « prix inconnu » pour les tarifs absents. Suite : essai émulateur. Modules : routing, trip, cost.
- [ ] **2.7** Proposer un itinéraire économique.
  - État : **Testé automatiquement**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltEconomyRoute.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/routing/EconomyChoice.kt`. Suite du travail et tests intégrés (PR 202). Reste : Essence, diesel et hybrides seulement ; jamais vu à l'écran. Suite : essai émulateur. Modules : routing, trip, energy.
- [x] **2.8** Proposer un itinéraire rapide.
  - État : **Validé sur émulateur** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Profil « Rapide », celui par défaut. Suite : essai téléphone. Modules : routing, trip.
- [x] **2.9** Étudier un itinéraire privilégiant les belles routes et le confort de conduite.
  - État : **Document livré**. Preuve : Étude écrite par le fil Maps (`docs/volt/reviews/ETUDE_BELLES_ROUTES.md`). Constat : Il faut un indice de paysage calculé à la fabrication des cartes ; le fil Maps conseille de ne pas le faire dans la 6.1. À savoir : Avis de Guillaume. Suite : geste ou décision de Guillaume. Nature : exploratoire. Modules : routing, trip.
- [x] **2.10** Permettre d'éviter Paris et les grandes agglomérations.
  - État : **Validé sur émulateur**. Preuve : « Éviter Paris » et « Éviter les grandes villes » vus sur émulateur (candidate 566bfe86). À savoir : Évitées si le détour reste raisonnable, jamais interdites : un trajet mesuré traverse encore Lille, la contourner prendrait 25 min de plus. Rayons estimés ; ignorés si le départ ou l'arrivée est dedans. Suite : essai téléphone. Modules : routing, trip, ui.
- [ ] **2.11** Permettre d'éviter les petites routes.
  - État : **Testé automatiquement**. Preuve : « Éviter les petites routes » dans les options de trajet (PR 202, `RoutingPlanOptionsTest`). Reste : À voir sur émulateur. Suite : essai émulateur. Nature : redondante avec 1.6. Modules : routing, trip, ui.
- [ ] **2.12** Ne pas afficher plusieurs alternatives quasiment identiques.
  - État : **Testé automatiquement**. Preuve : Une variante qui partage plus de 75 % d'une autre est écartée par le moteur (PR 202). Reste : À voir sur émulateur. Suite : essai émulateur. Modules : routing, trip.
- [ ] **2.13** Revoir entièrement l'interface de sélection des itinéraires.
  - État : **Testé automatiquement**. Preuve : Raison de chaque itinéraire, routes empruntées et péage écrits sur la carte (PR 197), tests automatiques. Suite du travail et tests intégrés (PR 202). Reste : À voir dans l'application. Suite : essai émulateur. Modules : routing, trip.

## 3. Trafic et conditions de circulation

- [ ] **3.1** Intégrer les données de trafic disponibles.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/traffic/TrafficCenter.kt` ; événements affichés. Reste : Aucune vitesse de circulation dans la source ; éteint par défaut. Suite : dépendance externe. Modules : routing.
- [ ] **3.2** Exploiter les données publiques de Bison Futé.
  - État : **En service**. Preuve : Relais `tools/volt/traffic/relay` ; `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/NationalTraffic.kt`. Reste : Affichage pas encore vu dans l'application. Couverture limitée aux flux reçus. Suite : essai émulateur. Modules : routing.
- [x] **3.3** Utiliser le VPS comme relais et cache des données.
  - État : **En service**. Preuve : Relais en service depuis le 22/12, contrôlé le 23/12. À savoir : État non recontrôlé le 25/12. Suite : rien. Modules : delivery.
- [ ] **3.4** Prendre en compte les routes fermées.
  - État : **Testé automatiquement**. Preuve : Une route fermée de façon certaine, récente et bien située est contournée (PR 213, `docs/volt/traffic/CLOSURES.md`) ; sans fermeture, itinéraires identiques au banc. À savoir : Les cols fermés, signalés par un point, restent affichés seulement. Reste : Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur. Suite : développement. Modules : routing.
- [ ] **3.5** Prendre en compte les travaux.
  - État : **Testé automatiquement**. Preuve : Travaux affichés ; ceux qui ferment la route sont contournés comme en 3.4 (PR 213). Reste : Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur. Suite : développement. Modules : routing.
- [ ] **3.6** Prendre en compte les incidents et perturbations.
  - État : **Testé automatiquement**. Preuve : Incidents affichés et dits (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/RoadEventsAhead.kt`) ; ceux qui ferment la route sont contournés comme en 3.4 (PR 213). Reste : Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur. Suite : développement. Modules : routing.
- [ ] **3.7** Adapter les itinéraires en fonction des conditions réelles.
  - État : **En développement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficRoutingGate.kt` prépare le lien, éteint. Reste : Aucune source libre de vitesses de circulation. Suite : dépendance externe. Modules : routing, trip.
- [x] **3.8** Étudier la prévision du trafic selon l'heure de passage.
  - État : **Document livré**. Preuve : Étude « Predictive Traffic » dans `docs/volt/ROADMAP.md`. À savoir : Étude seulement : aucun historique, aucun code actif. Suite : rien. Nature : exploratoire. Modules : routing.
- [ ] **3.9** Ne pas proposer un détour inutile pour un gain insignifiant.
  - État : **En développement**. Constat : Règles écrites : gain d'au moins 5 min et 10 %. Reste : Sans effet tant que le trafic n'agit pas sur la route. Suite : dépendance externe. Modules : routing.
- [ ] **3.10** Gérer correctement l'indisponibilité des données de trafic.
  - État : **Testé automatiquement**. Preuve : « Pas de données » distinct de « pas de trafic » (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/TrafficCache.kt`), la navigation n'en dépend pas. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Panne réelle du serveur non essayée. Suite : essai émulateur. Modules : routing.
- [ ] **3.11** Afficher les informations de circulation sur la carte.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/traffic/RoadEventMark.kt`, quatre états dessinés. Reste : Rendu sur ordinateur seulement ; pas de couleur de circulation sur les routes. Suite : essai émulateur. Modules : routing, map.

## 4. Véhicules électriques et consommation

- [x] **4.1** Améliorer le moteur de calcul énergétique.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt` ; 96 plans de recharge de référence identiques à l'Alpha 5. Suite : essai téléphone. Modules : energy.
- [ ] **4.2** Fiabiliser le pourcentage de batterie estimé à l'arrivée.
  - État : **Validé sur émulateur** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Alpha 5 : 40,8 % réels pour 40,9 % prévus sur un trajet ; Alpha 6 rejouée sur 5 trajets enregistrés. Reste : Un seul bon résultat ne prouve pas la fiabilité : refaire en voiture avec la 6.1. Suite : essai voiture. Modules : energy.
- [ ] **4.3** Corriger les estimations de consommation incohérentes.
  - État : **Validé sur émulateur**. Preuve : PR 158, 173, 178, 182, 183. Reste : À confirmer en voiture. Suite : essai voiture. Modules : energy.
- [x] **4.4** Prendre en compte la capacité utile réelle de la batterie.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryCapacity.kt` : une seule capacité partout. Suite : essai téléphone. Modules : energy, vehicle.
- [ ] **4.5** Prendre en compte la dégradation de la batterie (SOH).
  - État : **Testé automatiquement**. Preuve : SoH appliqué une seule fois (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/BatteryCapacity.kt`), calcul vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : energy, vehicle.
- [ ] **4.6** Prendre en compte la température de la batterie lorsque disponible.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/EnergyEnvironment.kt` utilise la valeur lue, sinon une estimation. Reste : Effet non vérifié en voiture. Suite : essai voiture. Modules : energy, obd.
- [x] **4.7** Prendre en compte la température extérieure.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/OutsideTemperature.kt` : capteur, météo, puis saison ; la source est dite ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. Suite : essai téléphone. Modules : energy.
- [ ] **4.8** Prendre en compte le chauffage et la climatisation.
  - État : **Testé automatiquement**. Preuve : Chauffage compté (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/VehicleEnergyParams.kt`). Reste : Ordres de grandeur, sans réglage du conducteur ; à caler sur route. Suite : essai voiture. Modules : energy.
- [ ] **4.9** Prendre en compte la vitesse réelle et les limitations.
  - État : **Testé automatiquement**. Preuve : Vitesses du trajet par tronçon, corrigées en route (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/InTripEnergy.kt`). Reste : À vérifier en voiture. Suite : essai voiture. Modules : energy.
- [x] **4.10** Prendre en compte le dénivelé.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/RouteCorridor.kt` ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Un relief connu en partie est annoncé comme partiel (PR 196). Suite : essai téléphone. Nature : redondante avec 1.11. Modules : energy.
- [x] **4.11** Prendre en compte la récupération d'énergie.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Récupération dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/PhysicsEnergyModel.kt`, tests physiques ; utilisé dans le calcul sur les trajets réels de l'Alpha 5. À savoir : Rendement à caler sur route. Suite : essai téléphone. Modules : energy.
- [ ] **4.12** Adapter les estimations à la consommation réellement observée.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/InTripEnergy.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/EnergyCalibration.kt`. Reste : Rejeu sur ordinateur seulement. Suite : essai émulateur. Modules : energy, navigation.
- [ ] **4.13** Développer un apprentissage progressif du véhicule.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/ConsumptionLearner.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/GaugeBehaviour.kt`. Reste : Effet à observer sur plusieurs vrais trajets. Suite : essai voiture. Modules : energy, vehicle.
- [ ] **4.14** Lisser le pourcentage estimé à l'arrivée pour éviter les variations brutales.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/SteadyArrival.kt` ; pire écart en route 4,4 → 2,8 points au rejeu. Reste : À voir en voiture. Suite : essai voiture. Modules : energy, navigation.
- [ ] **4.15** Recalculer intelligemment l'autonomie pendant le trajet.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/TripEnergyMonitor.kt`. Reste : À voir en voiture. Suite : essai voiture. Modules : energy, navigation.
- [x] **4.16** Détecter les situations dans lesquelles la destination ne sera plus atteignable.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/EnRouteCharge.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripPreparation.kt` : alerte et nouvelle étape vues avec un niveau trop bas. Suite : essai téléphone. Modules : energy, charge, navigation.
- [ ] **4.17** Corriger les anomalies observées sur ta e-208.
  - État : **Compilé**. Constat : Défauts connus corrigés dans le code. Reste : Preuve en voiture attendue. Suite : essai voiture. Modules : energy.

## 5. Fonctionnement sans OBD2

- [x] **5.1** Rendre VoltNav utilisable sans aucun adaptateur OBD2.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ManualVehicleDataProvider.kt` ; tous les parcours émulateur sans boîtier. Suite : essai téléphone. Modules : vehicle, energy.
- [x] **5.2** Permettre de renseigner manuellement le pourcentage de batterie au départ.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltBatteryPicker.kt`. Suite : essai téléphone. Modules : vehicle.
- [x] **5.3** Permettre de renseigner la consommation moyenne du véhicule.
  - État : **Validé sur émulateur**. Preuve : Fiche du véhicule (`android/app/src/main/java/fr/hexoria/volt/app/VoltBatteryForm.kt`). Suite : essai téléphone. Modules : vehicle.
- [x] **5.4** Permettre de renseigner la santé de la batterie.
  - État : **Validé sur émulateur**. Preuve : Fiche du véhicule (`android/app/src/main/java/fr/hexoria/volt/app/VoltBatteryForm.kt`). Suite : essai téléphone. Modules : vehicle.
- [x] **5.5** Permettre de renseigner la capacité utile réelle.
  - État : **Validé sur émulateur**. Preuve : Même fiche ; l'origine de la valeur est gardée (PR 158). Suite : essai téléphone. Modules : vehicle.
- [x] **5.6** Estimer automatiquement la consommation pendant le trajet.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/SocEstimator.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/RangeEstimator.kt`. À savoir : Justesse à mesurer en voiture. Suite : essai voiture. Modules : vehicle, energy.
- [x] **5.7** Permettre de corriger manuellement le niveau de batterie.
  - État : **Validé sur émulateur**. Preuve : Niveau modifiable depuis l'accueil et la recharge (PR 170). Suite : essai téléphone. Modules : vehicle.
- [x] **5.8** Conserver les paramètres du véhicule entre les trajets.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageFile.kt` ; gardés après la mise à niveau Alpha 5 → 6.1. Suite : essai téléphone. Modules : vehicle.
- [ ] **5.9** Permettre une transition propre entre fonctionnement manuel et OBD2.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/PriorityVehicleDataProvider.kt` ; essai avec boîtier simulé, coupure et retour. Reste : Passage réel à faire avec le Vgate. Suite : essai voiture. Modules : vehicle, obd.
- [x] **5.10** Ne pas bloquer les fonctionnalités principales en l'absence d'adaptateur.
  - État : **Validé sur émulateur**. Preuve : Recherche, trajet, recharge et guidage vus sans boîtier. Suite : essai téléphone. Modules : vehicle, obd.

## 6. Intégration OBD2

- [x] **6.1** Unifier l'architecture de communication OBD2.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdTransport.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleDataProvider.kt` : un seul chemin pour BLE, Bluetooth classique et simulateur. Suite : essai voiture. Modules : obd.
- [ ] **6.2** Améliorer la compatibilité avec les différents adaptateurs.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/BleSerialProfiles.kt`, `docs/volt/OBD2_COMPATIBILITY.md`. Reste : Un seul boîtier réellement essayé. Suite : essai voiture. Modules : obd.
- [ ] **6.3** Fiabiliser le Vgate iCar Pro.
  - État : **Compilé** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Lecture réelle avec l'Alpha 5. Reste : À refaire avec la 6.1 (`docs/volt/OBD2_RECONNECT_TEST_S26.md`). Suite : essai voiture. Modules : obd.
- [ ] **6.4** Corriger les problèmes de connexion Bluetooth.
  - État : **Testé automatiquement**. Preuve : 8 défauts corrigés, PR 73 (`docs/volt/reviews/OBD2_BLUETOOTH_AUDIT.md`). Tests ajoutés (PR 201). Reste : Jamais prouvé sur le S26. Suite : essai voiture. Modules : obd.
- [ ] **6.5** Permettre la reconnexion automatique.
  - État : **Testé automatiquement**. Preuve : Nouvel essai à 2, 5, 10, 20 puis 30 s (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleDataProvider.kt`). Reste : Jamais prouvé sur le S26. Suite : essai voiture. Modules : obd.
- [ ] **6.6** Éviter de devoir dissocier et réappairer l'adaptateur à chaque utilisation.
  - État : **Testé automatiquement**. Preuve : Une seule connexion gardée (`android/app/src/main/java/fr/hexoria/volt/app/BluetoothSppTransport.kt`). Tests ajoutés (PR 201). Reste : Jamais prouvé sur le S26. Suite : essai voiture. Modules : obd.
- [ ] **6.7** Gérer les pertes de connexion pendant un trajet.
  - État : **Validé sur émulateur**. Constat : Coupure puis retour vus avec le simulateur, réponse abîmée comprise. Reste : À faire avec le vrai boîtier. Suite : essai voiture. Modules : obd.
- [ ] **6.8** Gérer la mise en veille du véhicule.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdWatchdog.kt`. Tests de mise en veille et de réveil (PR 201). Reste : À voir en voiture. Suite : essai voiture. Modules : obd.
- [x] **6.9** Détecter les données invalides ou obsolètes.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdModel.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/LinkQuality.kt` ; réponses abîmées vues sur émulateur (PR 158). Suite : essai voiture. Modules : obd.
- [ ] **6.10** Récupérer le SOC réel.
  - État : **Compilé** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Lu sur la e-208 avec l'Alpha 5. Reste : À refaire avec la 6.1. Suite : essai voiture. Modules : obd.
- [ ] **6.11** Récupérer la température de batterie.
  - État : **Compilé** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Lu sur la e-208 avec l'Alpha 5. Reste : À refaire ; pas d'autre voiture. Suite : essai voiture. Modules : obd.
- [ ] **6.12** Récupérer le SOH lorsque le véhicule le permet.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/ObdVehicleProfile.kt`. Reste : Selon la voiture ; non prouvé sur la 6.1. Suite : essai voiture. Modules : obd.
- [ ] **6.13** Exploiter les données de consommation et de puissance.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/MeasuredEnergy.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/EnergyCheck.kt`. Reste : Contrôle sur 3 niveaux à faire en voiture. Suite : essai voiture. Modules : obd, energy.
- [ ] **6.14** Améliorer les profils OBD2 spécifiques aux véhicules.
  - État : **Testé automatiquement**. Preuve : e-208, Kona et OBD standard (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/StandardObd.kt`). Reste : Kona, essence et diesel : simulateur seulement. Suite : essai voiture. Modules : obd.
- [x] **6.15** Permettre l'export des diagnostics.
  - État : **Validé sur émulateur**. Preuve : Laboratoire et export (`android/app/src/main/java/fr/hexoria/volt/app/obd/ObdLabActivity.kt`), journal limité à 50 Mo. Suite : essai voiture. Modules : obd.
- [ ] **6.16** Intégrer les données techniques utiles à la télémétrie consentie.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/EnergyTripTelemetry.kt`, niveau « énergie » du consentement. Reste : Envoi depuis une vraie voiture non vu. Suite : essai voiture. Modules : obd, telemetry.

## 7. Planificateur de recharge électrique

- [x] **7.1** Planifier automatiquement les arrêts de recharge sur les longs trajets.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltAutoStops.kt`. Suite : essai téléphone. Modules : charge.
- [x] **7.2** Optimiser le nombre d'arrêts.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/StopPruning.kt`. Suite : essai téléphone. Modules : charge.
- [x] **7.3** Optimiser la durée totale du trajet, recharge comprise.
  - État : **Validé sur émulateur**. Preuve : Temps réel et pénalités séparés dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`. Suite : essai téléphone. Modules : charge.
- [x] **7.4** Prendre en compte la puissance réellement acceptée par le véhicule.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingCurve.kt`, puissance utile affichée. À savoir : Durées réelles à comparer. Suite : essai téléphone. Modules : charge, vehicle.
- [x] **7.5** Prendre en compte les courbes de recharge.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingCurve.kt`. À savoir : Durées réelles à comparer. Suite : essai téléphone. Modules : charge, vehicle.
- [x] **7.6** Prendre en compte les connecteurs compatibles.
  - État : **Validé sur émulateur**. Preuve : Filtre des prises dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/EVRoutePlanner.kt`. Suite : essai téléphone. Modules : charge.
- [ ] **7.7** Prendre en compte les tarifs des bornes lorsque disponibles.
  - État : **Compilé**. Preuve : Prix QualiCharge embarqués (`android/app/src/main/java/fr/hexoria/volt/app/VoltChargeTariffs.kt`). Reste : Couverture partielle ; prix absents dits « inconnus ». Suite : essai émulateur. Modules : charge, cost.
- [ ] **7.8** Permettre de privilégier certaines enseignes.
  - État : **Testé automatiquement**. Preuve : Réseaux préférés et évités (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`, `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltChargeChoiceDialog.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Une préférence, pas une interdiction. Suite : essai émulateur. Modules : charge.
- [ ] **7.9** Permettre de définir un prix maximal souhaité au kWh.
  - État : **Testé automatiquement**. Preuve : `maxEurPerKwh` dans la même fenêtre. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Une borne plus chère reste possible si le trajet l'exige. Suite : essai émulateur. Modules : charge, cost.
- [ ] **7.10** Ne pas faire un détour disproportionné pour économiser quelques centimes.
  - État : **Testé automatiquement**. Preuve : 30 s, 2 min ou 4 min acceptées par euro selon le réglage (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`), vérifié sur des plans de référence. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : charge, cost.
- [ ] **7.11** Comparer le coût réel du détour.
  - État : **Testé automatiquement**. Preuve : Détour compté en temps, en énergie et en euros dans le détail d'un arrêt (PR 196). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : charge, cost.
- [x] **7.12** Améliorer le calcul de l'accès routier aux bornes.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/StationAccess.kt`, `libs/routing/volt_access.cpp` ; Kona : 1 arrêt, 0 « à confirmer » (PR 178). Suite : essai téléphone. Modules : charge, routing.
- [ ] **7.13** Éviter les bornes situées de l'autre côté d'une autoroute sans accès direct.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Accès réel calculé par la route. Reste : Aller et retour à voir dans l'application (scénario 26). Suite : essai émulateur. Modules : charge, routing.
- [ ] **7.14** Prendre en compte les horaires et restrictions d'accès.
  - État : **Testé automatiquement**. Preuve : Bornes en accès réservé retirées ; borne déclarée fermée à l'heure du passage évitée ou signalée (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargerHours.kt`, PR 196). Reste : À voir dans l'application. Jours fériés inconnus des opérateurs. Suite : essai émulateur. Modules : charge.
- [ ] **7.15** Afficher les informations de disponibilité lorsque fiables.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeAvailability.kt` : jamais « libre » sans source fraîche. Reste : Aucune disponibilité en direct généralisée. Suite : dépendance externe. Nature : exploratoire. Modules : charge.
- [x] **7.16** Proposer des bornes alternatives.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltStopReplace.kt`. Suite : essai téléphone. Modules : charge.
- [x] **7.17** Recalculer les arrêts en cours de trajet.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeReplanner.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltChargeReplan.kt`. Rejoué sur émulateur, position simulée (PR 183). Suite : essai voiture. Modules : charge, navigation.
- [x] **7.18** Permettre de modifier ou supprimer un arrêt.
  - État : **Validé sur émulateur**. Preuve : Remplacer ou retirer, borne retirée non reproposée. Suite : essai téléphone. Modules : charge, trip.
- [ ] **7.19** Fiabiliser la reprise de navigation après une recharge.
  - État : **Validé sur émulateur**. Constat : Charge reprise après deux arrêts de l'app ; départ avec alerte. Reste : Dernières corrections (PR 183, 187) en cours de rejeu ; voiture à faire. Suite : essai voiture. Modules : charge, trip.
- [x] **7.20** Gérer la fermeture de l'application pendant une recharge.
  - État : **Validé sur émulateur**. Preuve : App tuée deux fois pendant la charge, reprise correcte (PR 133). Suite : essai téléphone. Modules : charge, trip.
- [ ] **7.21** Gérer le redémarrage du téléphone pendant une recharge.
  - État : **Testé automatiquement**. Preuve : État écrit sur le téléphone (`android/app/src/main/java/fr/hexoria/volt/app/VoltChargeStore.kt`). Reste : Redémarrage joué pendant un guidage, pas encore pendant une charge. Suite : essai émulateur. Modules : charge, trip.
- [x] **7.22** Ne pas relancer plusieurs fois la même procédure de reprise.
  - État : **Validé sur émulateur**. Preuve : Une seule reprise vue après deux arrêts forcés. Suite : essai téléphone. Modules : charge, trip.

## 8. Suggestions intelligentes pendant le trajet

- [x] **8.1** Détecter lorsqu'une recharge devient nécessaire.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/EnRouteCharge.kt` ; alerte vue au départ. À savoir : En roulant : à revoir. Suite : essai voiture. Modules : charge, navigation.
- [x] **8.2** Afficher un bandeau simple proposant une recharge avec les choix Oui/Non.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltQuestionCard.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ask/DriverQuestion.kt`. Rejoué sur émulateur, position simulée (PR 187). Suite : essai voiture. Modules : charge, navigation.
- [ ] **8.3** Ne pas interrompre inutilement la navigation.
  - État : **Compilé**. Preuve : Le guidage n'est pas quitté ; aucune saisie demandée en roulant (PR 187). Reste : À voir sur émulateur puis en voiture. Suite : essai voiture. Modules : charge, navigation.
- [ ] **8.4** Permettre de déclarer les lieux où l'utilisateur peut recharger.
  - État : **Testé automatiquement**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltUsualCharge.kt` : recharge à domicile ou au travail et sa puissance. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Pas relevé dans les essais émulateur. Suite : essai émulateur. Modules : charge, vehicle.
- [ ] **8.5** Identifier notamment le domicile, le travail et les lieux habituels.
  - État : **Testé automatiquement**. Preuve : Domicile, travail et tout lieu où le conducteur a dit pouvoir recharger (PR 196). Reste : À voir dans l'application. Suite : essai émulateur. Modules : charge, vehicle.
- [x] **8.6** Éviter de proposer une recharge intermédiaire inutile si la destination dispose d'une solution de recharge et reste atteignable.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/DestinationCharge.kt`. Rejoué sur émulateur, position simulée (PR 183). Suite : essai voiture. Modules : charge, navigation.
- [ ] **8.7** Respecter les marges de sécurité définies par l'utilisateur.
  - État : **Testé automatiquement**. Preuve : Réserve d'arrivée souple ou stricte (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/charge/ChargeChoice.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : charge, energy.

## 9. Véhicules thermiques

Tu avais explicitement demandé que ce chantier soit intégré dès l'Alpha 6, et non repoussé à une future version.

- [x] **9.1** Ajouter un véritable mode véhicule thermique.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. À savoir : Aucun vrai véhicule thermique essayé. Suite : essai téléphone. Modules : fuel, vehicle.
- [x] **9.2** Configurer le type de carburant.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelForm.kt`. Suite : essai téléphone. Modules : fuel, vehicle.
- [x] **9.3** Configurer la capacité du réservoir.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/FuelTank.kt`, niveau limité à la taille du réservoir. Suite : essai téléphone. Modules : fuel, vehicle.
- [ ] **9.4** Configurer la consommation moyenne.
  - État : **Testé automatiquement**. Preuve : Champ consommation du formulaire (`android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelForm.kt`). Reste : Pas relevé dans les essais. Suite : essai émulateur. Modules : fuel, vehicle.
- [ ] **9.5** Estimer le carburant consommé sur un trajet.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. Reste : Aucun trajet réel. Suite : essai voiture. Modules : fuel.
- [ ] **9.6** Estimer le coût du trajet.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/cost/TripCostEngine.kt`. Reste : Pas relevé dans les essais. Suite : essai émulateur. Modules : fuel, cost.
- [x] **9.7** Estimer l'autonomie restante.
  - État : **Validé sur émulateur**. Preuve : Risque de panne sèche dit, sans inventer de station. Niveau inconnu : la préparation le demande (PR 201). À savoir : Justesse à mesurer sur un vrai véhicule. Suite : essai téléphone. Modules : fuel.
- [ ] **9.8** Proposer des itinéraires économes en carburant.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltEconomyRoute.kt`. Reste : Jamais vu à l'écran. Suite : essai émulateur. Modules : fuel, routing.
- [ ] **9.9** Prendre en compte le dénivelé, la météo et la vitesse.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`. Reste : Calcul non confronté à un vrai trajet. Suite : essai voiture. Modules : fuel, energy.
- [ ] **9.10** Apprendre progressivement la consommation réelle.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/range/LearnedFuel.kt`. Reste : Aucun trajet réel. Suite : essai voiture. Modules : fuel, energy.
- [ ] **9.11** Exploiter les données OBD2 compatibles.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/obd/StandardObd.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelObd.kt`. Reste : Simulateur seulement. Suite : essai émulateur. Modules : fuel, obd.
- [x] **9.12** Intégrer les stations-service.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelStops.kt`, stations les plus proches. Suite : essai téléphone. Modules : fuel.
- [ ] **9.13** Intégrer les prix des carburants.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltFuelPrices.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPrices.kt` : fichier officiel servi par le VPS. Reste : Affichage pas encore vu. Affichage à confirmer sur téléphone. Suite : essai téléphone. Modules : fuel.
- [x] **9.14** Actualiser régulièrement les tarifs.
  - État : **En service**. Preuve : Collecte automatique chaque heure depuis le 23/12. Suite : rien. Modules : fuel, delivery.
- [ ] **9.15** Identifier correctement les enseignes.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelBrands.kt` : niveau de confiance par enseigne. Reste : Publication du fichier des enseignes non confirmée. Suite : essai émulateur. Modules : fuel.
- [ ] **9.16** Afficher les horaires lorsqu'ils sont connus.
  - État : **Testé automatiquement**. Preuve : Horaires lus et utilisés pour écarter une station fermée (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/FuelStops.kt`). Reste : Horaires annoncés écrits dans l’app (PR 191), pas encore vus sur émulateur. Suite : essai émulateur. Modules : fuel.
- [ ] **9.17** Ne jamais déclarer une station ouverte sans information suffisante.
  - État : **Testé automatiquement**. Preuve : Inconnu reste inconnu (`android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelText.kt`), jamais « ouvert » ; règle vérifiée par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : fuel.
- [x] **9.18** Proposer les stations les plus intéressantes selon le trajet.
  - État : **Validé sur émulateur**. Preuve : Station conseillée avec son vrai prix et l'âge de ce prix, la même à la préparation et en guidage (candidate c155733c). Suite : essai téléphone. Modules : fuel, trip.
- [x] **9.19** Calculer le coût réel du détour jusqu'à une station.
  - État : **Validé sur émulateur**. Preuve : Détour écrit avec la station conseillée (candidate c155733c) ; économie nette vérifiée par des tests (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`). Suite : essai téléphone. Modules : fuel, trip.
- [ ] **9.20** Permettre le fonctionnement hors connexion avec les dernières données disponibles.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/fuel/FuelPricesCache.kt`, âge du fichier dit. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Pas relevé en mode avion. Suite : essai émulateur. Modules : fuel.
- [ ] **9.21** Intégrer ces fonctionnalités dans Android Auto et, à terme, CarPlay.
  - État : **Testé automatiquement**. Preuve : Stations et niveau dans Android Auto (`android/libs/car/src/main/java/app/organicmaps/car/screens/CategoriesScreen.java`). Reste : Jamais vu dans Android Auto ; CarPlay plus tard. Suite : essai émulateur. Modules : fuel, auto.

## 10. Véhicules hybrides et hybrides rechargeables

- [ ] **10.1** Ajouter les profils hybrides.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt`. Reste : Pas relevé dans les essais. Suite : essai émulateur. Modules : fuel, vehicle.
- [ ] **10.2** Ajouter les profils hybrides rechargeables (PHEV).
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/VehicleCatalog.kt`. Reste : Ajoutés à la saisie manuelle « Un autre véhicule » (PR 191), pas encore vus sur émulateur. Suite : essai émulateur. Modules : fuel, vehicle.
- [ ] **10.3** Distinguer les consommations électriques et thermiques.
  - État : **Testé automatiquement**. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Aucun vrai véhicule. Suite : essai émulateur. Modules : fuel, energy, vehicle.
- [x] **10.4** Gérer simultanément le carburant et la batterie.
  - État : **Validé sur émulateur**. Preuve : Hybride rechargeable en guidage : batterie et carburant affichés ensemble, chacun avec son origine (candidate c155733c). Reste : La préparation ne dit pas encore que le niveau de batterie de départ est estimé. Suite : essai émulateur. Modules : fuel, energy, vehicle.
- [ ] **10.5** Estimer l'autonomie électrique.
  - État : **Testé automatiquement**. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : La saisie du carburant d'une hybride rechargeable, ajoutée par la PR 201, reste à voir sur émulateur. Capacité estimée d'après l'ADEME quand elle manque. Suite : essai émulateur. Modules : fuel, energy, vehicle.
- [ ] **10.6** Estimer l'autonomie totale.
  - État : **Testé automatiquement**. Preuve : Batterie d'abord, puis carburant (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/FuelModel.kt`), calcul vérifié par tests. Reste : La saisie du carburant d'une hybride rechargeable, ajoutée par la PR 201, reste à voir sur émulateur.  Suite : essai émulateur. Modules : fuel, energy, vehicle.
- [ ] **10.7** Adapter le calcul énergétique au type de motorisation.
  - État : **Testé automatiquement**. Preuve : Un calcul par motorisation (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/TripEnergyOutlook.kt`), vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : fuel, energy, vehicle.
- [ ] **10.8** Corriger les incohérences de calcul des profils PHEV.
  - État : **Compilé**. Preuve : PR 97 : la batterie n'est plus ignorée. Reste : Aucun trajet réel ou rejoué. Suite : essai voiture. Modules : fuel, energy, vehicle.
- [ ] **10.9** Proposer les stations-service et bornes pertinentes.
  - État : **Testé automatiquement**. Preuve : Bornes et stations selon la motorisation (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/nearest/NearestStops.kt`). Reste : Pas relevé pour un hybride rechargeable. Suite : essai émulateur. Modules : fuel, charge.
- [ ] **10.10** Adapter l'interface au type de véhicule sélectionné.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`, carburant ou batterie. Reste : Vu en essence, pas en hybride rechargeable. Suite : essai émulateur. Modules : ui, vehicle.

## 11. Gestion de plusieurs véhicules

- [x] **11.1** Permettre d'enregistrer plusieurs véhicules.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/Garage.kt`. Suite : essai téléphone. Modules : vehicle.
- [x] **11.2** Passer facilement d'un véhicule à un autre.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltVehicleSwitch.kt` ; question posée si une charge est en cours. Suite : essai téléphone. Modules : vehicle.
- [x] **11.3** Disposer de paramètres propres à chaque véhicule.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageFile.kt`. Suite : essai téléphone. Modules : vehicle.
- [ ] **11.4** Enregistrer les préférences énergétiques par véhicule.
  - État : **Testé automatiquement**. Constat : Préférences et tarifs par véhicule. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : vehicle.
- [ ] **11.5** Enregistrer les paramètres OBD2 par véhicule.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/GarageVehicle.kt` : boîtier et profil gardés par voiture. Reste : Changement réel de voiture non essayé. Suite : essai voiture. Modules : vehicle, obd.
- [ ] **11.6** Conserver les données d'apprentissage séparément.
  - État : **Testé automatiquement**. Constat : Apprentissage rangé par véhicule, isolement vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : vehicle, energy.
- [x] **11.7** Simplifier l'ajout d'un véhicule.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltVehiclePicker.kt`, recherche en un champ. Suite : essai téléphone. Modules : vehicle.
- [x] **11.8** Proposer une sélection par marque, modèle, année et motorisation.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/garage/VehicleCatalog.kt` : 3 819 voitures. À savoir : Thermiques retirées de la vente entre 2016 et 2025 absentes. Une lettre changée par le clavier (« Kong » pour « Kona ») donnait « aucun véhicule » ; corrigé avec un test, à rejouer. Suite : essai téléphone. Modules : vehicle.
- [x] **11.9** Étudier l'identification du véhicule par immatriculation.
  - État : **Document livré**. Preuve : `docs/volt/PLATE_LOOKUP.md` : aucune source libre, offres payantes. À savoir : Étude faite, non retenu pour la 6.1. Suite : rien. Nature : exploratoire. Modules : vehicle.
- [x] **11.10** Éviter de demander à l'utilisateur des caractéristiques techniques qu'il ne connaît pas.
  - État : **Validé sur émulateur**. Preuve : Valeurs du catalogue par défaut, chacune corrigeable, avec son origine. Suite : essai téléphone. Modules : vehicle.

## 12. Recherche d'adresses et de destinations

C'était l'un des plus gros chantiers, notamment à cause de la lenteur et du mélange des résultats en ligne et hors ligne.

- [ ] **12.1** Accélérer fortement la recherche.
  - État : **Validé sur émulateur**. Constat : « parking amiens » : 7,2 → environ 2,2 s, premiers résultats en 0,5 s. À froid, première recherche en 10,2 s au lieu de 13,8 s, dont environ 6 s de lecture des cartes ; la rue cherchée est désormais trouvée (candidate c155733c). Reste : Objectif de 300 ms non atteint ; aucune mesure sur téléphone. Suite : essai téléphone. Modules : search.
- [x] **12.2** Améliorer la recherche hors connexion.
  - État : **Validé sur émulateur**. Preuve : Packs de lieux et d'adresses, `android/app/src/main/java/fr/hexoria/volt/app/places/VoltPlacesStore.kt` ; banc : 293 bons premiers résultats sur 360. Suite : essai téléphone. Modules : search.
- [ ] **12.3** Améliorer la recherche en ligne.
  - État : **En développement**. Preuve : Codée et coupée (`android/app/src/main/java/fr/hexoria/volt/app/search/VoltOnlineSearch.kt`, `docs/volt/ONLINE_SEARCH.md`). Constat : Service autorisé par Guillaume le 27/12, sans historique des recherches ni position précise inutile. Reste : Service à déployer, réglage de confidentialité, puis comparaison des recherches locale, distante et réunie. Suite : développement. Modules : search.
- [ ] **12.4** Mettre en place une véritable recherche hybride.
  - État : **En développement**. Constat : Cartes, adresses, lieux et communes réunis hors ligne. Reste : Ajouter les résultats en ligne sans bloquer ni déplacer la liste, avec le service de 12.3. Suite : développement. Modules : search.
- [x] **12.5** Éviter le mélange désordonné des résultats Internet et hors ligne.
  - État : **Validé sur émulateur**. Preuve : Une seule liste ; aucun résultat Internet mélangé, puisque la recherche en ligne est coupée. À savoir : À reprouver si elle est activée un jour. Suite : essai téléphone. Modules : search.
- [x] **12.6** Éviter que les résultats changent brutalement pendant la saisie.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/StableResults.kt`, liste touchée gardée en place ; dernier réglage (0025) rejoué sur émulateur. Suite : essai téléphone. Modules : search.
- [x] **12.7** Stabiliser l'ordre des résultats.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/StableResults.kt`, liste touchée gardée en place ; dernier réglage (0025) rejoué sur émulateur. Suite : essai téléphone. Modules : search.
- [x] **12.8** Fusionner intelligemment les résultats des différentes sources.
  - État : **Validé sur émulateur**. Preuve : Fusion en C++ (`libs/search`), une ligne par lieu. Suite : essai téléphone. Modules : search.
- [x] **12.9** Supprimer les doublons.
  - État : **Validé sur émulateur**. Preuve : Doublons carte et pack corrigés ; dernier cas connu (correctif 0024) rejoué sur émulateur le 25/12. Suite : essai téléphone. Modules : search.
- [x] **12.10** Annuler les anciennes requêtes lorsqu'une nouvelle recherche est lancée.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/SearchThrottle.kt`, réponse d'une ancienne recherche ignorée. Suite : essai téléphone. Modules : search.
- [x] **12.11** Améliorer la pertinence géographique.
  - État : **Validé sur émulateur**. Preuve : Corpus gelé : 407 bons premiers résultats sur 534. Une rue proche passe avant un hameau et une commune lointains du même nom, un musée connu est trouvé depuis une autre région (candidate c155733c). Suite : essai téléphone. Modules : search.
- [x] **12.12** Prioriser les résultats proches lorsque pertinent.
  - État : **Validé sur émulateur**. Preuve : Tri par distance à qualité égale (correctif 0017), vu sur émulateur. Suite : essai téléphone. Modules : search.
- [x] **12.13** Rechercher dans toute la France.
  - État : **En service**. Preuve : Adresses et lieux détaillés de toute la métropole en service depuis le 24/12 : manifeste de 287 entrées, 116 fichiers du dernier lot contrôlés sans défaut. À savoir : Import d'un département du dernier lot à rejouer sur émulateur. Les départements d'outre-mer ne sont pas couverts. Suite : essai émulateur. Modules : search.
- [x] **12.14** Permettre de trouver une commune dont la carte n'est pas encore téléchargée.
  - État : **Validé sur émulateur**. Preuve : Index national des communes et proposition de télécharger la carte (`android/app/src/main/java/fr/hexoria/volt/app/search/VoltMissingMapBar.kt`) ; un nom de rue ne propose plus la carte de la commune du même nom, rejoué sur émulateur. Suite : essai téléphone. Modules : search.
- [x] **12.15** Améliorer la recherche par code postal.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : 300 variantes saisies, code postal compris : 97 % en tête au banc (`docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md`). À savoir : Pas relevé séparément sur émulateur. Suite : essai téléphone. Modules : search.
- [x] **12.16** Améliorer la recherche par adresse complète.
  - État : **Validé sur émulateur**. Preuve : Adresse complète trouvée, hors ligne comprise. Suite : essai téléphone. Modules : search.
- [x] **12.17** Améliorer la recherche par numéro de rue.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : 300 adresses jamais vues : 98,3 % avec le numéro exact en tête au banc (`docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md`). Suite : essai téléphone. Modules : search.
- [x] **12.18** Gérer les accents.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Accents ignorés, corpus de recherche. Suite : essai téléphone. Modules : search.
- [ ] **12.19** Gérer les fautes de frappe.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Faute dans un nom de commune : 173 sur 193 en tête, soit 90 % (`libs/search/volt/national_index.cpp`). Reste : Prouvé au banc, à voir dans l'application. Suite : essai émulateur. Modules : search.
- [ ] **12.20** Gérer les noms de communes similaires.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Départagées par distance et importance ; une commune proche à une lettre près passe avant une homonyme lointaine. Reste : Limite assumée : le nom exact d'une vraie commune, même petite et lointaine, est respecté, comme le demande 12.21. Suite : essai émulateur. Modules : search.
- [x] **12.21** Ne jamais corriger automatiquement le nom d'une véritable commune vers une autre.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Une commune exacte reste devant une commune proche ; cas dans les corpus. Suite : essai téléphone. Modules : search.
- [x] **12.22** Corriger les listes de résultats vides.
  - État : **Validé sur émulateur**. Preuve : Liste gardée en haut, message « lieu introuvable » (`android/app/src/main/java/fr/hexoria/volt/app/search/VoltSearchNotFoundView.kt`). Suite : essai téléphone. Modules : search.
- [x] **12.23** Corriger les crashs liés à la recherche.
  - État : **Validé sur émulateur**. Preuve : Aucun plantage de recherche sur la campagne. À savoir : Téléphone à confirmer. Suite : essai téléphone. Modules : search.
- [x] **12.24** Exploiter l'index national des communes.
  - État : **Validé sur émulateur**. Preuve : Index embarqué dans l'application. Suite : essai téléphone. Modules : search, maps.
- [x] **12.25** Exploiter les données de la Base Adresse Nationale.
  - État : **En service**. Preuve : 94 fichiers d'adresses en service. Suite : rien. Modules : search.
- [x] **12.26** Optimiser les index locaux.
  - État : **Validé sur émulateur**. Preuve : Lecture des villes filtrée et cache réduit : cinq recherches ajoutent 117 Mo au lieu de 225 Mo, les lieux répondent à froid en 3,7 s au lieu de 6,6 s (candidate c155733c). Suite : essai téléphone. Modules : search.
- [ ] **12.27** Exploiter le VPS pour les recherches nécessitant davantage de données.
  - État : **En développement**. Preuve : Prototype `tools/volt/search_server`, non déployé. Constat : Déploiement autorisé par Guillaume le 27/12. Reste : Déployer et contrôler que rien n'est gardé dans les journaux. Suite : développement. Modules : search, delivery.
- [ ] **12.28** Réduire la latence perçue par l'utilisateur.
  - État : **Validé sur émulateur**. Constat : Premiers résultats en 0,5 à 1,4 s sur émulateur. Reste : Mesurer sur le S26. Suite : essai téléphone. Modules : search.
- [ ] **12.29** Corriger les différences de classement entre les moteurs Python et C++.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Écart du banc corrigé le 20/12 ; la faute dans un nom de commune est passée de 87 à 90 % en tête dans le moteur C++. Reste : Le banc Python donnait 95 % sur ce seul point. Suite : essai émulateur. Modules : search.
- [x] **12.30** Intégrer les corrections génériques validées sur les corpus de recherche.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Règles gardées seulement si les corpus ne baissent pas. Suite : essai téléphone. Modules : search.
- [x] **12.31** Finaliser et contrôler le patch de recherche 0027.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Intégré (`7bc99b9e`), comparé avant et après avec et sans packs. À savoir : Seul changement : « wc » passe de 1er à 2e. Suite : essai téléphone. Modules : search.

## 13. Points d'intérêt (Places)

- [ ] **13.1** Disposer de points d'intérêt récents et régulièrement actualisés.
  - État : **En service**. Constat : Packs du 24/12. Chaîne mensuelle écrite et testée : reprise, comparaison avec les packs en service, arrêt si trop de lieux disparaissent. Reste : Première vraie génération avec les sources de janvier ; la programmer sur le serveur demande l'accord de Guillaume. Suite : geste ou décision de Guillaume. Modules : search.
- [x] **13.2** Créer un index dédié aux points d'intérêt.
  - État : **Validé sur émulateur**. Preuve : `docs/volt/PLACES_PACK_FORMAT.md`, packs séparés des cartes. Suite : essai téléphone. Modules : search.
- [x] **13.3** Améliorer la recherche des commerces.
  - État : **Validé sur émulateur**. Preuve : Commerces trouvés avec les packs ; corpus mesuré. À savoir : Selon le département servi. Suite : essai téléphone. Modules : search.
- [x] **13.4** Améliorer la recherche des restaurants.
  - État : **Validé sur émulateur**. Preuve : Restauration rapide et enseignes vues sur émulateur. À savoir : Même limite. Suite : essai téléphone. Modules : search.
- [x] **13.5** Améliorer la recherche des supermarchés.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Corpus de recherche. À savoir : Même limite. Suite : essai téléphone. Modules : search.
- [x] **13.6** Améliorer la recherche des entreprises.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Source SIRENE, corpus. À savoir : Même limite. Suite : essai téléphone. Modules : search.
- [x] **13.7** Améliorer la recherche des stations-service.
  - État : **Validé sur émulateur**. Preuve : Stations les plus proches. Suite : essai téléphone. Modules : search, fuel.
- [x] **13.8** Améliorer la recherche des bornes de recharge.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltNearestChargers.kt`, trois choix triés par distance. Suite : essai téléphone. Modules : search, charge.
- [ ] **13.9** Améliorer la reconnaissance des enseignes.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Enseignes reconnues au banc. Reste : Publication des enseignes de stations non confirmée. Suite : essai émulateur. Modules : search.
- [x] **13.10** Gérer les variantes de noms commerciaux.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Variantes dans l'index des lieux, corpus. Suite : essai téléphone. Modules : search.
- [x] **13.11** Gérer les fautes de frappe dans les enseignes.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Fautes de frappe, corpus. Suite : essai téléphone. Nature : redondante avec 12.19. Modules : search.
- [x] **13.12** Croiser plusieurs sources de données lorsque possible.
  - État : **En service**. Preuve : Overture, SIRENE, OpenStreetMap, IRVE, prix officiels, chacun avec sa licence. Suite : rien. Modules : search.
- [x] **13.13** Dédupliquer les établissements.
  - État : **Validé sur émulateur**. Preuve : Doublons retirés à la fabrication et à l'affichage. À savoir : Dernier cas d'affichage : voir 12.9. Suite : essai téléphone. Modules : search.
- [x] **13.14** Éviter d'inventer des établissements inexistants.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Aucun lieu créé : chaque ligne vient d'une source. À savoir : Un établissement mal nommé connu, à corriger à la prochaine fabrication. Suite : essai téléphone. Modules : search.
- [x] **13.15** Utiliser des niveaux de confiance pour les données incertaines.
  - État : **Validé sur émulateur**. Preuve : Mention « à vérifier » sur les lieux incertains. Suite : essai téléphone. Modules : search.
- [x] **13.16** Améliorer le classement des résultats.
  - État : **Validé sur émulateur**. Preuve : 293 premiers résultats justes sur 360, contre 282 avant les correctifs 6.1. Suite : essai téléphone. Modules : search.
- [x] **13.17** Conserver une base de points d'intérêt utilisable hors connexion.
  - État : **Validé sur émulateur**. Preuve : Lecture hors ligne en mode avion. Suite : essai téléphone. Modules : search.
- [ ] **13.18** Enrichir les résultats avec les données serveur.
  - État : **En service**. Constat : Packs, prix et événements viennent du serveur. Reste : L'enrichissement en direct attend le service de 12.3. Suite : geste ou décision de Guillaume. Modules : search, delivery.
- [ ] **13.19** Mettre en place une actualisation indépendante des cartes lorsque possible.
  - État : **En service**. Constat : Packs publiés à part des cartes, chaîne mensuelle de 13.1. Reste : Première vraie génération en janvier. Suite : geste ou décision de Guillaume. Modules : search.
- [x] **13.20** Valider les résultats sur des corpus indépendants des données de développement.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Corpus gelés : 534 et 151 recherches, jamais utilisés pour régler. Suite : essai téléphone. Modules : search.

## 14. Cartes et téléchargements

- [x] **14.1** Générer les propres cartes de VoltNav.
  - État : **En service**. Preuve : 89 régions de France fabriquées par notre chaîne (`tools/volt/maps_pipeline`). Suite : rien. Modules : maps.
- [x] **14.2** Réduire la dépendance aux serveurs Organic Maps.
  - État : **En service**. Preuve : Serveurs d'Organic Maps coupés dans VoltNav, contrôle automatique. À savoir : Capture réseau encore à faire. Suite : rien. Modules : maps.
- [x] **14.3** Héberger les cartes sur le VPS.
  - État : **En service**. Preuve : Cartes du 23/12 servies par le VPS. Suite : rien. Modules : maps, delivery.
- [x] **14.4** Héberger les index de recherche.
  - État : **En service**. Preuve : Index de lieux et d'adresses de toute la métropole en service, dernier lot contrôlé le 25/12. Suite : essai téléphone. Nature : redondante avec 12.13. Modules : maps, delivery.
- [x] **14.5** Héberger les données BAN.
  - État : **En service**. Preuve : 94 fichiers BAN en service. Suite : rien. Nature : redondante avec 12.25. Modules : maps, delivery.
- [x] **14.6** Mettre en place un catalogue signé.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : Ed25519 : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/Ed25519.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackManifest.kt`. Suite : essai téléphone. Modules : maps, delivery.
- [ ] **14.7** Publier les cartes françaises actualisées.
  - État : **En service**. Preuve : Cartes 261226 en service sur le serveur depuis le 27/12, avec les radars ; téléchargées sans compte sur une installation neuve, empreintes identiques (émulateur) ; cartes 261226 téléchargées sur une installation neuve (version livrée 30519988, émulateur, run 52222779569). Reste : Téléphone. Suite : essai téléphone. Modules : maps.
- [x] **14.8** Gérer les packs de cartes.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/data/VoltDataManager.kt`, `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltNearbyMapsActivity.kt`. Suite : essai téléphone. Modules : maps.
- [ ] **14.9** Permettre le choix des packs lors de l'inscription ou de l'invitation des testeurs.
  - État : **Validé sur émulateur**. Constat : Cartes proposées au premier lancement, avec ou sans invitation. À savoir : Choix des cartes dans l'invitation intégré après cette validation (PR 190). Reste : À revoir sur émulateur. Le serveur ne reçoit pas les départements choisis. Suite : essai émulateur. Modules : maps, testers.
- [ ] **14.10** Simplifier le téléchargement initial.
  - État : **Testé automatiquement**. Constat : Cartes et recherche en une action (`android/app/src/main/java/fr/hexoria/volt/app/maps/VoltOfflineDownload.kt`), vu sur émulateur. Reste : Défaut trouvé sur une installation neuve d'Android 13 : le tout premier téléchargement échouait en parlant de place manquante ; corrigé et intégré (PR 238), pas encore rejoué. Suite : essai émulateur. Modules : maps, ui.
- [x] **14.11** Proposer les cartes des départements voisins.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/maps/NearbyMaps.kt` : 25, 50 ou 100 km. Suite : essai téléphone. Modules : maps.
- [ ] **14.12** Améliorer la gestion des zones frontalières.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/UnknownArea.kt` ; frontières contrôlées avant publication. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : maps.
- [ ] **14.13** Gérer les trajets entre plusieurs pays.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Itinéraires Belgique et Luxembourg : 61 cas sur 61. Reste : Cartes étrangères et carte du monde à refaire puis à publier. Bornes, péages, prix et recherche détaillée ne couvrent que la France : l'application compte déjà les kilomètres hors de France où elle ne connaît pas les bornes ; vérifier qu'elle n'annonce jamais réalisable un trajet électrique dont la recharge n'est pas couverte. Suite : développement. Modules : maps, routing.
- [ ] **14.14** Intégrer les cartes Belgique et Luxembourg selon leur disponibilité.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Cartes fabriquées et vérifiées. Reste : Non publiées ; elles n'ont pas les radars, à refaire. Suite : développement. Modules : maps.
- [x] **14.15** Télécharger conjointement les cartes et leurs données de recherche.
  - État : **Validé sur émulateur**. Preuve : 56 Mo pour la Somme, cartes et recherche ensemble. Suite : essai téléphone. Modules : maps, search.
- [x] **14.16** Éviter les incompatibilités entre versions de cartes et d'index.
  - État : **Validé sur émulateur**. Preuve : Versions contrôlées dans le catalogue signé. Suite : essai téléphone. Modules : maps, search.
- [x] **14.17** Reprendre automatiquement un téléchargement interrompu.
  - État : **Validé sur émulateur**. Preuve : Reprise après arrêt forcé et retour du Wi-Fi. Suite : essai téléphone. Modules : maps.
- [x] **14.18** Gérer les coupures Internet.
  - État : **Validé sur émulateur**. Preuve : Wi-Fi coupé : aucune donnée mobile utilisée, « En attente du Wi-Fi ». Suite : essai téléphone. Modules : maps.
- [x] **14.19** Vérifier l'intégrité des fichiers.
  - État : **Validé sur émulateur**. Preuve : Fichier abîmé refusé, empreintes contrôlées. Suite : essai téléphone. Modules : maps.
- [ ] **14.20** Permettre un retour à une version fonctionnelle en cas d'échec.
  - État : **Testé automatiquement**. Preuve : Remplacement d'un bloc ou pas du tout (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/packs/DataPackTransaction.kt`), vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : maps.
- [x] **14.21** Gérer proprement le manque d'espace de stockage.
  - État : **Validé sur émulateur**. Preuve : Disque presque plein : message clair, reprise possible. Suite : essai téléphone. Modules : maps.
- [x] **14.22** Étudier les mises à jour différentielles, sans en faire un blocage immédiat.
  - État : **Document livré**. Preuve : Étude faite : garder les cartes identiques d'une version à l'autre. À savoir : Pas commencé : aujourd'hui, une nouvelle version fait tout retélécharger. Suite : rien. Nature : exploratoire. Modules : maps.

## 15. Refonte graphique de la carte

C'est l'un des points sur lesquels tu avais particulièrement insisté pour la 6.1 : **obtenir un véritable effet WOW**, et pas simplement une carte Organic Maps légèrement modifiée.

- [x] **15.1** Créer une identité visuelle propre à VoltNav.
  - État : **Validé sur émulateur**. Preuve : `docs/volt/MAP_THEMES.md`, couleurs et formes propres. À savoir : Avis de Guillaume sur le S26. Suite : essai téléphone. Modules : map.
- [ ] **15.2** Moderniser profondément le rendu cartographique.
  - État : **Validé sur émulateur**. Preuve : PR 141 et 163, rendu refait. À savoir : Lumière et profondeur ajoutées après cette validation (PR 203), rendu sur ordinateur dans les trois thèmes (`docs/volt/reviews/CARTE_61.md`). Démarrage avec Vulkan corrigé après la PR 203 et revu sur émulateur (PR 206). Reste : « Effet WOW » : à juger par Guillaume sur le S26. Suite : essai téléphone. Modules : map.
- [x] **15.3** Améliorer les couleurs des routes.
  - État : **Validé sur émulateur**. Preuve : Vu dans les trois thèmes. Suite : essai téléphone. Modules : map.
- [x] **15.4** Améliorer la hiérarchie visuelle des axes routiers.
  - État : **Validé sur émulateur**. Preuve : Grands axes affirmés, bretelles plus claires (`docs/volt/reviews/CARTE_61.md`). Suite : essai téléphone. Modules : map.
- [x] **15.5** Améliorer les contrastes.
  - État : **Validé sur émulateur**. Preuve : Contrôle automatique des couleurs. À savoir : Bâtiments de nuit encore peu contrastés. Suite : essai téléphone. Modules : map.
- [ ] **15.6** Améliorer le rendu des bâtiments.
  - État : **Validé sur émulateur**. Constat : Bâtiments distincts de nuit dans les 3 thèmes. À savoir : Arêtes et volumes plus nets ajoutés après cette validation (PR 203). Démarrage avec Vulkan corrigé après la PR 203 et revu sur émulateur (PR 206). Reste : Hauteur réelle connue pour 0,2 à 2 % des bâtiments, estimée ailleurs. Suite : dépendance externe. Modules : map.
- [ ] **15.7** Améliorer la carte 3D.
  - État : **Testé automatiquement**. Preuve : `libs/drape_frontend/building_light.hpp`, lumière et lointain (PR 203). Reste : En guidage, l'émulateur retire la 3D : à voir sur le S26. Suite : essai téléphone. Modules : map.
- [ ] **15.8** Améliorer la perspective pendant la navigation.
  - État : **Compilé**. Constat : 50° en ville, 30° sur autoroute. Reste : À voir sur le S26. Suite : essai téléphone. Modules : map.
- [ ] **15.9** Travailler le relief et la profondeur visuelle.
  - État : **Testé automatiquement**. Preuve : Lumière, ombres et lointain (PR 203), tests et rendu sur ordinateur. Reste : À voir sur émulateur et sur le S26. Le relief du terrain reste hors de la 6.1. Suite : essai émulateur. Modules : map.
- [x] **15.10** Améliorer le rendu des intersections.
  - État : **Validé sur émulateur**. Preuve : Flèche dans le tracé, aucun nom ni feu posé dessus (PR 141, 163, 174). Suite : essai téléphone. Modules : map.
- [x] **15.11** Améliorer la représentation des espaces naturels.
  - État : **Validé sur émulateur**. Preuve : Thème Nature et couleurs refaites. Suite : essai téléphone. Modules : map.
- [x] **15.12** Améliorer les noms de villes et de rues.
  - État : **Validé sur émulateur**. Preuve : Villages nommés sur les vues larges (PR 163). Suite : essai téléphone. Modules : map.
- [x] **15.13** Réduire la surcharge visuelle.
  - État : **Validé sur émulateur**. Preuve : `libs/drape_frontend/map_context.cpp` : contenu selon la situation. Suite : essai téléphone. Modules : map.
- [x] **15.14** Masquer les numéros de maisons inutiles.
  - État : **Validé sur émulateur**. Preuve : Masqués en exploration et en guidage. Suite : essai téléphone. Modules : map.
- [ ] **15.15** Conserver les numéros lorsqu'ils sont pertinents pour une adresse recherchée.
  - État : **Compilé**. Constat : Numéros de la rue d'arrivée si une adresse précise est demandée. Reste : Pas relevé sur émulateur. Suite : essai émulateur. Modules : map.
- [x] **15.16** Améliorer l'apparence des points d'intérêt.
  - État : **Validé sur émulateur**. Preuve : Pictogrammes par famille. Suite : essai téléphone. Modules : map.
- [x] **15.17** Améliorer l'apparence des bornes de recharge.
  - État : **Validé sur émulateur**. Preuve : Hexagone, comme dans l'app. Suite : essai téléphone. Modules : map, charge.
- [ ] **15.18** Améliorer la représentation du trafic.
  - État : **Compilé**. Constat : Quatre états d'événement. Reste : Rendu ordinateur seulement ; pas de densité de circulation. Suite : essai émulateur. Modules : map, routing.
- [x] **15.19** Améliorer la lisibilité de l'itinéraire.
  - État : **Validé sur émulateur**. Preuve : Bordure sombre, alternatives distinctes. À savoir : Carte brièvement blanche au départ du guidage : corrigée (PR 188 intégrée), à revoir sur émulateur. Suite : essai téléphone. Modules : map.
- [x] **15.20** Améliorer l'apparence du véhicule sur la carte.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VehicleMarkerPainter.kt`, choix du véhicule affiché. Suite : essai téléphone. Modules : map.
- [ ] **15.21** Lisser l'animation du véhicule.
  - État : **Testé automatiquement**. Preuve : `libs/map/extrapolation/vehicle_motion.hpp` : images figées 50,7 → 1,5 % à 10 km/h en simulation. Reste : Fluidité à voir en voiture. Suite : essai voiture. Modules : map.
- [ ] **15.22** Lisser les mouvements de caméra.
  - État : **Testé automatiquement**. Constat : Caméra selon vitesse et manœuvre, tests. Reste : Fluidité à voir en voiture. Suite : essai voiture. Modules : map.
- [ ] **15.23** Éviter les déplacements et rotations brusques.
  - État : **Testé automatiquement**. Preuve : Rotation limitée, cap ignoré à l'arrêt (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/HeadingPolicy.kt`). Reste : Fluidité à voir en voiture. Suite : essai voiture. Modules : map.
- [ ] **15.24** Conserver de bonnes performances graphiques.
  - État : **Testé automatiquement**. Preuve : Repli automatique (`libs/drape_frontend/follow_frame_rate.hpp`). Reste : Aucune mesure sur téléphone. Suite : essai téléphone. Modules : map.
- [ ] **15.25** Vérifier la stabilité du rendu Vulkan.
  - État : **Compilé**. Preuve : Plantage de caméra corrigé (PR 154). Reste : Plantage au démarrage avec Vulkan (PR 203) corrigé (PR 206), démarrage revu sur émulateur sans plantage. Vulkan jamais éprouvé sur le S26 avec la 6.1. Suite : essai téléphone. Modules : map.

## 16. Thèmes graphiques

**Clarté — thème par défaut**

- [x] **16.1** Carte claire, moderne, épurée et lisible en journée.
  - État : **Validé sur émulateur**. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut. Suite : essai téléphone. Modules : map.

**Graphite**

- [x] **16.2** Carte sombre, premium, adaptée à la conduite nocturne.
  - État : **Validé sur émulateur**. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut. À savoir : Bâtiments de nuit peu contrastés. Suite : essai téléphone. Modules : map.

**Nature**

- [x] **16.3** Carte privilégiant les espaces naturels et les couleurs douces.
  - État : **Validé sur émulateur**. Preuve : `docs/volt/MAP_THEMES.md` ; thème par défaut. Suite : essai téléphone. Modules : map.

Illustrations de principe des trois directions graphiques, pas des captures réelles de VoltNav.

- [ ] **16.4** Les trois thèmes devaient rester accessibles dans les réglages, avec Clarté sélectionné par défaut et une gestion cohérente des modes jour et nuit.
  - État : **Validé sur émulateur**. Constat : Trois thèmes dans les réglages, Clarté par défaut. Reste : Carte noire environ 2 s au passage en nuit : corrigé et intégré (PR 206), filmé sur ordinateur, à revoir sur émulateur. Suite : essai émulateur. Modules : map, ui.

## 17. Refonte de l'interface utilisateur

- [x] **17.1** Revoir l'ensemble des menus.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/home/VoltHomeSheet.kt`, réglages en rubriques. Suite : essai téléphone. Modules : ui.
- [x] **17.2** Supprimer progressivement l'apparence héritée d'Organic Maps.
  - État : **Validé sur émulateur**. Preuve : Options de trajet, stockage, favoris, liste des régions et onglets de recherche refaits, vus en clair et en sombre (candidate 1d56f9b6). Suite : essai téléphone. Modules : ui.
- [x] **17.3** Simplifier l'organisation des réglages.
  - État : **Validé sur émulateur**. Preuve : Réglages regroupés, recherche conservée. Suite : essai téléphone. Modules : ui.
- [x] **17.4** Réduire le nombre de manipulations nécessaires.
  - État : **Validé sur émulateur**. Preuve : Cartes et recherche en une action, véhicule en un champ. Suite : essai téléphone. Modules : ui.
- [x] **17.5** Moderniser les boutons.
  - État : **Validé sur émulateur**. Preuve : Style commun de l'app. Suite : essai téléphone. Modules : ui.
- [x] **17.6** Moderniser les icônes.
  - État : **Validé sur émulateur**. Preuve : Icônes VoltNav, manœuvres comprises. Suite : essai téléphone. Modules : ui.
- [x] **17.7** Harmoniser les couleurs.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltSettingsCards.kt` et thème global. Suite : essai téléphone. Modules : ui.
- [x] **17.8** Harmoniser la typographie.
  - État : **Validé sur émulateur**. Preuve : Thème global. Suite : essai téléphone. Modules : ui.
- [x] **17.9** Harmoniser les espacements.
  - État : **Validé sur émulateur**. Preuve : Thème global. Suite : essai téléphone. Modules : ui.
- [x] **17.10** Moderniser les panneaux inférieurs.
  - État : **Validé sur émulateur**. Preuve : Accueil, trajet et bornes proches ; boutons atteignables en paysage (PR 153). Suite : essai téléphone. Modules : ui.
- [x] **17.11** Moderniser les fenêtres modales.
  - État : **Validé sur émulateur**. Preuve : Formulaires en carte du bas (`android/app/src/main/java/fr/hexoria/volt/app/ui/VoltForm.kt`) vus en clair et en sombre ; virgule des prix, passage en sombre et plein sans litres rejoués (candidate 3ba8c690). Suite : essai téléphone. Modules : ui.
- [x] **17.12** Revoir les écrans de sélection des véhicules.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltGarageActivity.kt`. À savoir : Écran « Mes véhicules » redessiné le 27/12 (point V4), à revoir sur émulateur. Suite : essai téléphone. Modules : ui, vehicle.
- [x] **17.13** Revoir les écrans de recherche.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/search/VoltSearchResultRow.kt`. Suite : essai téléphone. Modules : ui, search.
- [x] **17.14** Revoir les fiches de destinations.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/places/VoltPlaceActionBar.kt`. Suite : essai téléphone. Modules : ui, search.
- [x] **17.15** Revoir les fiches de bornes de recharge.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltChargerCard.kt`. Suite : essai téléphone. Modules : ui, charge.
- [ ] **17.16** Revoir les fiches de stations-service.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltFuelStopsDialog.kt`. Reste : Liste vue ; fiche avec prix à confirmer. Suite : essai téléphone. Modules : ui, fuel.
- [x] **17.17** Revoir les écrans de téléchargement.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltOfflineCard.kt` ; liste des régions en cartes et stockage vus en clair et en sombre (candidate 1d56f9b6). Suite : essai téléphone. Modules : ui, maps.
- [x] **17.18** Revoir l'écran de préparation d'un itinéraire.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltTripSheetView.kt`. Suite : essai téléphone. Modules : ui, trip.
- [x] **17.19** Revoir les écrans d'erreur.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltRouteFailure.kt`, `android/app/src/main/java/fr/hexoria/volt/app/maps/VoltNoMap.kt`. Suite : essai téléphone. Modules : ui.
- [x] **17.20** Améliorer les animations et transitions.
  - État : **Validé sur émulateur**. Preuve : Transitions de 200 ms entre écrans, pages de réglages et formulaires, vues sans aucun flash (candidate 1d56f9b6). Reste : Animations coupées dans Android, des images noires à l'ouverture du menu sur émulateur : à regarder sur le S26, comme la fluidité. Suite : essai téléphone. Modules : ui.
- [x] **17.21** Adapter l'interface aux différentes tailles d'écran.
  - État : **Validé sur émulateur**. Preuve : Petit écran, paysage, texte à 200 %. À savoir : Tablette et pliable non essayés. Suite : essai téléphone. Modules : ui.
- [x] **17.22** Remplacer l'ancien splash screen Organic Maps.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltSplash.kt`. Suite : essai téléphone. Modules : ui.
- [ ] **17.23** Donner une impression d'application commerciale aboutie.
  - État : **En développement**. Constat : Captures avant et après sur émulateur ; revue de 33 écrans, jour et nuit, le 26/12 (candidate c155733c), puis défauts corrigés et revus en grande partie (candidate 37b02fac). Mention OpenStreetMap et fond des boutons revus sur émulateur (candidate ebbb1a22). Reste : Revoir tous les écrans en captures sur la prochaine version, puis avis de Guillaume et des testeurs. Suite : essai téléphone. Modules : ui.

## 18. Interface pendant la navigation

- [x] **18.1** Améliorer le panneau d'instructions.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltNavPanelView.kt` ; « Vous arriverez à destination » au lieu d'une arrivée annoncée trop tôt (PR 171). Suite : essai téléphone. Modules : navigation, ui.
- [x] **18.2** Améliorer la lisibilité des prochaines manœuvres.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltManeuverText.kt`, virages rapprochés vus. Suite : essai téléphone. Modules : navigation, ui.
- [x] **18.3** Afficher clairement l'heure d'arrivée.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`. Suite : essai téléphone. Modules : navigation.
- [x] **18.4** Afficher clairement la distance restante.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`. Suite : essai téléphone. Modules : navigation.
- [x] **18.5** Afficher clairement la durée restante.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltNavTrioRow.kt`. Suite : essai téléphone. Modules : navigation.
- [x] **18.6** Afficher le pourcentage de batterie estimé à l'arrivée.
  - État : **Validé sur émulateur**. Preuve : Même niveau qu'en préparation (PR 182). À savoir : Justesse à mesurer en voiture. Suite : essai voiture. Modules : navigation, energy.
- [ ] **18.7** Adapter les informations aux véhicules thermiques.
  - État : **Compilé**. Constat : Carburant à la place de la batterie. Suite du travail et tests intégrés (PR 202). Reste : Pas relevé en guidage. Suite : essai émulateur. Modules : navigation, fuel.
- [x] **18.8** Rendre les panneaux plus compacts.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltCompactPanel.kt`. Suite : essai téléphone. Modules : navigation, ui.
- [x] **18.9** Laisser davantage de place à la carte.
  - État : **Validé sur émulateur**. Preuve : Panneau compact, vu en portrait et paysage. Suite : essai téléphone. Modules : navigation, ui.
- [ ] **18.10** Améliorer l'affichage des limitations de vitesse.
  - État : **Compilé**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/radar/SpeedAssist.kt`, vitesse masquée sans position. Reste : À voir sur téléphone. Suite : essai téléphone. Modules : navigation, alerts.
- [ ] **18.11** Améliorer les alertes.
  - État : **Validé sur émulateur**. Preuve : Alertes gardées même sans droit de notifier (PR 160). Constat : Les cartes 261226, en service, ont les radars. Reste : Alerte de zone à voir avec ces cartes. Suite : essai émulateur. Modules : navigation, alerts.
- [ ] **18.12** Éviter les informations redondantes.
  - État : **Validé sur émulateur**. Constat : Panneaux allégés. Reste : Double attribution sur la carte : corrigée (PR 188 intégrée), à revoir sur émulateur. Suite : essai émulateur. Modules : navigation, ui.
- [x] **18.13** Améliorer l'affichage des prochains arrêts de recharge.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ChargingStopMarks.kt`, prochain arrêt affiché. Suite : essai téléphone. Modules : navigation, charge.
- [ ] **18.14** Permettre une consultation rapide sans distraire le conducteur.
  - État : **Compilé**. Preuve : Questions reportées tant que la voiture roule (PR 187). Reste : À juger en voiture. Suite : essai voiture. Modules : navigation, ui.

## 19. Cadrage de la carte et caméra

- [x] **19.1** Afficher correctement l'ensemble de l'itinéraire après son calcul.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/PlanningCamera.kt`. À savoir : S26 à confirmer : défaut signalé sur ce téléphone. Suite : essai téléphone. Modules : map, trip.
- [ ] **19.2** Corriger le mauvais cadrage observé lors de la sélection d'une destination.
  - État : **Validé sur émulateur**. Preuve : Corrigé (PR 106). Reste : Le défaut venait du S26 : à y revoir. Suite : essai téléphone. Nature : redondante avec 19.1. Modules : map, trip.
- [x] **19.3** Ne pas obliger l'utilisateur à déplacer manuellement la carte.
  - État : **Validé sur émulateur**. Preuve : Vue gardée si le conducteur a bougé la carte (PR 150). Suite : essai téléphone. Modules : map, navigation.
- [x] **19.4** Améliorer le recentrage automatique.
  - État : **Validé sur émulateur**. Preuve : Retour au suivi vu. Suite : essai téléphone. Modules : map, navigation.
- [x] **19.5** Améliorer la vue d'ensemble du trajet.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/nav/RouteOverview.kt`, bouton « Voir tout le trajet ». Suite : essai téléphone. Modules : map, trip.
- [ ] **19.6** Adapter le zoom à la vitesse.
  - État : **Compilé**. Constat : Zoom continu de 20 à 130 km/h. Reste : À voir en voiture. Suite : essai voiture. Modules : map, navigation.
- [ ] **19.7** Adapter le zoom aux prochaines intersections.
  - État : **Compilé**. Constat : Rapprochement pendant les 18 dernières secondes. Reste : À voir en voiture. Suite : essai voiture. Modules : map, navigation.
- [ ] **19.8** Améliorer le comportement lorsque le véhicule est immobile.
  - État : **Testé automatiquement**. Constat : Zoom et cap gardés à l'arrêt, tests C++. Reste : À voir en voiture. Suite : essai voiture. Modules : map, navigation.
- [ ] **19.9** Améliorer le comportement lorsque l'utilisateur est à pied.
  - État : **Testé automatiquement**. Preuve : Boussole stable à pied (PR 203), trois tests C++. Reste : Essai à pied. Suite : essai téléphone. Modules : map, navigation.
- [x] **19.10** Gérer l'absence de position GPS.
  - État : **Validé sur émulateur**. Preuve : « Position perdue » au bandeau et en notification, puis retour. Suite : essai téléphone. Modules : map, navigation.
- [x] **19.11** Gérer la rotation de l'écran.
  - État : **Validé sur émulateur**. Preuve : Rotation en préparation, échec, recharge et zones. Suite : essai téléphone. Modules : map, ui.
- [x] **19.12** Améliorer la transition entre exploration libre et navigation.
  - État : **Validé sur émulateur**. Preuve : Départ sans écran blanc (PR 188) ; cinq départs de suite avec le tracé et le suivi (PR 219, candidate 09380f10) ; « Démarrer » touché trop tôt répond par un message (PR 230). Suite : essai téléphone. Modules : map, navigation.

## 20. Reprise de navigation et stabilité des trajets

C'est un chantier critique identifié dans les contre-expertises de la 6 et de la 6.1.

- [x] **20.1** Restaurer correctement un trajet interrompu.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/VoltTripResume.kt`, `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripKeeper.kt` ; trajet repris puis mené à l'arrivée, en thermique et en électrique sans OBD2 (version livrée 30519988, émulateur, run 52222779569). Suite : essai téléphone. Modules : trip.
- [x] **20.2** Restaurer correctement un trajet après fermeture de l'application.
  - État : **Validé sur émulateur**. Preuve : Deux arrêts forcés, GPS absent ; application tuée en plein guidage, trajet repris (version livrée 30519988, émulateur, run 52222779569). Suite : essai téléphone. Modules : trip.
- [x] **20.3** Restaurer correctement un trajet après redémarrage du téléphone.
  - État : **Validé sur émulateur**. Preuve : Émulateur redémarré en plein guidage, trajet proposé et repris (candidate 95114c52). Suite : essai téléphone. Modules : trip.
- [x] **20.4** Associer chaque reprise au bon itinéraire.
  - État : **Validé sur émulateur**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/TripResume.kt` : arrivée, étapes et véhicule comparés. Suite : essai téléphone. Modules : trip.
- [ ] **20.5** Empêcher qu'un trajet B reprenne accidentellement le trajet A.
  - État : **Testé automatiquement**. Preuve : Le départ automatique n'existe plus (PR 132) : seul « Démarrer » lance le guidage du trajet affiché. Suite du travail et tests intégrés (PR 202). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : trip.
- [x] **20.6** Gérer un échec de calcul sans restaurer un ancien trajet incorrect.
  - État : **Validé sur émulateur**. Preuve : Échec dit une fois, trajet gardé (PR 145, 150, 152). Suite : essai téléphone. Modules : trip.
- [ ] **20.7** Gérer une position GPS ancienne.
  - État : **Testé automatiquement**. Preuve : Âge de la position contrôlé (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/ResumeOrigin.kt`), vérifié par tests. Suite du travail et tests intégrés (PR 202). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : trip, navigation.
- [ ] **20.8** Gérer le départ manuel.
  - État : **Testé automatiquement**. Constat : Départ manuel gardé, vérifié par tests. Suite du travail et tests intégrés (PR 202). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : trip, navigation.
- [ ] **20.9** Restaurer correctement la progression.
  - État : **Compilé**. Constat : Progression comptée une seule fois. Suite du travail et tests intégrés (PR 202). Reste : Pas relevé sur émulateur. Suite : essai émulateur. Modules : trip, navigation.
- [x] **20.10** Restaurer les étapes intermédiaires.
  - État : **Validé sur émulateur**. Preuve : Étapes gardées dans l'ordre. Suite : essai téléphone. Modules : trip, charge.
- [x] **20.11** Restaurer les arrêts de recharge.
  - État : **Validé sur émulateur**. Preuve : Arrêts de recharge gardés. Suite : essai téléphone. Modules : trip, charge.
- [ ] **20.12** Gérer une sortie de borne pendant une reprise.
  - État : **Validé sur émulateur**. Preuve : Charge fermée au départ de la borne (PR 123, 127, 133). Reste : En voiture. Suite : essai voiture. Nature : redondante avec 7.19. Modules : trip, charge.
- [x] **20.13** Gérer la fermeture de l'application lorsque le véhicule est immobile.
  - État : **Validé sur émulateur**. Preuve : Charge à l'arrêt non prise pour un trajet en cours. Suite : essai téléphone. Nature : redondante avec 7.20. Modules : trip.
- [x] **20.14** Éviter les doubles fenêtres de reprise.
  - État : **Validé sur émulateur**. Preuve : Une seule feuille de reprise. Suite : essai téléphone. Modules : trip.
- [x] **20.15** Refaire graphiquement la modale de reprise, que tu trouvais particulièrement mauvaise.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/ui/VoltResumeSheet.kt`. À savoir : Avis de Guillaume sur le S26. Suite : essai téléphone. Modules : trip, ui.
- [x] **20.16** Vérifier conjointement les corrections des PR 123 et 125.
  - État : **Validé sur émulateur**. Preuve : Les deux sont dans la candidate ; cas de reprise 1 à 7 joués sur émulateur. Suite : essai téléphone. Modules : trip.

## 21. Android Auto

- [ ] **21.1** Rendre VoltNav réellement utilisable sur Android Auto.
  - État : **Testé automatiquement** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Guidage affiché en voiture avec l'Alpha 5. À savoir : La voiture pouvait fermer VoltNav au cinquième écran d'affilée : corrigé, avec un test (PR 199). Reste : Jamais vu dans la 6.1, même sur le simulateur d'Android Auto. Suite : essai voiture. Modules : auto.
- [x] **21.2** Permettre les essais via King Installer pendant le développement.
  - État : **Compilé** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : Installation par ce moyen réussie avec l'Alpha 5. Suite : essai voiture. Modules : auto.
- [ ] **21.3** Améliorer l'affichage de la carte sur l'écran du véhicule.
  - État : **Compilé**. Preuve : Rendus refaits (PR 155). Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto, map.
- [ ] **21.4** Adapter les instructions de navigation.
  - État : **Testé automatiquement**. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/NavigationScreen.java`. Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto.
- [ ] **21.5** Afficher les informations énergétiques pertinentes.
  - État : **Testé automatiquement**. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/VoltCarTrip.java`. Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto, energy.
- [ ] **21.6** Afficher le pourcentage estimé à l'arrivée.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/CarTripText.kt`. Reste : Simulateur puis voiture. Suite : essai voiture. Nature : redondante avec 21.5. Modules : auto, energy.
- [ ] **21.7** Intégrer les arrêts de recharge.
  - État : **Testé automatiquement**. Preuve : Itinéraires et recharges dans la voiture, même durée que sur le téléphone (`VoltCarRoutesScreenTest`). Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto, charge.
- [ ] **21.8** Intégrer les stations-service.
  - État : **Testé automatiquement**. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/CategoriesScreen.java`. Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto, fuel.
- [ ] **21.9** Améliorer la recherche de destinations.
  - État : **Testé automatiquement**. Preuve : `android/libs/car/src/main/java/app/organicmaps/car/screens/search/SearchScreen.java`. Reste : Simulateur puis voiture. Suite : essai voiture. Modules : auto, search.
- [ ] **21.10** Corriger la recherche vocale qui ne fonctionnait pas lors de tes essais.
  - État : **Testé automatiquement**. Preuve : Réécrite : `android/libs/car/src/main/java/app/organicmaps/car/screens/search/VoltCarVoice.java`. Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto, search.
- [ ] **21.11** Vérifier la réception des résultats de reconnaissance vocale.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/CarSearchTrace.kt` note ce qui est reçu, sans le texte dicté. Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto, search.
- [ ] **21.12** Gérer les connexions et déconnexions Android Auto.
  - État : **Testé automatiquement**. Preuve : Débranchement et reprise (`VoltCarDisconnectTest`). Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto.
- [ ] **21.13** Synchroniser correctement le téléphone et l'écran du véhicule.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ask/QuestionAlert.kt`, `android/app/src/main/java/fr/hexoria/volt/app/VoltCarPreparationSource.kt`. Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto, trip.
- [ ] **21.14** Gérer les changements de trajet depuis les deux interfaces.
  - État : **Testé automatiquement**. Preuve : Choix d'itinéraire commun aux deux écrans, ancien appui refusé (`VoltCarPreparationTest`, `VoltPlaceScreenStartTest`). Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto, trip.
- [ ] **21.15** Vérifier la reprise après une déconnexion.
  - État : **Testé automatiquement**. Preuve : `restoreInCar` dans `android/app/src/main/java/fr/hexoria/volt/app/VoltTripResume.kt`. Reste : Preuve seulement en voiture. Suite : essai voiture. Modules : auto, trip.
- [ ] **21.16** Effectuer de véritables essais en voiture.
  - État : **Bloqué** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Alpha 5 seulement. Reste : Essai de la 6.1 par Guillaume. Suite : essai voiture. Modules : auto.
- [x] **21.17** Préparer la conformité nécessaire à une future distribution officielle Android Auto.
  - État : **Document livré**. Preuve : Dossier de conformité `docs/volt/ANDROID_AUTO_CONFORMITE.md`. À savoir : Captures du simulateur et conditions de Google Play à ajouter après un essai réussi. Suite : dépendance externe. Modules : auto, updates.

## 22. Synthèse vocale

- [ ] **22.1** Remplacer ou améliorer la voix robotique habituelle des GPS.
  - État : **Bloqué**. Preuve : Voix naturelle codée (`android/app/src/main/java/fr/hexoria/volt/app/voice/natural/NaturalVoice.kt`). Reste : Éteinte et en pause ; la voix du système reste utilisée. Suite : dépendance externe. Modules : voice.
- [x] **22.2** Exploiter les moteurs TTS Android compatibles.
  - État : **Validé sur émulateur** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/NavSpeechEngine.kt`. Suite : essai téléphone. Modules : voice.
- [ ] **22.3** Permettre l'utilisation de moteurs vocaux installés séparément.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/VoiceSettingsActivity.kt`. Reste : Derrière un interrupteur éteint ; essai sur téléphone à faire. Suite : essai téléphone. Modules : voice.
- [ ] **22.4** Tester les moteurs vocaux plus naturels.
  - État : **Testé automatiquement** (mesuré au banc). Preuve : Mesures sur ordinateur (`docs/volt/VOICE.md`). Reste : Écoute sur le S26. Suite : essai téléphone. Nature : exploratoire. Modules : voice.
- [x] **22.5** Conserver le laboratoire vocal expérimental.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/voice/VoiceLabActivity.kt` conservé. Suite : essai téléphone. Modules : voice.
- [ ] **22.6** Améliorer la prononciation française.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/voice/SpeechNormalizer.kt`, tests. Reste : À écouter. Suite : essai téléphone. Modules : voice.
- [ ] **22.7** Améliorer la formulation des instructions.
  - État : **Compilé**. Constat : Onze phrases françaises reprises dans la source (`data/strings/sound.txt`). Reste : À écouter. Suite : essai téléphone. Modules : voice.
- [ ] **22.8** Améliorer le timing des annonces.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/voice/SpeechQueue.kt`. Reste : À juger en roulant. Suite : essai voiture. Modules : voice, navigation.
- [ ] **22.9** Éviter les annonces répétitives.
  - État : **Validé sur émulateur**. Preuve : Une zone annoncée une seule fois ; consigne non coupée (PR 159). Reste : À juger en roulant. Suite : essai voiture. Modules : voice, navigation.
- [ ] **22.10** Vérifier la diffusion audio sur Android Auto.
  - État : **Compilé** (utilisé en voiture avec l'Alpha 5, pas avec la 6.1). Constat : Entendue avec l'Alpha 5 ; le son est bien rendu sur émulateur. Reste : À refaire avec la radio de la voiture. Suite : essai voiture. Modules : voice, auto.
- [x] **22.11** Respecter les licences des moteurs vocaux.
  - État : **Document livré**. Preuve : `docs/volt/licenses`, `docs/volt/VOICE.md`. À savoir : Accord écrit sur une voix expérimentale encore à demander. Suite : rien. Modules : voice.
- [x] **22.12** Ne pas compromettre la licence de VoltNav en embarquant des composants incompatibles.
  - État : **Compilé**. Preuve : Aucun moteur GPL dans l'application. Suite : essai téléphone. Modules : voice.

## 23. Notifications Android

- [x] **23.1** Moderniser les notifications de navigation.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/notification/VoltNavigationNotification.kt`. Suite : essai téléphone. Modules : navigation.
- [x] **23.2** Afficher les informations essentielles pendant un trajet.
  - État : **Validé sur émulateur**. Preuve : Manœuvre, arrivée, batterie, position perdue. Suite : essai téléphone. Modules : navigation.
- [x] **23.3** Gérer correctement les notifications lorsque l'application est en arrière-plan.
  - État : **Validé sur émulateur**. Preuve : Guidage gardé en arrière-plan. À savoir : Longue durée sur le S26. Suite : essai téléphone. Modules : navigation.
- [ ] **23.4** Permettre de reprendre rapidement la navigation.
  - État : **Compilé**. Constat : Appui sur la notification. Suite du travail et tests intégrés (PR 202). Reste : Pas relevé dans les essais. Suite : essai émulateur. Modules : navigation, trip.
- [ ] **23.5** Intégrer les alertes de recharge pertinentes.
  - État : **Compilé**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/alerts/DrivingAlertNotifier.kt`. Reste : Éteintes par défaut ; à voir en voiture. Suite : essai voiture. Modules : navigation, charge.
- [x] **23.6** Gérer les notifications de téléchargement.
  - État : **Validé sur émulateur**. Preuve : Avancement et attente du Wi-Fi (PR 175). Suite : essai téléphone. Modules : maps.
- [ ] **23.7** Gérer les notifications de mises à jour.
  - État : **Testé automatiquement**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/update/VoltUpdates.kt`. Reste : APK privée seulement ; aucune mise à jour réelle essayée. Suite : geste ou décision de Guillaume. Modules : updates.
- [ ] **23.8** Éviter les notifications inutiles ou répétitives.
  - État : **Compilé**. Constat : Une alerte n'est pas répétée. Reste : À juger sur plusieurs jours. Suite : essai téléphone. Modules : navigation.

## 24. iPhone et CarPlay

Ce chantier avait été demandé en parallèle, mais ne devait pas bloquer la stabilisation Android.

- [x] **24.1** Étudier et préparer le portage iOS.
  - État : **Document livré**. Preuve : `docs/volt/IOS.md`, `docs/volt/reviews/PORTABILITY_IOS.md`. Suite : rien. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [ ] **24.2** Préparer la compilation de VoltNav sur iPhone.
  - État : **Testé automatiquement**. Preuve : PR 88 intégrée : compile, démarre et tient 60 s dans le simulateur, 440 tests sur 440. Reste : Jamais lancée sur un vrai iPhone ; téléchargement et inscription pas essayés avec le vrai serveur. Suite : développement. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [x] **24.3** Identifier les dépendances spécifiques à Apple.
  - État : **Document livré**. Preuve : `docs/volt/IOS.md`. Suite : rien. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [ ] **24.4** Préparer l'intégration CarPlay.
  - État : **Testé automatiquement**. Preuve : Code CarPlay (PR 88 intégrée), 51 tests automatiques sur 51 dans le simulateur. Reste : Jamais vu sur un écran CarPlay ; autorisation Apple nécessaire. Suite : dépendance externe. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [x] **24.5** Réutiliser autant que possible le moteur commun.
  - État : **Testé automatiquement**. Preuve : C++ commun et `android/libs/ev` compilé pour l'iPhone. Suite : rien. Nature : parallèle, ne bloque pas Android. Modules : ios, engine.
- [ ] **24.6** Conserver les mêmes fonctionnalités énergétiques.
  - État : **Testé automatiquement**. Preuve : Garage, batterie, énergie à l'arrivée, bornes et arrêts de recharge (PR 88 intégrée), testés dans le simulateur. Reste : Suivi d'une recharge, propositions en roulant, trajet retour et zones à éviter intégrés et testés (PR 250). Retour sur le trajet et import d'un pack de recherche intégrés et testés (PR 252, 453 tests sur 453), import jamais essayé avec un vrai fichier à l'écran. OBD2 et envoi de mesures pas commencés sur iPhone. Suite : développement. Nature : parallèle, ne bloque pas Android. Modules : ios, energy.
- [ ] **24.7** Préparer la gestion des signatures Apple.
  - État : **Bloqué**. Constat : Démarches décrites. Reste : Compte Apple payant, décision de Guillaume. Suite : dépendance externe. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [x] **24.8** Identifier les besoins en matériel macOS.
  - État : **Document livré**. Preuve : Compilation gratuite sur les Mac de GitHub. Suite : rien. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [ ] **24.9** Préparer une future distribution TestFlight.
  - État : **Bloqué**. Constat : Étapes décrites. Reste : Compte Apple nécessaire. Suite : dépendance externe. Nature : parallèle, ne bloque pas Android. Modules : ios.
- [x] **24.10** Ne pas introduire de régressions dans la version Android.
  - État : **Testé automatiquement**. Preuve : Travail isolé (PR 88 intégrée), tests Android inchangés. Suite : rien. Nature : parallèle, ne bloque pas Android. Modules : ios.

## 25. Inscription et premier démarrage

- [x] **25.1** Créer un véritable écran de bienvenue VoltNav.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/onboarding/VoltFirstRunActivity.kt`, jour et nuit. Suite : essai téléphone. Modules : testers, ui.
- [x] **25.2** Créer un parcours d'inscription simple et rapide.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Vue de bout en bout avec le vrai serveur et une invitation jetable. À savoir : S26 à faire. Suite : essai téléphone. Modules : testers, ui.
- [ ] **25.3** Demander un pseudo unique obligatoire.
  - État : **Testé automatiquement** (unicité déjà en service sur le serveur). Preuve : Pseudo obligatoire et unique pour les membres du programme, application et serveur (PR 190). Reste : À voir sur émulateur, puis serveur à mettre à jour avec l'accord de Guillaume. Suite : essai émulateur. Modules : testers.
- [x] **25.4** Rendre l'adresse e-mail facultative.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : E-mail facultatif. Suite : essai téléphone. Modules : testers.
- [x] **25.5** Attribuer un identifiant unique à chaque testeur.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Identifiant créé par le serveur. Suite : essai téléphone. Modules : testers.
- [x] **25.6** Simplifier la configuration du véhicule.
  - État : **Validé sur émulateur**. Preuve : Un champ de recherche. Suite : essai téléphone. Modules : testers, vehicle.
- [x] **25.7** Étudier la configuration par immatriculation.
  - État : **Document livré**. Preuve : `docs/volt/PLATE_LOOKUP.md`. À savoir : Étude faite, non retenu. Suite : rien. Nature : redondante avec 11.9. Modules : testers, vehicle.
- [x] **25.8** Proposer les cartes à télécharger.
  - État : **Validé sur émulateur**. Preuve : Dès la première position. Suite : essai téléphone. Modules : testers, maps.
- [x] **25.9** Expliquer clairement le fonctionnement hors connexion.
  - État : **Validé sur émulateur**. Preuve : Texte du premier lancement. Suite : essai téléphone. Modules : testers, ui.
- [ ] **25.10** Présenter les fonctionnalités principales.
  - État : **Validé sur émulateur**. Constat : Présentation courte. Reste : À juger par Guillaume et ses testeurs. Suite : essai téléphone. Modules : testers, ui.
- [x] **25.11** Présenter la télémétrie et demander le consentement nécessaire.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Cinq partages, tous éteints au départ. Suite : essai téléphone. Modules : testers, telemetry.
- [x] **25.12** Permettre de refuser la télémétrie sans bloquer inutilement l'application.
  - État : **Validé sur émulateur**. Preuve : Navigation complète sans partage ni inscription. Suite : essai téléphone. Modules : testers, telemetry.
- [ ] **25.13** Gérer l'ouverture depuis un lien d'invitation.
  - État : **Validé sur émulateur** (partie serveur en service). Constat : Lien et code prérempli vus sur émulateur. Reste : Depuis Google Play : attend l'empreinte de signature. Suite : dépendance externe. Modules : testers, ui.
- [x] **25.14** Gérer les utilisateurs ayant déjà installé une ancienne version.
  - État : **Validé sur émulateur**. Preuve : Mise à niveau Alpha 5 → 6.1 sans perte ; mise à jour depuis 30519892, cartes gardées (version livrée 30519988, émulateur, run 52222779569). Suite : essai téléphone. Modules : testers, ui.
- [ ] **25.15** Corriger le problème de l'écran d'inscription qui ne s'était pas affiché sur ton téléphone.
  - État : **Validé sur émulateur**. Preuve : L'écran ne s'ouvrait que dans la version Google Play ; corrigé (`71add8a4`). Reste : Preuve sur le S26 de Guillaume. Suite : essai téléphone. Modules : testers, ui.
- [x] **25.16** Éviter de recommencer l'inscription à chaque mise à jour.
  - État : **Validé sur émulateur**. Preuve : Données gardées après une mise à niveau. Suite : essai téléphone. Modules : testers, ui.

## 26. Programme de testeurs privés

- [ ] **26.1** Permettre d'inviter facilement les amis et la famille.
  - État : **Validé sur émulateur** (partie serveur en service). Constat : Invitations prêtes. Reste : Attend le lien Google Play et l'essai de Guillaume. Suite : geste ou décision de Guillaume. Modules : testers.
- [x] **26.2** Créer un système d'invitations.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : `tools/volt/testers` : une place par invitation. Suite : essai téléphone. Modules : testers.
- [x] **26.3** Créer des liens d'inscription.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Page d'invitation en ligne. Suite : essai téléphone. Modules : testers.
- [x] **26.4** Associer chaque installation à un testeur.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Une installation, un accès. Suite : essai téléphone. Modules : testers.
- [ ] **26.5** Permettre la sélection de packs de cartes.
  - État : **Validé sur émulateur**. Constat : Choix fait dans l'application au premier lancement. Reste : Choix dans l'invitation (PR 190) à voir sur émulateur. Suite : essai émulateur. Nature : redondante avec 14.9. Modules : testers, maps.
- [ ] **26.6** Centraliser les versions utilisées.
  - État : **En service**. Constat : Versions installées : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Modules : testers.
- [ ] **26.7** Identifier les testeurs actifs.
  - État : **En service**. Constat : Téléphones actifs sur 7 jours : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Modules : testers.
- [x] **26.8** Faciliter les remontées de bugs.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltReportActivity.kt`. Suite : essai téléphone. Modules : testers, telemetry.
- [x] **26.9** Permettre de signaler un problème depuis l'application.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltReportActivity.kt`. Suite : essai téléphone. Nature : redondante avec 26.8. Modules : testers, telemetry.
- [x] **26.10** Associer les diagnostics techniques aux signalements.
  - État : **Validé sur émulateur**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/ReportContext.kt`, avec accord propre à chaque envoi. Suite : essai téléphone. Modules : testers, telemetry.
- [ ] **26.11** Suivre les crashs.
  - État : **En service**. Constat : Plantages groupés : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Nature : redondante avec 27.13. Modules : testers, telemetry.
- [ ] **26.12** Suivre les performances.
  - État : **En service**. Constat : Mesures de fluidité : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Modules : testers, telemetry.
- [ ] **26.13** Suivre les problèmes de recherche.
  - État : **En service**. Constat : Temps, recherches vides et rang choisi : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Nature : redondante avec 27.8. Modules : testers, telemetry.
- [ ] **26.14** Suivre les problèmes de calcul d'itinéraire.
  - État : **En service**. Constat : Temps et échecs de calcul : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Nature : redondante avec 27.7. Modules : testers, telemetry.
- [ ] **26.15** Suivre les erreurs d'estimation énergétique.
  - État : **En service**. Constat : Écarts d'énergie : écran ou requête du back-office, essayé avec des données fictives. Reste : Aucun vrai testeur encore. Suite : essai téléphone. Nature : redondante avec 27.12. Modules : testers, telemetry.
- [ ] **26.16** Informer les testeurs des nouvelles versions.
  - État : **Bloqué**. Constat : Notes prévues avec Google Play. Reste : Rien d'envoyé. Suite : geste ou décision de Guillaume. Nature : redondante avec 23.7. Modules : testers, updates.
- [x] **26.17** Permettre de quitter le programme.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Départ vu sur émulateur. Suite : essai téléphone. Modules : testers.
- [x] **26.18** Permettre de supprimer ses données.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Testeur jetable effacé, rien ne restait. À savoir : Répétition complète avec le compte pilote à faire. Suite : essai téléphone. Modules : testers.
- [ ] **26.19** Préparer l'ouverture du programme aux testeurs internes Google Play.
  - État : **En développement**. Preuve : `docs/volt/PLAY_INTERNAL_TEST_PREP.md`. Reste : Fichier final à reconstruire, signer et déposer. Suite : geste ou décision de Guillaume. Nature : redondante avec 31.14. Modules : testers, updates.

## 27. Télémétrie et diagnostics

- [x] **27.1** Centraliser les données techniques sur le VPS.
  - État : **En service**. Preuve : Service en ligne. Suite : rien. Modules : telemetry.
- [x] **27.2** Utiliser l'identifiant unique du testeur.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : Pseudonyme lié à l'accès (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/Pseudonym.kt`). Suite : rien. Modules : telemetry, testers.
- [x] **27.3** Respecter le consentement de l'utilisateur.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/ConsentLevels.kt` et filtre identique côté serveur. À savoir : Capture réseau de preuve à faire. Suite : rien. Modules : telemetry, testers.
- [x] **27.4** Collecter uniquement les informations nécessaires.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : Liste fermée de champs par niveau (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TelemetryPolicy.kt`). À savoir : Capture réseau de preuve à faire. Suite : rien. Modules : telemetry.
- [x] **27.5** Identifier la version exacte de l'application.
  - État : **En service**. Preuve : Version et commit joints. Suite : rien. Modules : telemetry.
- [x] **27.6** Identifier les caractéristiques techniques utiles du téléphone.
  - État : **En service**. Preuve : Modèle et version d'Android, selon l'accord. Suite : rien. Modules : telemetry.
- [ ] **27.7** Mesurer les temps de calcul.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/RouteTimeline.kt`. Reste : Mesuré avec des données d'essai seulement. Suite : essai téléphone. Modules : telemetry.
- [ ] **27.8** Mesurer les performances de recherche.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/search/SearchQualityMeter.kt`. Reste : Mesuré avec des données d'essai seulement. Suite : essai téléphone. Modules : telemetry, search.
- [ ] **27.9** Identifier les erreurs de téléchargement.
  - État : **Testé automatiquement**. Constat : Erreurs notées sur le téléphone. Preuve : Envoi au vrai code du serveur, coupure comprise (`TelemetryServerTest`). Reste : Envoi non vérifié. Suite : essai émulateur. Modules : telemetry, maps.
- [ ] **27.10** Identifier les erreurs de navigation.
  - État : **Testé automatiquement**. Constat : Échecs de calcul notés. Preuve : Envoi au vrai code du serveur, coupure comprise (`TelemetryServerTest`). Reste : Envoi réel non vérifié. Suite : essai émulateur. Modules : telemetry, navigation.
- [ ] **27.11** Identifier les erreurs OBD2.
  - État : **Testé automatiquement**. Constat : Journal du boîtier. Preuve : Envoi au vrai code du serveur, coupure comprise (`TelemetryServerTest`). Reste : Envoi réel non vérifié. Suite : essai émulateur. Modules : telemetry, obd.
- [ ] **27.12** Identifier les écarts de consommation.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/ArrivalJournal.kt`. Reste : Attend de vrais trajets. Suite : essai voiture. Modules : telemetry, energy.
- [x] **27.13** Identifier les crashs.
  - État : **En service**. Preuve : Un vrai plantage est arrivé complet et a été lu (`docs/volt/reviews/CRASH_NATIF_CAMERA.md`). Suite : rien. Modules : telemetry.
- [ ] **27.14** Gérer l'envoi différé en l'absence de connexion.
  - État : **Testé automatiquement**. Preuve : `android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/PersistentQueue.kt`, vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Vraie coupure à jouer. Suite : essai émulateur. Modules : telemetry.
- [x] **27.15** Éviter les doublons.
  - État : **En service**. Preuve : Un même envoi répété n'est compté qu'une fois (`tools/volt/telemetry/store.py`). Suite : rien. Modules : telemetry.
- [ ] **27.16** Éviter la perte de données lors d'une coupure réseau.
  - État : **Testé automatiquement**. Constat : File écrite sur le téléphone, vérifiée par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Vraie coupure à jouer. Suite : essai émulateur. Nature : redondante avec 27.14. Modules : telemetry.
- [ ] **27.17** Limiter la conservation des données.
  - État : **En service**. Constat : 30 jours, ou 12 mois pour les trajets d'essai avec accord séparé. Reste : Première purge sur de vraies données attendue en janvier. Suite : essai téléphone. Modules : telemetry.
- [x] **27.18** Sécuriser les échanges avec le serveur.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : HTTPS obligatoire, accès par appareil, clés dans le coffre d'Android (`android/app/src/main/java/fr/hexoria/volt/app/testers/SecretBox.kt`). Suite : rien. Modules : telemetry.
- [x] **27.19** Éviter la collecte injustifiée de données personnelles.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : Pas de plaque, VIN ni numéro de série ; 500 m masqués au départ et à l'arrivée (`android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TraceGuard.kt`). Suite : rien. Modules : telemetry.
- [ ] **27.20** Mettre en place des mécanismes de suppression fiables.
  - État : **Validé sur émulateur** (partie serveur en service). Constat : Effacement prouvé avec un testeur jetable. Reste : Répétition complète avec le compte pilote à jouer. Suite : essai émulateur. Nature : redondante avec 26.18. Modules : telemetry, testers.

## 28. Confidentialité et conformité

- [ ] **28.1** Finaliser la politique de confidentialité.
  - État : **En service**. Constat : En ligne, sans passage « à valider » (relu le 25/12). Reste : Guillaume doit confirmer l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation. Suite : geste ou décision de Guillaume. Modules : site.
- [ ] **28.2** Finaliser les conditions d'utilisation.
  - État : **En service**. Constat : En ligne, sans passage « à valider » (relu le 25/12). Reste : Guillaume doit confirmer l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation. Suite : geste ou décision de Guillaume. Modules : site.
- [x] **28.3** Documenter les données collectées.
  - État : **En service**. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`. Suite : rien. Modules : testers, telemetry.
- [x] **28.4** Documenter leur finalité.
  - État : **En service**. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`. Suite : rien. Modules : testers, telemetry.
- [x] **28.5** Documenter leur durée de conservation.
  - État : **En service**. Preuve : Politique et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md`. Suite : rien. Modules : testers, telemetry.
- [x] **28.6** Déterminer la base légale des signalements.
  - État : **En service**. Preuve : Consentement : case jamais cochée d'avance, refus du serveur sans elle, écrit sur la page en ligne des testeurs. Suite : rien. Modules : testers, telemetry.
- [x] **28.7** Permettre le retrait du consentement.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : `android/app/src/main/java/fr/hexoria/volt/app/testers/VoltTesterActivity.kt`. Suite : rien. Nature : redondante avec 26.17. Modules : testers, telemetry.
- [x] **28.8** Permettre la suppression des données.
  - État : **Validé sur émulateur** (partie serveur en service). Preuve : Testeur jetable vraiment effacé, rien ne restait. À savoir : Répétition complète avec le compte pilote à faire. Suite : rien. Nature : redondante avec 26.18. Modules : testers, telemetry.
- [ ] **28.9** Corriger les suppressions interrompues.
  - État : **Testé automatiquement** (partie serveur en service). Preuve : Demande gardée et rejouée (`android/app/src/main/java/fr/hexoria/volt/app/testers/VoltDataDeletion.kt`). Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : testers, telemetry.
- [ ] **28.10** Gérer les réponses serveur perdues pendant une suppression.
  - État : **Testé automatiquement**. Constat : Rejeu sans double effet, vérifié par tests. Reste : Prouvé par des tests automatiques seulement, à voir dans l'application. Suite : essai émulateur. Modules : testers, telemetry.
- [x] **28.11** Fournir un moyen de contact.
  - État : **En service**. Preuve : Adresse affichée sur le site. Suite : rien. Modules : site.
- [ ] **28.12** Vérifier la conformité du site et de l'application.
  - État : **En service**. Constat : Pages et app alignées ; relevé réseau sur émulateur : seuls le serveur VoltNav et la météo (api.met.no) sont contactés, données de recherche non mesurées. Reste : Capture réseau avec et sans accord à faire. Suite : essai émulateur. Modules : site.
- [ ] **28.13** Vérifier les déclarations de sécurité des données Google Play.
  - État : **En développement**. Preuve : Réponses et fichier CSV rédigés (`tools/volt/play_data_safety.py`). Reste : Non soumis ; capture réseau avec et sans accord à faire. Suite : essai émulateur. Modules : updates.
- [x] **28.14** Respecter les licences des cartes et composants utilisés.
  - État : **Compilé**. Preuve : `docs/volt/licenses`, mentions dans « À propos ». Suite : rien. Modules : delivery.
- [x] **28.15** Ne pas présenter comme anonyme une donnée simplement pseudonymisée.
  - État : **En service**. Preuve : Le mot « pseudonyme » est utilisé, pas « anonyme ». Suite : rien. Modules : testers, telemetry.

## 29. Infrastructure serveur et VPS

- [x] **29.1** Héberger les services VoltNav sur ton VPS IONOS.
  - État : **En service**. Preuve : Services sur le VPS. Suite : rien. Modules : delivery.
- [x] **29.2** Séparer les différents services Docker.
  - État : **En service**. Preuve : Un conteneur par service. Suite : rien. Modules : delivery.
- [x] **29.3** Héberger le service de télémétrie.
  - État : **En service**. Preuve : En service. Suite : rien. Nature : redondante avec 27.1. Modules : delivery, telemetry.
- [x] **29.4** Héberger le service de gestion des testeurs.
  - État : **En service**. Preuve : En service, sur invitation. Suite : rien. Nature : redondante avec 26.2. Modules : delivery, testers.
- [x] **29.5** Héberger le service de cartes.
  - État : **En service**. Preuve : En service. Suite : rien. Nature : redondante avec 14.3. Modules : delivery, maps.
- [ ] **29.6** Héberger le service de recherche et de données.
  - État : **En service**. Constat : Données de recherche servies. Reste : Service de recherche en ligne soumis à l'accord de Guillaume. Suite : geste ou décision de Guillaume. Modules : delivery, search.
- [x] **29.7** Héberger le service de trafic.
  - État : **En service**. Preuve : Relais Bison Futé en service depuis le 22/12. À savoir : État non recontrôlé le 25/12. Suite : rien. Nature : redondante avec 3.3. Modules : delivery, routing.
- [ ] **29.8** Héberger le service de mises à jour.
  - État : **En service**. Constat : Emplacement prêt. Reste : Aucune mise à jour publiée. Suite : geste ou décision de Guillaume. Modules : delivery, updates.
- [x] **29.9** Héberger le site vitrine.
  - État : **En service**. Preuve : Contrôlé en ligne le 25/12. Suite : rien. Modules : delivery, site.
- [ ] **29.10** Optimiser les ressources du VPS.
  - État : **En développement**. Constat : Limites de mémoire par service. Reste : Pas de bilan de charge. Suite : développement. Modules : delivery.
- [x] **29.11** Mettre en cache les données externes.
  - État : **En service**. Preuve : Trafic et prix gardés par le relais. Suite : rien. Modules : delivery.
- [ ] **29.12** Automatiser les actualisations.
  - État : **En service**. Constat : Prix chaque heure, trafic en continu ; lieux par la chaîne mensuelle de 13.1. Reste : Cartes fabriquées à la main ; programmation sur accord de Guillaume. Suite : geste ou décision de Guillaume. Modules : delivery.
- [ ] **29.13** Surveiller la disponibilité des services.
  - État : **En développement**. Constat : Contrôle de la sauvegarde chaque jour. Reste : Aucune surveillance continue de disponibilité. Suite : développement. Modules : delivery.
- [ ] **29.14** Surveiller les erreurs.
  - État : **En développement**. Constat : Journaux lisibles. Reste : Aucune alerte d'erreur automatique. Suite : développement. Modules : delivery.
- [ ] **29.15** Limiter la taille des journaux Docker.
  - État : **En développement**. Constat : Limites écrites pour cartes, trafic, testeurs et télémétrie. Reste : Site et mises à jour : conteneurs à recréer, accord de Guillaume. Suite : geste ou décision de Guillaume. Modules : delivery.
- [ ] **29.16** Mettre en place une rotation des journaux.
  - État : **En développement**. Constat : Limites écrites pour cartes, trafic, testeurs et télémétrie. Reste : Site et mises à jour : conteneurs à recréer, accord de Guillaume. Suite : geste ou décision de Guillaume. Nature : redondante avec 29.15. Modules : delivery.
- [ ] **29.17** Appliquer la politique de conservation des données.
  - État : **En service**. Constat : Purge horaire de la télémétrie, purge des sauvegardes à 12 jours. Reste : Première vraie purge à contrôler. Suite : essai téléphone. Nature : redondante avec 27.17. Modules : delivery, telemetry.
- [x] **29.18** Sécuriser les accès.
  - État : **En service**. Preuve : Accès par invitation, administration non publique. Suite : rien. Modules : delivery.
- [x] **29.19** Ne pas perturber Hexoria et Brindille.
  - État : **En service**. Preuve : Autres sites non touchés lors de chaque mise en service. Suite : rien. Modules : delivery.
- [x] **29.20** Mettre en place les sauvegardes Restic vers ton NAS.
  - État : **En service**. Preuve : Chaque nuit depuis le 23/12, chiffrée. À savoir : Réception de l'e-mail d'alerte à confirmer par Guillaume. Suite : rien. Modules : delivery.
- [x] **29.21** Séparer les sauvegardes VoltNav des autres sauvegardes.
  - État : **En service**. Preuve : Dépôt réservé à VoltNav. Suite : rien. Modules : delivery.
- [x] **29.22** Vérifier la possibilité de restauration.
  - État : **En service**. Preuve : Restauration réussie une fois le 23/12, contrôles compris. Suite : rien. Modules : delivery.
- [x] **29.23** Tester les comportements en cas d'indisponibilité du VPS.
  - État : **Validé sur émulateur**. Preuve : Serveur injoignable et mode avion joués : les dernières données connues restent, avec un message clair (candidate 95114c52). Reste : Deux écarts des téléchargements hors ligne, corrigés (PR 236), à rejouer. Suite : essai émulateur. Modules : delivery.

## 30. Site Internet VoltNav

- [x] **30.1** Disposer d'un véritable site de présentation.
  - État : **En service**. Preuve : Site en ligne. Suite : rien. Modules : site.
- [x] **30.2** Présenter l'identité de VoltNav.
  - État : **En service**. Preuve : Site en ligne. Suite : rien. Modules : site.
- [x] **30.3** Présenter les fonctionnalités électriques.
  - État : **En service**. Preuve : Site en ligne. Suite : rien. Modules : site.
- [ ] **30.4** Présenter les fonctionnalités thermiques.
  - État : **Codé mais non intégré**. Preuve : trois fiches essence, diesel et hybrides écrites sur la branche du site (`a56250cb`), avec la mention qu'aucun vrai véhicule n'a été essayé. Reste : Mise en ligne avec l'accord de Guillaume. Suite : geste ou décision de Guillaume. Modules : site.
- [x] **30.5** Présenter les avantages du fonctionnement hors connexion.
  - État : **En service**. Preuve : Accent mis sur l'électrique. Suite : rien. Modules : site.
- [x] **30.6** Présenter les fonctionnalités de navigation intelligente.
  - État : **En service**. Preuve : Accent mis sur l'électrique. Suite : rien. Modules : site.
- [ ] **30.7** Présenter les captures de l'application.
  - État : **En service**. Constat : Démonstration et visuels. Reste : Captures de la 6.1 à mettre. Suite : développement. Modules : site.
- [x] **30.8** Proposer l'accès au programme de testeurs.
  - État : **En service**. Preuve : Page testeurs. Suite : rien. Modules : site, testers.
- [x] **30.9** Gérer les liens d'invitation.
  - État : **En service**. Preuve : Page d'invitation. Suite : rien. Nature : redondante avec 26.3. Modules : site, testers.
- [ ] **30.10** Proposer les informations de téléchargement.
  - État : **En service**. Constat : Page des versions. Reste : Lien Google Play absent tant que rien n'est déposé. Suite : geste ou décision de Guillaume. Modules : site.
- [x] **30.11** Présenter la politique de confidentialité.
  - État : **En service**. Preuve : En ligne. Suite : rien. Nature : redondante avec 28.1. Modules : site.
- [x] **30.12** Présenter les conditions d'utilisation.
  - État : **En service**. Preuve : En ligne. Suite : rien. Nature : redondante avec 28.2. Modules : site.
- [x] **30.13** Présenter les modalités de suppression des données.
  - État : **En service**. Preuve : En ligne. Suite : rien. Modules : site.
- [ ] **30.14** Synchroniser l'ouverture du site et du programme de testeurs.
  - État : **En service**. Constat : Pages et serveur prêts. Reste : Ouverture réelle après Google Play. Suite : geste ou décision de Guillaume. Modules : site, testers.
- [x] **30.15** Ne pas présenter des fonctionnalités non validées comme pleinement opérationnelles.
  - État : **En service**. Preuve : Limites dites sur le site. À savoir : À relire à la sortie de la 6.1. Suite : rien. Modules : site.

## 31. Mises à jour et Google Play

- [x] **31.1** Mettre en place une gestion propre des versions.
  - État : **Compilé**. Preuve : Numéros croissants contrôlés (`tools/volt/release_guard.py`). Suite : rien. Modules : updates.
- [x] **31.2** Identifier précisément les builds distribués.
  - État : **Compilé**. Preuve : Commit, numéro et empreinte (`docs/volt/RELEASES.md`). Suite : rien. Modules : updates.
- [ ] **31.3** Permettre les mises à jour des testeurs.
  - État : **En développement**. Constat : Google Play ou canal privé. Reste : Aucun testeur mis à jour réellement. Suite : geste ou décision de Guillaume. Modules : updates.
- [ ] **31.4** Mettre en place les mises à jour privées lorsque nécessaires.
  - État : **Testé automatiquement**. Preuve : `android/app/src/main/java/fr/hexoria/volt/app/update/UpdateInstaller.kt`. Reste : Jamais publiée ni essayée de bout en bout. Suite : geste ou décision de Guillaume. Modules : updates.
- [ ] **31.5** Préparer les signatures Android définitives.
  - État : **En développement**. Constat : Clé d'envoi Google Play créée par Guillaume. Reste : Clé de signature Google au premier dépôt ; bascule des APK privées non faite. Suite : geste ou décision de Guillaume. Modules : updates.
- [ ] **31.6** Éviter les incompatibilités de signature entre versions.
  - État : **Compilé**. Constat : Versions privée et Google Play côte à côte, certificats contrôlés. Reste : Passage des APK privées à la clé définitive. Suite : geste ou décision de Guillaume. Modules : updates.
- [x] **31.7** Générer les bundles AAB.
  - État : **Compilé**. Preuve : `tools/volt/play_bundle.py`. À savoir : Dernier fichier périmé : à refaire sur la version finale. Suite : rien. Modules : updates.
- [ ] **31.8** Préparer la fiche Google Play.
  - État : **Document livré**. Preuve : Fiche, icône carrée et image de présentation (PR 190). Reste : Relecture de Guillaume. Suite : geste ou décision de Guillaume. Modules : updates, site.
- [ ] **31.9** Préparer les captures d'écran.
  - État : **En développement**. Preuve : liste de 8 captures et règles de prise de vue dans la PR 190. Reste : Captures à prendre sur la version finale. Suite : développement. Modules : updates, site.
- [ ] **31.10** Préparer les descriptions.
  - État : **Document livré**. Preuve : Descriptions courte et complète écrites (PR 190). Reste : Relecture de Guillaume. Suite : geste ou décision de Guillaume. Modules : updates, site.
- [ ] **31.11** Vérifier les exigences de confidentialité.
  - État : **En développement**. Preuve : Audit P1 à P7 traité (`docs/volt/AUDIT_CONFIDENTIALITE_PLAY.md`). Reste : Capture réseau, puis envoi du formulaire. Suite : essai émulateur. Nature : redondante avec 28.13. Modules : updates.
- [x] **31.12** Vérifier les autorisations Android.
  - État : **Compilé**. Preuve : `docs/volt/PLAY_INTERNAL_TEST_PREP.md`, contrôle automatique du bundle. Suite : rien. Modules : updates.
- [ ] **31.13** Vérifier la compatibilité des versions Android prises en charge.
  - État : **Compilé**. Constat : Android 6 et suivants déclarés. Tests rejoués en simulant Android 6 et 9, sans défaut de l'application. Android 17 et Android 13 essayés sur émulateur. Reste : Android 8 et 10. Suite : essai émulateur. Modules : updates.
- [ ] **31.14** Publier l'Alpha 6.1 sur le canal de test interne Google Play.
  - État : **Bloqué**. Constat : Rien de déposé. Reste : Dépôt par Guillaume. Suite : geste ou décision de Guillaume. Modules : updates.
- [ ] **31.15** Permettre aux testeurs d'installer et de mettre à jour VoltNav simplement.
  - État : **Bloqué**. Constat : Rien de déposé. Reste : Dépôt par Guillaume. Suite : geste ou décision de Guillaume. Modules : updates.
- [x] **31.16** Préserver les données et réglages lors d'une mise à jour.
  - État : **Validé sur émulateur**. Preuve : Alpha 5 → 6.1 sur émulateur et en CI. À savoir : S26 à faire. Suite : rien. Nature : redondante avec 25.16. Modules : updates.
- [ ] **31.17** Prévoir une procédure de correction rapide en cas de version défectueuse.
  - État : **Document livré**. Preuve : Procédure écrite (`docs/volt/PLAY_INTERNAL_TEST_PREP.md`). Reste : Jamais essayée. Suite : geste ou décision de Guillaume. Modules : updates.

## 32. Tests et qualité générale

- [ ] **32.1** Réunir tous les chantiers dans une branche cohérente.
  - État : **Compilé**. Preuve : Branche `claude/voltnav-61-candidate`, iPhone et vue 3D des sorties compris (PR 88, 246, 250, 252). Reste : Dernières demandes du 27/12 (PR 271, 272). Suite : développement. Modules : delivery.
- [ ] **32.2** Éviter les fonctionnalités développées mais jamais intégrées.
  - État : **Compilé**. Constat : Points codés mais non branchés listés ici (2.1, 3.7, 12.3, 22.1). Reste : À brancher ou à retirer. Suite : développement. Modules : delivery.
- [x] **32.3** Vérifier les conflits entre PR.
  - État : **Compilé**. Preuve : Un seul fil intègre, conflits réglés à chaque fusion. Suite : rien. Modules : delivery.
- [ ] **32.4** Vérifier les régressions après fusion.
  - État : **Validé sur émulateur**. Constat : Campagne puis rejeux. Reste : Rejeu des dernières fusions en cours. Suite : essai émulateur. Modules : delivery.
- [x] **32.5** Compiler l'application Android complète.
  - État : **Validé sur émulateur**. Preuve : Compilée à chaque version candidate. Suite : rien. Modules : delivery.
- [x] **32.6** Vérifier la compilation native C++.
  - État : **Validé sur émulateur**. Preuve : Compilée pour arm64 et x86_64. À savoir : Les tests C++ ne tournent pas dans la CI. Suite : rien. Modules : engine, delivery.
- [ ] **32.7** Vérifier les APK ARM64.
  - État : **Compilé**. Constat : APK arm64 compilées. Reste : La 6.1 n'a jamais été lancée sur un téléphone. Suite : essai téléphone. Modules : delivery.
- [ ] **32.8** Vérifier les bundles Google Play.
  - État : **En développement**. Constat : Contrôle automatique prêt. Reste : À refaire sur la version finale. Suite : geste ou décision de Guillaume. Nature : redondante avec 31.7. Modules : delivery.
- [ ] **32.9** Tester les anciennes versions Android.
  - État : **En développement**. Constat : Android 13, installation neuve sur émulateur : premier lancement, borne la plus proche, recherche, trajet avec un arrêt, guidage, notifications refusées et retour arrière fonctionnent (candidate c155733c). Reste : Premier téléchargement à corriger (14.10) ; Android 8 et 10 à essayer. Suite : essai émulateur. Modules : delivery.
- [x] **32.10** Corriger les crashs.
  - État : **Validé sur émulateur**. Preuve : Plantages connus corrigés, aucun ouvert à la dernière campagne. À savoir : Téléphone à surveiller. Suite : rien. Modules : delivery.
- [x] **32.11** Tester les installations neuves.
  - État : **Validé sur émulateur**. Preuve : Installation neuve vue. À savoir : Pas depuis Google Play. Suite : rien. Modules : testers.
- [x] **32.12** Tester les mises à jour depuis les anciennes Alpha.
  - État : **Validé sur émulateur**. Preuve : Alpha 5 → 6.1. Suite : rien. Nature : redondante avec 31.16. Modules : updates.
- [ ] **32.13** Tester les inscriptions.
  - État : **Validé sur émulateur**. Constat : Vu avec une invitation jetable. Reste : Nouveau passage complet à faire sur la dernière candidate. Suite : essai émulateur. Modules : testers.
- [x] **32.14** Tester les téléchargements interrompus.
  - État : **Validé sur émulateur**. Preuve : Wi-Fi coupé, app tuée, disque presque plein. Suite : rien. Modules : maps.
- [ ] **32.15** Tester les recherches en ligne et hors ligne.
  - État : **Validé sur émulateur**. Constat : Hors ligne : oui. Reste : En ligne : coupée. Suite : essai téléphone. Modules : search.
- [x] **32.16** Tester les itinéraires courts et longs.
  - État : **Validé sur émulateur**. Preuve : Trajets de quelques kilomètres à plus de 80 km, et longs trajets au banc. Suite : rien. Modules : routing.
- [ ] **32.17** Tester les itinéraires transfrontaliers.
  - État : **Testé automatiquement** (mesuré au banc). Constat : Banc seulement. Reste : Un trajet Lille-Bruxelles sur émulateur, avec les cartes refaites de 14.13. Suite : développement. Modules : routing, maps.
- [x] **32.18** Tester les véhicules électriques.
  - État : **Validé sur émulateur**. Preuve : e-208 et Kona. À savoir : En voiture : non. Suite : rien. Modules : energy, vehicle.
- [ ] **32.19** Tester les véhicules thermiques.
  - État : **Validé sur émulateur**. Constat : Risque de panne sèche. Reste : Aucun vrai véhicule. Suite : essai téléphone. Modules : fuel, vehicle.
- [ ] **32.20** Tester les véhicules hybrides rechargeables.
  - État : **En développement**. Constat : Préparation, comparaison des itinéraires et guidage vus sur émulateur avec une hybride rechargeable (candidates 052d7cbb et c155733c). Reste : Saisie du véhicule et trajet complet à faire. Suite : essai émulateur. Modules : fuel, vehicle.
- [ ] **32.21** Tester le fonctionnement avec et sans OBD2.
  - État : **Validé sur émulateur**. Constat : Avec simulateur et sans boîtier. Reste : Vrai boîtier avec la 6.1. Suite : essai voiture. Modules : obd, vehicle.
- [x] **32.22** Tester les arrêts de recharge.
  - État : **Validé sur émulateur**. Preuve : Plan, remplacement, retrait, charge interrompue. Suite : rien. Modules : charge.
- [x] **32.23** Tester les reprises de navigation.
  - État : **Validé sur émulateur**. Preuve : 7 cas, plus deux arrêts forcés. Suite : rien. Modules : trip.
- [x] **32.24** Tester les changements d'orientation.
  - État : **Validé sur émulateur**. Preuve : Écrans et trajet. Suite : rien. Modules : ui.
- [x] **32.25** Tester les pertes de GPS.
  - État : **Validé sur émulateur**. Preuve : Perte puis retour. Suite : rien. Modules : navigation.
- [x] **32.26** Tester les pertes de connexion Internet.
  - État : **Validé sur émulateur**. Preuve : 15 minutes sans Wi-Fi, 0 octet mobile. Suite : rien. Modules : search, maps, telemetry.
- [ ] **32.27** Tester les performances graphiques.
  - État : **Bloqué**. Constat : Aucune mesure utile : l'émulateur n'a pas de carte graphique. Reste : S26. Suite : essai téléphone. Modules : map.
- [ ] **32.28** Tester la consommation de mémoire.
  - État : **Non commencé**. Constat : Rien de mesuré. Reste : S26. Suite : essai téléphone. Modules : map.
- [x] **32.29** Tester sur émulateur.
  - État : **Validé sur émulateur**. Preuve : Niveaux A et B joués ; Android 17. À savoir : Niveau C et rejeux en cours. Suite : essai émulateur. Modules : delivery.
- [ ] **32.30** Tester sur ton Samsung Galaxy S26 Ultra.
  - État : **Bloqué**. Constat : Rien de la 6.1. Reste : Guillaume. Suite : geste ou décision de Guillaume. Modules : delivery.
- [ ] **32.31** Tester dans ta e-208.
  - État : **Bloqué**. Constat : Rien de la 6.1. Reste : Guillaume. Suite : essai voiture. Modules : energy, obd, navigation.
- [ ] **32.32** Tester Android Auto en conditions réelles.
  - État : **Bloqué**. Constat : Rien de la 6.1. Reste : Guillaume. Suite : essai voiture. Nature : redondante avec 21.16. Modules : auto.
- [ ] **32.33** Vérifier la suppression des données.
  - État : **Validé sur émulateur** (partie serveur en service). Constat : Testeur jetable effacé, 0 reste. Reste : Répétition en 9 étapes avec le compte pilote à jouer. Suite : essai émulateur. Nature : redondante avec 26.18. Modules : testers, telemetry.
- [ ] **32.34** Vérifier les services serveur.
  - État : **En service**. Constat : Contrôles externes le 24/12, pages revues le 25/12. Reste : Trafic et purge à recontrôler. Suite : essai émulateur. Modules : delivery.
- [x] **32.35** Effectuer une contre-expertise indépendante du code.
  - État : **Document livré**. Preuve : Contre-expertises d'Astra du 15 au 24/12, suivies plus bas. À savoir : Celle de la version finale reste à demander. Suite : rien. Modules : delivery.
- [x] **32.36** Documenter les défauts P0, P1 et P2.
  - État : **Document livré**. Preuve : Revues du 25/12 et partie « Audits » de ce fichier. Suite : rien. Modules : delivery.
- [x] **32.37** Distinguer ce qui est codé, intégré, compilé et réellement testé.
  - État : **Document livré**. Preuve : Ce fichier. À savoir : À tenir à jour. Suite : rien. Modules : delivery.
- [x] **32.38** Ne pas considérer une fonctionnalité comme validée uniquement parce que ses tests unitaires passent.
  - État : **Document livré**. Preuve : Règle appliquée ici aux fonctions ; les calculs cochés sur tests seuls le disent. Suite : rien. Modules : delivery.

## 33. Fonctionnalités évoquées pour plus tard

Ces idées avaient également été discutées, mais je ne les considère pas comme des obligations bloquantes pour la 6.1, faute d'engagement explicite sur cette version.

- [ ] **33.1** Planifier des pauses repas sur les longs trajets.
  - État : **Testé automatiquement**. Preuve : Pause repas intégrée pour une voiture électrique et un trajet avec recharge (PR 272). Reste : Trajet sans recharge et voiture thermique codés dans la PR 294, gardée hors de la livraison du matin faute d'essai sur émulateur ; iPhone non fait. Suite : essai émulateur. Modules : trip.
- [ ] **33.2** Détecter les horaires habituels de déjeuner et de dîner.
  - État : **Codé mais non intégré**. Preuve : Fenêtres fixes intégrées (PR 272), heures réglables par le conducteur codées (PR 294). Reste : À voir sur émulateur, puis à intégrer. Suite : essai émulateur. Modules : trip.
- [ ] **33.3** Demander si l'utilisateur souhaite prévoir une pause.
  - État : **Testé automatiquement**. Preuve : Question « Manger pendant la recharge ? » parmi les questions rapides, une à la fois, avec « Passer » (PR 276, 305). Reste : La question du repas à voir sur émulateur ; celles de la batterie et du départ y ont été vues. Suite : essai émulateur. Modules : trip.
- [ ] **33.4** Choisir entre fast-food, restaurant ou commerce alimentaire.
  - État : **Testé automatiquement**. Preuve : Restauration rapide, restaurant, boulangerie ou courses, à cumuler (PR 272). Reste : Rien vu sur émulateur. Suite : essai émulateur. Modules : trip.
- [ ] **33.5** Permettre de sélectionner une enseigne précise, comme Burger King.
  - État : **Codé mais non intégré**. Preuve : Enseigne préférée, avec un autre lieu quand aucun ne convient (PR 294). Reste : À voir sur émulateur, puis à intégrer. Suite : essai émulateur. Modules : trip.
- [ ] **33.6** Combiner une pause repas avec une recharge.
  - État : **Testé automatiquement**. Preuve : Le repas se prend pendant une recharge, sans allonger le trajet de plus de 15 minutes hors repas (PR 272). Reste : Rien vu sur émulateur. Suite : essai émulateur. Modules : trip, charge.
- [ ] **33.7** Optimiser les pauses selon le temps total de trajet.
  - État : **Testé automatiquement**. Preuve : La durée de l'arrêt est la plus longue de la recharge ou du repas, jamais leur somme (PR 272). Reste : Rien vu sur émulateur. Suite : essai émulateur. Modules : trip.
- [ ] **33.8** Approfondir les itinéraires touristiques et panoramiques.
  - État : **Reporté**. Justification : Le texte d'origine la place après la 6.1 ; l'étude 2.9 reste à faire dans la 6.1. Suite : après la 6.1. Nature : prévue pour plus tard, redondante avec 2.9. Modules : routing.
- [ ] **33.9** Déployer les mises à jour différentielles des cartes.
  - État : **Reporté**. Justification : L'étude demandée est faite (14.22). Le chantier touche la fabrication, le serveur et l'app ; le texte d'origine demande de ne pas en faire un blocage. Suite : après la 6.1. Nature : prévue pour plus tard, suite de 14.22. Modules : maps.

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

197 points : 97 faits, 33 corrigés mais à voir, 61 ouverts, 3 en attente de Guillaume, 3 sans objet.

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
  - Ouvert. Flèches de voies et destinations affichées à l'approche, quand la carte les donne. Reste : La vue d'embranchement en 3D est codée dans la PR 246, pas intégrée, vue en rendu sur ordinateur seulement.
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
  - Corrigé, à voir. 420 longs trajets calculés au banc, 390 aboutis contre 386 pour la 4.5.1. Reste : À voir sur émulateur.
- [ ] **D4** Borne inatteignable écartée au lieu de déclarer le trajet impossible
  - Corrigé, à voir. Au banc, les 420 longs trajets aboutissent avec le correctif du routeur (PR 211), 390 sans lui. Reste : À voir sur émulateur.
- [ ] **D5** Réserve d'arrivée unique, dernière recharge gardée si utile
  - Corrigé, à voir. Au banc, aucune arrivée au-dessus de 20 % après une recharge. Reste : À voir sur émulateur.
- [x] **D6** Écart d'un demi-point toléré, sans marge gonflée
  - Fait. Rejoué sur 60 cas.
- [ ] **D7** Nouveau calcul sur la route réelle quand elle diffère
  - Corrigé, à voir. Au banc, les 420 longs trajets aboutissent avec le correctif du routeur (PR 211), 390 sans lui. Reste : À voir sur émulateur.
- [ ] **D8** Comparaison avant et après sur les longs trajets, surcoût de calcul, recharges inutiles
  - Corrigé, à voir. Comparaison faite au banc : +1,5 min en moyenne, 19 trajets sur 386 gagnent un arrêt (`docs/volt/reviews/PLANNER_AUDIT.md`). Reste : À voir sur émulateur.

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
  - Ouvert. Liste par motorisation dans `android/libs/ev/src/main/java/fr/hexoria/volt/ev/refuel/RefuelAdvisor.kt`. Reste : Choix du carburant ajouté dans le garage (PR 191), à voir sur émulateur. Règle retenue : jamais de SP95 pour une voiture au SP98 ; E85 et GPL vers l'essence seulement en risque de panne.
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
  - Ouvert. Calcul prêt. Reste : Pas vu sur émulateur ; ajouté au choix « Un autre véhicule » (PR 191).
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

### 27/12 : retours du soir sur le S26

- [ ] **V1** Application pour la voiture seulement : plus rien pour le vélo ni la marche
  - Corrigé, à voir. Trace, style plein air, randonnée, vélo et métro retirés (PR 267 et 270), tests automatiques et démarrage sur émulateur. Les traces déjà sauvées restent lisibles et exportables. Reste : Écrans à voir sur émulateur puis sur le S26.
- [ ] **V2** « Mes trajets » : enregistrer un vrai trajet en voiture et le rouvrir prêt à partir
  - Corrigé, à voir. `android/libs/ev/src/main/java/fr/hexoria/volt/ev/trip/SavedTrips.kt` garde départ, arrivée, étapes, bornes choisies, zones évitées, voiture et heure de départ choisie (PR 295) ; liste à un geste depuis l'accueil et le menu. Testé automatiquement. Reste : Parcours complet à voir sur émulateur.
- [ ] **V3** Aucun mot coupé dans les boutons de la fiche de lieu
  - Corrigé, à voir. `VoltPlaceActionBar` mesure les mots, testé de 320 à 480 dp et jusqu'à 200 %. Reste : À voir sur le S26.
- [ ] **V4** « Mes véhicules » redessiné : carte de la voiture, autonomie, jauge, changement en un geste
  - Corrigé, à voir. `android/app/src/main/java/fr/hexoria/volt/app/VoltGarageCard.kt`, testé et dessiné en clair, en sombre, à 200 %, électrique, essence et hybride. Les fenêtres de choix, d'ajout et de suppression du véhicule restent ouvertes quand le téléphone passe en sombre (défaut vu sur émulateur, testé automatiquement, à rejouer). Reste : À voir sur émulateur puis sur le S26.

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
  - Ouvert. Adresses de 94 départements et lieux détaillés de 36 départements en service. Reste : Dernier lot à publier, accord donné le 25/12.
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
- Donner son accord pour publier les cartes régénérées avec les radars, quand elles seront prêtes.
- Signer et déposer la première version sur Google Play. L'empreinte donnée par Google débloque les liens d'invitation.
- Choisir la phrase de l'écran de démarrage.
- Confirmer la réception de l'e-mail d'alerte de la sauvegarde.
- Accepter le remplacement de l'ancien accès de test et la recréation de deux conteneurs avec une limite de journaux.
- Confirmer dans les pages légales l'identité de l'entreprise, l'hébergeur, la durée de la copie chiffrée et trois clauses des conditions d'utilisation.
- Accepter la mise en ligne des fiches essence, diesel et hybrides du site.
