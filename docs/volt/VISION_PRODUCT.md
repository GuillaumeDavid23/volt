# VoltNav : vision produit

Document de référence, écrit le 16/12/2026 à partir de la note de Guillaume « Vision produit, architecture et lancement de l'Alpha 3 ». Le plan d'exécution est dans [`ALPHA3_PLAN.md`](ALPHA3_PLAN.md) ; l'état réel de chaque fonction dans [`ROADMAP.md`](ROADMAP.md).

## 1. Promesse

> Un GPS qui comprend votre véhicule, votre trajet, votre budget et vos préférences, sans vous demander de connaissances techniques.

VoltNav doit permettre de **choisir intelligemment son trajet**, pas seulement d'aller de A à B : durée réelle (recharges comprises), coût réel (énergie, recharges, péages) et confort, expliqués en une phrase.

Cible : électrique d'abord (c'est là que la différence est la plus forte), puis thermique, hybride et hybride rechargeable avec le même modèle de véhicule ; utilitaires et camping-cars progressivement, quand les données de gabarit existent (aujourd'hui elles n'existent pas dans nos cartes, voir §5).

## 2. Principes : exigences, pas recommandations

Chaque PR est relue contre cette liste. Un écart doit être écrit et justifié dans la PR.

| # | Exigence | Comment on la vérifie |
|---|---|---|
| P1 | La complexité reste dans les moteurs, jamais dans l'interface | parcours du §6 en moins de 5 gestes ; aucun terme technique (kWh, PID, SoC) hors section « Avancé » |
| P2 | Utilisable sans documentation | tests « première ouverture » (§7 du plan) |
| P3 | Aucune connaissance automobile nécessaire | tout ce qui peut être prérempli l'est, avec sa provenance |
| P4 | L'OBD2 enrichit, n'est jamais obligatoire | chaque scénario de test existe en version « sans OBD2 » |
| P5 | Le hors ligne reste un pilier | scénario 13 (sans réseau) obligatoire pour toute fonction connectée |
| P6 | Le connecté enrichit sans rendre le GPS inutilisable hors connexion | aucun appel réseau sur le chemin du calcul d'itinéraire |
| P7 | Une estimation n'est jamais présentée comme une mesure | type `Provenance` porté par chaque valeur (`libs/ev/garage/Provenance.kt`) ; « ≈ » et libellé « estimé » à l'écran |
| P8 | Une valeur inconnue n'est jamais remplacée par zéro ou par une supposition | type `Money.Unknown`, `TollEstimate.Unknown` : un tarif inconnu n'est jamais gratuit |
| P9 | Confidentialité par défaut | rien ne quitte le téléphone sans action explicite ; historique local, effaçable, exportable |
| P10 | Performances et stabilité avant les fonctions | mesures avant/après sur chaque PR qui touche démarrage, recherche, calcul ou carte |
| P11 | Moderne, cohérente, utilisable d'une main à l'arrêt | design system VoltNav ; interactions complexes seulement à l'arrêt |
| P12 | Android Auto pensé dès la conception | chaque écran du parcours a son équivalent ou sa raison d'être absent dans Android Auto |
| P13 | Moteurs portables vers iOS et CarPlay | logique dans `android/libs/ev` (Kotlin sans Android, prêt pour KMP) ou C++ `libs/` ; formats de fichiers neutres et versionnés |
| P14 | Aucun service payant ni dépendance commerciale obligatoire sans validation | licences compatibles avec une version payante : pas de GPL, pas de NC |

## 3. Benchmark des références (sources consultées le 16/12/2026)

Le but n'est pas de copier : on note ce que chaque référence fait bien, ce qu'on lui reproche, et ce que VoltNav en retient.

| Référence | Ce qu'elle fait bien (constaté) | Défaut ou limite | Ce que VoltNav retient |
|---|---|---|---|
| **Waze** | Signalements vocaux « conversationnels » envoyés aux éditeurs de carte ; mode « moins bavard » qui garde les alertes de danger et de manœuvre ; itinéraires personnalisés selon l'historique de trajets ; recherche de destination en langage naturel par Gemini, en bêta ([TechCrunch, 13/07/2026](https://techcrunch.com/2026/07/13/waze-adds-new-ai-powered-features-and-customization-updates/), [blog Google](https://blog.google/waze/conversational-reporting-waze/)) | Détours par de petites routes pour quelques secondes (reproche de Guillaume, FB-004) ; dépend du serveur et des données de position des utilisateurs | Niveaux de verbosité (FB-026) ; signalement simple ; **pas** de reroutage opportuniste ; personnalisation locale, sans envoi de l'historique |
| **ABRP** | Fiche borne avec disponibilité en tête, filtres (vitesse, réseau, prise, carte de recharge), bulles d'arrêt avec durée de charge sur la carte, Live Activities recharge et conduite (ABRP 7.1, [12/05/2026](https://abetterrouteplanner.com/resources/article/2026-05-12_abrp-7-1)) | Interface dense, réglages techniques visibles ; fonctions avancées payantes ; peu orienté navigation quotidienne | Planification énergétique, durée de charge visible sur la carte, recharge suivie de bout en bout ; mais réglages techniques cachés en « Avancé » |
| **Tesla** | Trip Planner qui minimise conduite + recharge, durée de charge et énergie à l'arrivée par arrêt, « Set Arrival % », prédiction qui tient compte du vent, de la température et apprend ; disponibilité prévue des bornes ; reroutage si une borne tombe en panne ([manuel Model Y](https://www.tesla.com/ownersmanual/modely/en_eu/GUID-01F1A582-99D1-4933-B5FB-B2F0203FFE6F.html)) | Fermé au réseau et aux véhicules de la marque ; données du véhicule mesurées directement (avantage qu'on n'a pas sans OBD2) | Automatisation des arrêts, une seule phrase à la borne, niveau d'arrivée choisi ; **et** une incertitude affichée, puisque sans OBD2 on estime |
| **TomTom** | « Advanced Lane Guidance » : image de la voie à prendre aux sorties et embranchements, en écran partagé ou plein écran, désactivable, pas disponible partout ([manuel GO](https://download.tomtom.com/open/manuals/GO_52/html/en-us/AdvancedLaneGuidance-Splitscreen-PratoNav4.htm)) | Données propriétaires | Vue d'embranchement VoltNav dessinée **à partir des seules données OSM** (`destination`, `junction:ref`, `turn:lanes`) ; repli simplifié sinon, jamais de panneau inventé |
| **Google Maps** | Prévision du nombre de bornes libres à l'arrivée, par IA sur historique et temps réel, d'abord dans Android Auto et les voitures Google intégré ([TechCrunch, 19/11/2025](https://techcrunch.com/2025/11/19/google-maps-adds-gemini-powered-tips-section-ev-charger-availability-predictions-and-more/)) ; recherche de commerces | Dépend du compte Google et du réseau ; données non réutilisables | Recherche rapide et tolérante hors ligne (Places Engine) ; disponibilité des bornes affichée seulement quand la source est fiable, jamais prédite sans historique |
| **Organic Maps** | Hors ligne, rapide, sans pistage, OSM | Ergonomie datée, pas de logique véhicule, cartes servies par l'infrastructure d'OM (licence de données) | Socle conservé ; indépendance cartographique à construire avant toute diffusion publique |

Limites de ce benchmark : fonctions tirées de la documentation et de la presse, pas d'essai de chaque application en voiture. Les tests utilisateurs (§7 du plan) diront ce qui compte vraiment.

## 4. Où VoltNav peut vraiment se différencier

Pas sur tout. Sur ces cinq points, aucune référence ne fait l'ensemble :

1. **Coût réel complet et honnête** : énergie consommée (avec son origine : domicile, borne AC, borne DC), recharges, pertes, péages, en distinguant ce qui est consommé, ce qui est payé pendant le trajet et ce qui reste dans la batterie. ABRP et Tesla donnent la durée ; aucun ne compare « 33 minutes gagnées pour 19,60 € de plus » entre itinéraires avec péages.
2. **Électrique sans OBD2 qui reste crédible** : niveau saisi, estimation qui suit la route réellement parcourue, correction en un geste après recharge, incertitude affichée. La plupart des concurrents supposent une voiture connectée.
3. **Garage multi-motorisations** : le même trajet comparé entre la voiture électrique et la voiture thermique du foyer.
4. **Navigation calme** : pas de reroutage pour quelques secondes, alternatives réellement différentes, verbosité réglable.
5. **Hors ligne et confidentialité** : tout ce qui précède fonctionne sans réseau et sans compte.

À l'inverse, VoltNav ne gagnera pas à court terme sur le trafic communautaire (pas de base d'utilisateurs), la disponibilité prédite des bornes (pas d'historique) ni l'exhaustivité des commerces (OSM + packs Places).

## 5. Points où je propose autre chose que la note de départ

Guillaume a demandé une lecture critique. Voici les désaccords, chacun avec une proposition. **Arbitrage du 16/12/2026** : limitations 2 à 6 validées (catalogue au lieu de l'immatriculation, gabarit enregistré sans guidage promis, prédictif en étude, communauté en ligne reportée mais retours locaux gardés) ; point 1 refusé dans sa forme réduite : l'Alpha 3 couvre toute la boucle « préparer, rouler, recharger, payer », en jalons, sans sacrifier de fonction pour livrer vite (`ALPHA3_PLAN.md` §3).

1. **Périmètre de l'Alpha 3 trop large.** La priorité 1 compte onze chantiers, dont plusieurs dépendent de données qui n'existent pas encore (tarifs de péage nationaux, restrictions de gabarit, historique de trafic). Proposition : une Alpha 3 centrée sur une seule boucle complète, **« préparer, rouler, recharger, payer »**, pour l'électrique et le thermique : garage, niveau de batterie, plan de recharge, accompagnement à la borne, coût complet, comparaison des itinéraires. Le reste passe en Alpha 3.x ou 4 (détail au §3 du plan).
2. **Camping-cars et utilitaires.** Le modèle de véhicule les prévoit (gabarit, classe de péage), mais aucune restriction de hauteur ou de poids n'existe dans les cartes Organic Maps (étude FB-018, `ROUTING_ENGINE_REVIEW.md` §13). Promettre un itinéraire « camping-car » serait dangereux. Proposition : saisie du gabarit oui, mention « restrictions non vérifiées » systématique, itinéraire adapté seulement après génération de nos propres cartes.
3. **Identification par immatriculation.** Aucune source ouverte et gratuite connue en France (le SIV n'est pas ouvert ; les API existantes sont commerciales, non vérifié en détail). Proposition : écarter de l'Alpha 3 ; marque, modèle, année suffisent avec un catalogue.
4. **Trafic prédictif.** Aucune source historique ouverte plaçable dans la Somme et le Pas-de-Calais aujourd'hui (constat du chantier trafic). Proposition : garder le chantier stratégique (constitution d'un historique propre à partir des flux autorisés), mais ne rien promettre en Alpha 3 ; le « départ différé » sans historique affiche simplement « trafic inconnu ».
5. **VoltNav Community.** Un vrai système communautaire suppose un serveur, une politique RGPD et de la modération, donc des coûts et des transmissions de données. Proposition : en Alpha 3, retour **local** (questionnaire court, choix rapides) exporté par l'utilisateur lui-même (fichier ou courriel) vers le registre `USER_FEEDBACK.md` ; serveur seulement après validation.
6. **Tests avec six profils d'utilisateurs.** On ne peut pas les simuler honnêtement. Proposition : protocole court (§7 du plan) passé par 3 à 6 vraies personnes de l'entourage, pseudonymisées comme les testeurs actuels, et des tests automatisés pour tout le reste.
7. **Pas de nouveau moteur énergétique.** Le code a déjà `EnergyConsumptionEstimator`, `SocEstimator`, `EVRoutePlanner`, `ChargingCurve`. Smart Range et Charge les étendent ; on ne réécrit pas.

## 6. Le parcours cible (cas courant)

1. Choisir une destination (recherche ou raccourci).
2. Vérifier le véhicule (présélectionné, changeable d'un geste).
3. Indiquer son niveau de batterie si VoltNav ne le connaît pas (curseur, 1 geste).
4. Choisir un itinéraire sur des cartes qui disent : durée totale recharges comprises, coût total estimé, nombre et durée des recharges, batterie à l'arrivée, péages, et l'intérêt de l'alternative en une phrase.
5. Partir.

Pendant la navigation : prochaine manœuvre, distance, vitesse et limitation, heure d'arrivée, batterie ou autonomie, prochain arrêt de recharge. Rien d'autre par défaut.

À la borne : « Rechargez environ 25 minutes, jusqu'à 75 %, pour poursuivre votre trajet. » Avant de repartir : « Votre batterie est estimée à 76 %. Corrigez si nécessaire. »

## 7. Architecture fonctionnelle

Les responsabilités demandées et où elles vivent (détail et état dans le plan, §2) :

| Responsabilité | Emplacement | Existant réutilisé |
|---|---|---|
| Garage | `libs/ev/garage/` | `VehicleProfile`, `VehicleSize`, profils OBD |
| Provenance | `libs/ev/garage/Provenance.kt` | `DataOrigin`, `DataTrust`, `TelemetrySource` (convertis, pas remplacés) |
| Energy Model / Smart Range | `libs/ev/` | `EnergyConsumptionEstimator`, `SocEstimator`, `ManualVehicleDataProvider`, `PriorityVehicleDataProvider` |
| Charging Planner | `libs/ev/` | `EVRoutePlanner`, `ChargingCurve`, `RouteCorridor`, IRVE |
| Cost Engine | `libs/ev/cost/` | — (nouveau) |
| Toll Engine | `libs/ev/toll/` + appariement C++ | `TollInfo` de `RouteOption` |
| Routing Engine | C++ `libs/routing/volt_*` | PR #13, #38 |
| Traffic Engine | `libs/ev/traffic/` | PR #11, #27 |
| Places Engine | C++ (PR #34) | packs FTS5 |
| OBD2 | `libs/ev/obd/` | PR #9 |
| Navigation Guidance | C++ `turns_tts_text`, `libs/ev/voice/` | `AssistanceLevel`, `SpeechRouter` |
| User Feedback, Trip History | `libs/ev/trip/` (à créer) | `USER_FEEDBACK.md` |
| Design System | `docs/design/`, jetons `volt_*` | UI 2.0 et 2.1 |

Règle : ces noms sont des responsabilités, pas des modules Gradle. Un nouveau module n'est créé que s'il apporte une frontière utile (par exemple la future cible Kotlin Multiplatform).
