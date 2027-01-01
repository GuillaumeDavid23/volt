# Feuille de route Volt

✅ fait et vérifié · 🟡 fait, non vérifié en conditions réelles · 🧪 expérimental, éteint par défaut, non vérifié · 🛠️ en cours · ⬜ à faire

## 6.3 : planification intelligente (en cours, branche `claude/voltnav-63-intelligence`)

État, preuves et limites : [`CAHIER_DES_CHARGES_6.3.md`](CAHIER_DES_CHARGES_6.3.md). Trajets entiers réussis sur émulateur ; rien n'est vu sur téléphone, voiture ou Android Auto.

| Lot | État |
|---|---|
| Comparaison des itinéraires sur durée et coût complet, quatre styles, limites | 🟡 ordinateur |
| Autres façons de recharger, vitesse 110 et 120 km/h | 🟡 ordinateur |
| Écran de préparation : cartes, détails, préférences, interrupteur | 🟡 images simulées |
| « Arriver avant » | 🟡 ordinateur, comparaison de plusieurs heures comprise |
| Android Auto : trois itinéraires au plus, même choix que le téléphone | 🟡 ordinateur |
| Recommandations en roulant | 🟡 recharge inutile seulement ; trajet plus rapide ou moins cher : ⬜ |
| Réglages simplifiés ([`SETTINGS.md`](SETTINGS.md)) | 🟡 ordinateur, images simulées |
| Reprise de la 6.2 figée (`36d887f2c`) | 🟡 ordinateur |

## 6.2 : trajet plus fiable (en cours, branche `claude/voltnav-62-candidate`)

État détaillé, preuves et défauts ouverts : [`CAHIER_DES_CHARGES_6.2.md`](CAHIER_DES_CHARGES_6.2.md). Point au 29/12/2026. Rien n'est validé sur téléphone, en voiture ou sur le vrai Android Auto.

| Lot | État |
|---|---|
| Batterie : erreur absolue, météo, pluie, apprentissages (PR 379, 385) | 🟡 ordinateur et émulateur ; limite de 2 points non tenue dans le froid ni contre chaque essai pris seul |
| Batterie : niveau jamais perdu, arrêts changés sans couper le guidage (PR 394 à 396) | 🛠️ bloquant, hors de la candidate au moment de ce point |
| Recharge suivie, « Quand repartir ? », +5 et +10 minutes (PR 362, 374, 375, 380) | 🟡 émulateur |
| Bornes en direct et borne de remplacement (PR 366, 373) | 🟡 émulateur ; service en ligne |
| Itinéraire choisi gardé, position perdue dite (PR 364, 387, 390) | 🟡 émulateur et voiture simulée |
| Carte : voiture jamais figée, fermeture après 68 min, jour/nuit, voiture 3D (PR 371, 376, 377, 381, 382, 392) | 🟡 émulateur |
| Heure d'arrivée : péages (PR 386) | 🟡 ordinateur |
| Trafic partiel (PR 359) | 🧪 éteint par défaut |
| Recherche en ligne (PR 285) | 🧪 fermée |
| Android Auto : coupures, trajet entier, jauges (PR 340, 341, 360) | 🟡 voiture simulée ; DHU à jouer |
| Surveillance du serveur (PR 384) | 🛠️ codée, aucun passage programmé |
| APK et AAB de la 6.2 finale | ⬜ après la campagne complète |

## Alpha 2 (livrée pour essais le 16/12/2026)

Décision du 16/12/2026 : une seule grosse Alpha 2 au lieu de versions 1.1, 1.2, 2 et 3. L'Alpha 1 (`main` à `ad48bc9f`, PR #15) reste la référence stable et la solution de retour arrière. Intégration progressive dans la branche `integration/alpha-2`. Plan complet, dépendances, vagues et critères d'acceptation : [`ALPHA2_PLAN.md`](ALPHA2_PLAN.md). Retours utilisateurs : `USER_FEEDBACK.md` (PR #18).

| Lot | Chantier | Retours | Prio | État |
|---|---|---|---|---|
| A2-0 | Branche d'intégration, CI optimisée (PR #17), registre des retours (PR #18) | — | P0 | 🟡 intégré (#17, #18, #29, #35) ; CI complète sur le commit livré |
| A2-1 | Corrections OBD2, Android Auto et navigation issues des essais physiques | à venir (essais du 17/12, Vgate) | P0 | ⬜ essais de l'Alpha 2 à faire (`ALPHA2_TEST_PROTOCOL.md`) |
| A2-2 | Bugs de recherche (touche Rechercher, commerce introuvable) | FB-009, FB-010 | P0 | 🟡 intégré (#21 volet, FB-009 corrigé ; #37 St/Saint, fautes de frappe) ; non essayé sur téléphone |
| A2-3 | Alertes radars conformes aux règles de chaque pays | FB-017, FB-005 | P0 | 🟡 intégré (#27 : zones de danger en France, rien ailleurs, Android Auto) ; non essayé sur téléphone ni en voiture |
| A2-4 | Identité VoltNav complète (PR #16), mentions des données cartographiques | FB-013 | P1 | 🟡 intégré (#16) ; non essayé sur téléphone |
| A2-5 | Cartes hors ligne intelligentes (régions voisines, itinéraire, espace, réseau) | FB-006, FB-007, FB-008 | P0 | 🟡 intégré (#19, #26 : Cartes autour de vous, plafonds, premier démarrage) ; couloir de 10 km reporté ; non essayé sur téléphone |
| A2-6 | Refonte UX/UI 2.1 (navigation principale, Mes lieux, guidage) | FB-001, FB-012, FB-013, FB-014 | P1 | 🟡 intégré (lots A à C, #20, #33, entrées Zones à éviter) ; onglets Lieux / Parcours, lots D et E reportés ; non essayé sur téléphone |
| A2-7 | Routing Engine 2.0 (PR #13) ; études de faisabilité (implémentation après validation) gabarit du véhicule et étapes sans bouleverser l'itinéraire (« Conserver cet itinéraire ») | FB-004, FB-018, FB-019 | P1 | 🧪 intégré, expérimental, éteint par défaut (#13, #38 : profils, étape qui garde le trajet, gabarit avec avertissement « pas de données ») ; non essayé sur route |
| A2-8 | Évitement personnalisé des villes, routes et zones (aussi pour les thermiques) | FB-003, FB-015 | P1/P2 | 🧪 intégré, expérimental (#38 : zones circulaires à éviter ou interdites) ; polygones, villes et routes reportés ; non essayé sur route |
| A2-9 | Traffic Engine (PR #11) : accidents, travaux, ralentissements, fermetures, dangers | FB-002, FB-016 | P1 | 🧪 intégré en affichage seul, éteint par défaut (#11, #27) ; aucune influence sur l'itinéraire ; non essayé sur route |
| A2-10 | VoltNav Natural (PR #14) | — | P2 | 🧪 intégré, éteint par défaut, modèle publié (pré-release `voltnav-natural-fr6-1`) ; non essayé sur téléphone |
| A2-11 | Modernisation et pertinence de la recherche : commerces introuvables, classement (hors ligne conservé) | FB-010, FB-011 | P1 | 🟡 St/Saint et fautes de frappe intégrés (#37), commerces par Places (A2-14) ; non essayé sur téléphone |
| A2-14 | VoltNav Places Engine : packs régionaux de commerces et points d'intérêt, coordonnés avec les cartes hors ligne | FB-010, FB-011 | P2 | 🟡 intégré (#34) : moteur C++ dans la recherche native, écran « Commerces hors ligne », packs Somme et Pas-de-Calais à importer ; non essayé sur téléphone |
| A2-12 | Optimisation CI GitHub Actions (suite) | — | P0/P1 | 🟡 intégré (#17, #29, #35 dans la branche ; #35 vers `main` en attente) |
| A2-13 | Stabilisation, essais physiques complets, livraison `v0.2.0-alpha.1` | tous | P0 | 🛠️ APK de l'Alpha 2 livré pour les essais (`reviews/GLOBAL_ALPHA_2_REVIEW.md`) ; `v0.2.0-alpha.1` après les essais |

### Points restant à valider par Guillaume (Alpha 2)

Liste unique, tenue à jour par le fil d'intégration. Rien ici n'est fait sans son accord.

| # | Point | Bloque | Décision ou proposition |
|---|---|---|---|
| V1 | Infrastructure cartographique | téléchargement automatique à grande échelle, diffusion publique | **orientation du 16/12** : à terme, infrastructure indépendante d'Organic Maps ; étude des ressources, licences et coûts avant tout déploiement (aucune dépense sans validation) |
| V2 | Radars | A2-3 | **décidé** : alertes conformes dans l'Alpha 2 (#27). L'Alpha 1 annonce encore chaque radar fixe à son emplacement exact : en attendant, régler « Radars de vitesse » sur « Jamais » sur les téléphones de test ; **correctif de l'Alpha 1 validé** (16/12 12h23) : PR #30 vers `release/alpha-1` et nouvel APK Alpha 1 |
| V3 | VoltNav Natural, publication des modèles | A2-10 | **publication validée** dans une release GitHub dédiée, sous réserve de la vérification effective des licences, des droits de redistribution commerciale, des attributions et des SHA-256 (et de la sécurité d'ONNX Runtime 1.28) ; téléchargement, installation, mise à jour et suppression des modèles depuis les réglages ; voix système par défaut |
| V4 | Source du Places Engine | A2-14 | **orientation** : Overture Maps si le banc confirme sa pertinence, autres sources en complément |
| V5 | Seuils proposés : routage (Intelligent ≤ +3 % de durée, calcul ≤ +15 %) et trafic (vitesses < 15 min, couverture ≥ 50 %) | A2-7, A2-9 | à confirmer à la lecture des résultats ; le trafic ne modifie jamais l'itinéraire sur données peu fiables ou périmées |
| V6 | Protection de `main` | livraison | **validé** : contrôle « Ready to merge » obligatoire ; ruleset à créer depuis le PC (commande préparée) |
| V7 | Tag de l'Alpha 1 | retour arrière | **validé** : tag sur `ad48bc9f` (APK livré), sans déplacer `v0.1.0-alpha.1` ni aucun autre tag ; à poser depuis le PC |
| V8 | Correction OSM (FB-010) | FB-010 | **validé sous condition** : seulement à partir d'informations vérifiées et de sources autorisées |
| V9 | Trafic : sources | A2-9 | **décidé** : flux publics autorisés en priorité, sans démarche administrative inutile ; relais VPS non déployé |
| V10 | Recherche : abréviations et variantes | A2-11 | **décidé** : St/Saint, Ste/Sainte, accents, traits d'union, variantes ; normalisation ou recherche de secours si le moteur natif est trop risqué ; « St Riquier » en test de non-régression |

Aucune fonction n'est validée physiquement tant qu'elle n'a pas été essayée sur téléphone ou dans Android Auto. Rapport global pour la contre-expertise : `reviews/ALPHA2_GLOBAL_REPORT.md`.

Contrainte de portabilité pour tous les chantiers (16/12) : logique métier indépendante de la plateforme, formats communs, C++ compatible iOS, en vue d'une version iOS et CarPlay à terme (`ALPHA2_PLAN.md` §4.1). Étude de portabilité en cours ; aucun développement iOS ni inscription Apple Developer dans l'Alpha 2.

Hors Alpha 2 sauf décision de Guillaume : **précision du positionnement** (fusion GPS, accéléromètre, gyroscope, éventuellement OBD2), chantier dédié à ouvrir plus tard ; aucun chantier de l'Alpha 2 ne la développe.

Trafic communautaire : étude de faisabilité seulement, aucun développement. Aucune dépense, aucun déploiement externe ni diffusion publique sans accord de Guillaume.

### Reporté après l'Alpha 2 et limites connues

Liste unique, tenue par le fil de stabilisation de l'Alpha 2. Source : §3 et §5 de [`reviews/GLOBAL_ALPHA_2_REVIEW.md`](reviews/GLOBAL_ALPHA_2_REVIEW.md) et les rapports de chaque chantier. Rien ici n'est en développement : chaque point attend les essais de l'Alpha 2 et une décision de Guillaume.

Reporté :

| Domaine | Point | Raison | Source |
|---|---|---|---|
| Interface | Onglets Lieux / Parcours dans Mes lieux | après les essais | `docs/design/UI_2_1_PROPOSALS.md` §10 |
| Interface | Lot D, guidage : quatre commandes, bouton bornes unique | vague 3, après les essais | idem |
| Interface | Lot E, lisibilité des routes (styles de carte) | après les essais ; styles à régénérer | idem |
| Routage | Restrictions réelles de gabarit : section `vehicle_restrictions` des cartes et avertissement par point | données à générer par le chantier cartes ; d'ici là l'avertissement dit « pas de données » | `ROUTING_ENGINE_REVIEW.md` §15 |
| Routage | Zones à éviter dessinées : polygone, ville, route | il faut un écran de carte | idem |
| Routage | Zones à éviter au-delà de 300 km (mode leaps) | mesure à faire | idem |
| Routage | Aperçu comparatif avant l'ajout d'une étape | refonte de l'écran de préparation | idem |
| Routage | « Conserver cet itinéraire » strict face au trafic | attend l'influence du trafic | idem |
| Trafic | Influence du trafic sur l'itinéraire | critères §4 de `ALPHA2_PLAN.md` non remplis | `reviews/GLOBAL_REVIEW_PR11.md` |
| Trafic | Trafic dans Android Auto, annonces vocales trafic, couche trafic sur la carte | hors périmètre figé | `reviews/pr11-radars.md` |
| Trafic | Relais mutualisé sur le VPS | en service sur le VPS depuis le 22/12 (accord écrit de Guillaume) | `reviews/pr11-relais-vps.md` |
| Trafic | Trafic communautaire | étude seulement, pas avant une base d'utilisateurs | `reviews/pr11-infos-routieres.md` |
| Cartes | Couloir de 10 km autour de l'itinéraire | après l'Alpha 2 ; les cartes manquantes restent signalées par le dialogue d'origine | `reviews/GLOBAL_REVIEW_MAPS.md` |
| Cartes | Infrastructure cartographique indépendante d'Organic Maps | étude faite (#36), rien déployé ni payé | `reviews/GLOBAL_REVIEW_MAPS_INFRA.md` |
| Recherche | Mots collés (« Lecrotoy » pour « Le Crotoy ») | non géré par la normalisation St/Saint | `reviews/GLOBAL_REVIEW_SEARCH.md` §10 |
| Recherche | Abréviations quand le téléphone n'est pas en français | l'expansion dépend de la langue de saisie | idem |
| iOS / CarPlay | Version iOS, CarPlay, Kotlin Multiplatform | étude de portabilité et preuve de concept KMP seulement (hors build de l'app) ; aucune inscription Apple ni dépense | `reviews/PORTABILITY_IOS.md`, `KMP.md` |
| Positionnement | Fusion de capteurs, précision du positionnement | chantier dédié futur | ci-dessus |

Limites connues de l'APK livré :

- Cartes téléchargées depuis les serveurs d'Organic Maps, sous leur licence de données : acceptable pour des essais privés, pas pour une diffusion publique (V1).
- Trafic : réseau DIR non concédé seulement, pas d'autoroutes concédées, données parfois anciennes de plus de 30 minutes ; aucune vitesse plaçable dans la Somme et le Pas-de-Calais.
- Places : 85 % de bonnes réponses en première place sur le banc de 67 scénarios ; packs Somme et Pas-de-Calais seulement, à importer à la main, usage privé.
- VoltNav Natural : +28,9 Mo d'APK ; droits sur la voix Estelle à faire confirmer par Kyutai (courriel en brouillon, non envoyé).
- Gabarit : aucune compatibilité garantie ; aucune restriction dans les cartes actuelles.
- APK `bc0ad2c6` : plantage au démarrage corrigé par la PR #39, en attente de la validation physique de Guillaume.
- Alpha 1 : radars non conformes ; contournement (« Radars de vitesse » = « Jamais ») et correctif PR #30, en attente de la validation physique.
- `lintGoogleDebug` : erreurs préexistantes (BLE, RestrictedApi), non lancé par la CI.
- Rien de l'Alpha 2 n'est validé sur téléphone ni dans Android Auto.

## Alpha 3 : préparer, rouler, recharger, payer

Lancée le 16/12/2026 sur la branche `integration/alpha-3` (depuis `integration/alpha-2`, `10b5d82a`). Vision : [`VISION_PRODUCT.md`](VISION_PRODUCT.md). Plan, inventaire, sources, scénarios et décisions attendues : [`ALPHA3_PLAN.md`](ALPHA3_PLAN.md). Périmètre décidé par Guillaume le 16/12 : la boucle complète « préparer, rouler, recharger, payer », retours utilisateurs locaux compris, organisée en jalons J1 à J7 ; un moteur n'est terminé qu'une fois intégré à l'app et validé par les scénarios complets. L'Alpha 2 continue sa stabilisation de son côté ; ses correctifs arrivent ici par fusion.

| Lot | Chantier | Retours | État |
|---|---|---|---|
| A3-0 | Socle : branche, plan, scénarios de référence | — | 🛠️ |
| A3-1 | Garage multi-véhicules et provenance des données | FB-021, FB-022 | 🛠️ J1 : écran « Mes véhicules » (catalogue, saisie manuelle, véhicule actif, provenance affichée), reprise du véhicule et du gabarit existants, véhicule actif branché sur les estimations, véhicule affiché et changeable à la préparation du trajet (itinéraire recalculé), adaptateur OBD2 associé au véhicule ; tests JVM et Robolectric ; non essayé sur téléphone ; option « demander avant chaque trajet » ; suggestion par l'adaptateur à venir |
| A3-2 | Catalogue automobile, configuration simplifiée | FB-021 | 🛠️ J2 : catalogue ouvert de 1 318 véhicules dans l'APK (OpenEV Data, ADEME), recherche en un champ, offre unique au premier lancement ; données OpenEV inégales (provenance affichée, chaque valeur corrigeable) ; non essayé sur téléphone |
| A3-3 | Smart Range sans OBD2 (estimation, correction) | — | 🛠️ J3 : apprentissage prudent de la consommation par véhicule (avec ou sans OBD2), saisie du niveau en un geste, niveau au départ demandé à la préparation ; précision ±5 points non mesurée faute de trajets de référence ; non essayé sur téléphone |
| A3-4 | Charge : plan, accompagnement à la borne, correction | — | 🛠️ J4 : session de recharge estimée (puissance de borne, courbe, rendement, incertitude), proposée à l'arrivée sur un arrêt planifié ou depuis l'écran véhicule, jamais supposée ; niveau confirmé avant de repartir ; 27/12 : un niveau donné pendant la recharge devient le départ de l'estimation, et l'écran relie le niveau voulu à l'arrivée (ou à la prochaine recharge) au temps qui reste ; « Quand repartir ? » compare les départs et une notification suit la recharge, avec +5 et +10 min (tests JVM et Robolectric) ; planificateur existant jamais validé sur route ; rien d'essayé sur téléphone |
| A3-5 | Coût réel (énergie, recharges, carburant) | FB-023 | 🛠️ J5 : ligne « coût » dans la préparation du trajet (énergie consommée + recharges prévues, péage), prix par véhicule (« Prix » dans Mes véhicules ou toucher la ligne), prix indicatifs sourcés et signalés (électricité Tarif Bleu août 2026, bornes AC/DC ordre de grandeur), aucun prix de carburant inventé ; non essayé sur téléphone |
| A3-6 | Péages | FB-023 | 🛠️ 28/12 : grilles 2026 de Sanef, SAPN, ASF, Escota, Cofiroute, APRR et AREA, plus ALBEA, ATMB (A40), A88, A63, Millau, Puymorens, ponts de Normandie et de Tancarville ; classes 1 à 5, tarifs selon l'heure et la saison ; gares reconnues par leur position sur la route ([TOLLS.md](TOLLS.md)) ; comparaison péage, énergie, total, temps gagné, coût par minute. Tarif inconnu : jamais 0 €, jamais de total. Tests JVM et Robolectric ; vu sur émulateur : Abbeville–Le Havre à 9,50 € de jour, de nuit et hors connexion, 13,30 € en classe 2 ; Marseille–Toulon en prix inconnu (tunnel Prado-Carénage sans tarif) ; **pas vérifié sur téléphone ni sur route** |
| A3-7 | Comparaison d'itinéraires (téléphone, Android Auto) | FB-023 | 🛠️ J6 téléphone : phrase « Par rapport à l'autre itinéraire : 20 min plus rapide, 0,60 € d'énergie en plus, avec péage » sous le coût, seulement si l'écart compte (≥ 3 min, ≥ 0,50 €, péage), sinon « équivalent » ; toucher la bulle de durée d'une alternative la rend active et tout se recalcule ; Android Auto ⬜ ; non essayé sur téléphone |
| A3-8 | Routing Engine : validation et alternatives distinctes | FB-004 | 🧪 inchangé : profil Intelligent (−38 % de petites routes au banc) toujours derrière l'interrupteur expérimental, faute d'essai routier (critère du plan) |
| A3-12 | Retours utilisateurs locaux dans l'app (sans serveur) | — | 🛠️ J7 : « Comment s'est passé votre trajet ? » après un trajet guidé d'au moins 5 min (Bien / Moyen / Mal, sujets, mot facultatif), gardé sur le téléphone, relu, partagé ou effacé dans Réglages > Retours de trajet, « Ne plus demander » ; signalement d'itinéraire dédié ⬜ ; non essayé sur téléphone |
| 3.x | Vue d'embranchement en 3D ([JUNCTION_VIEW.md](JUNCTION_VIEW.md)) : codée sur téléphone (animée) et Android Auto (image fixe, règle Google), tests et captures sur ordinateur seulement, jamais vue sur émulateur, DHU, téléphone ni en voiture ; ronds-points et insertions à faire | FB-028 | 🟡 |
| 3.x | Recherche sur le trajet, carnet de trajets, comparaison entre véhicules | | ⬜ |

Dans l'app, rien n'est encore essayé sur téléphone ni en voiture : garage et catalogue (J1, J2), niveau de batterie et apprentissage (J3), recharge accompagnée (J4), coût (J5), comparaison (J6), retours de trajet (J7). Validé par les tests automatiques (JVM, Robolectric, captures) et la compilation de l'APK ; les flows Maestro `garage.yaml` et `charge.yaml` restent à rejouer sur l'émulateur du PC. Bilan pour la contre-expertise : [`reviews/ALPHA3_REVIEW.md`](reviews/ALPHA3_REVIEW.md).

### Alpha 3 : VoltNav Predictive Traffic

Chantier prévu pour l'Alpha 3, demandé par Guillaume le 16/12/2026 (retour FB-020, `USER_FEEDBACK.md`). **Inscrit seulement** : ni étude de sources ni implémentation tant que l'Alpha 2 est en stabilisation ; ouverture sur décision de Guillaume.

Constat : les prévisions de trafic des GPS actuels ne tiennent pas toujours assez compte des conditions à l'heure réelle de passage sur chaque portion. Exemple : partir à 14 h et traverser Paris vers 17 h, aux sorties de bureaux. Le chantier complète le Traffic Engine (temps réel, ce qui se passe maintenant) et le Routing Engine 2.0 (choix de l'itinéraire) ; il ne les remplace pas.

| | À étudier | État |
|---|---|---|
| P1 | Historique de circulation par segment routier, jour de la semaine et heure | ⬜ |
| P2 | Calcul d'itinéraire dépendant de l'heure de passage sur chaque segment | ⬜ |
| P3 | Anticipation des heures de pointe | ⬜ |
| P4 | Vacances scolaires, jours fériés et événements programmés | ⬜ |
| P5 | Combinaison du trafic historique et du trafic en temps réel | ⬜ |
| P6 | Planification d'un départ différé | ⬜ |
| P7 | Prise en compte des pauses et des recharges électriques dans l'heure de passage | ⬜ |
| P8 | Comparaison des heures de départ | ⬜ |
| P9 | Estimation de la fiabilité des prévisions | ⬜ |
| P10 | Sources historiques ouvertes disponibles, et constitution progressive de notre propre historique à partir des flux de trafic autorisés (licence vérifiée flux par flux, comme pour le Traffic Engine) | ⬜ |

Contraintes, valables dès la première ligne de code :

- **Aucune donnée inventée.** Sans historique sur une portion, la prévision est « inconnue », l'écran le dit, et le moteur garde la vitesse de son modèle. « Pas d'historique » n'est jamais présenté comme « pas de bouchon ». Chaque prévision affiche sa source et sa fiabilité.
- **Pas de détour abusif par de petites routes.** Les règles anti-détour du trafic temps réel s'appliquent aussi à la prévision (`reviews/GLOBAL_REVIEW_PR11.md` §4.3 : facteurs anti-raccourcis par-dessus le trafic, plus de 500 m de petites routes en plus seulement si le gain atteint max(5 min, 10 %)).
- Navigation jamais dépendante d'un serveur ; aucune position GPS envoyée pour constituer l'historique ; aucune dépense ni déploiement (relais VPS compris) sans accord de Guillaume ; licences compatibles avec une version payante.
- Logique métier indépendante de la plateforme (portabilité iOS / CarPlay).

Points de rattachement prévus (aucun n'est modifié aujourd'hui) :

- **Traffic Engine (PR #11, #27)** : `TrafficOverlay.edgeTraffic(key, nowMs, freeFlowKmh, passageMs)` reçoit déjà l'heure estimée de passage, utilisée aujourd'hui pour la validité des événements programmés. La prévision s'y branche comme une source de plus sur la même clé `EdgeKey` (carte et version comprises), avec sa propre fraîcheur et sa fiabilité ; `RouteEdge.passageMs` et `RouteTrafficSummary` portent la même heure jusqu'au résumé de l'itinéraire. `TrafficRoutingGate` reste la seule porte vers le coût : prévision ignorée tant que l'interrupteur est éteint, que l'appariement n'est pas validé (`matchingValidated`) ou que la couverture est insuffisante (`minCoverageForCost`).
- **Routing Engine 2.0 (PR #13, #38)** : `RoadGraphView` (candidats proches, chemin orienté, fourni par le moteur en JNI) sert à apparier l'historique sur le graphe hors ligne, comme le temps réel. La **séparation ETA / coût** est conservée : la vitesse prévue entre dans la durée affichée (`Purpose::ETA`), la marge de prudence seulement dans le coût de sélection (`Purpose::Weight`), sans le ×1,8 upstream. L'heure de passage d'un segment se déduit de l'ETA cumulée depuis le départ (pauses et recharges comprises, P7). L'hystérésis `DecideSwitch` garde la main sur les changements d'itinéraire en navigation.
- Ordre envisagé à l'ouverture : brancher d'abord le trafic temps réel sur le moteur (étape 3 du Routing Engine 2.0), puis la prévision sur ce même chemin.

### Reporté après l'Alpha 3 (backlog Alpha 4)

Périmètre de l'Alpha 3 gelé le 17/12/2026 par Guillaume : seuls les défauts bloquants et les régressions importantes
sont encore corrigés ; le reste vient ici et ne retarde pas la livraison. Changements livrés :
[`CHANGELOG_ALPHA3.md`](CHANGELOG_ALPHA3.md) ; essais : [`ALPHA3_TEST_PROTOCOL.md`](ALPHA3_TEST_PROTOCOL.md).

| Domaine | Point | Raison |
|---|---|---|
| Planification | Comparer le profil Intelligent au standard sur 5 à 10 trajets avant d'en faire le défaut | essai routier requis |
| Planification | Premier couloir calculé sans les cartes du trajet (743 km au lieu de 721 km vers Royan) | amélioration, non bloquant |
| Planification | Durée des calculs par les bornes (1 à 3 min sur émulateur) : mesurer sur le S26, puis réduire les reconstructions | mesure téléphone d'abord |
| Planification | « Recharger d'abord à … » : estimer la distance par la route plutôt que ×1,35 la ligne droite | amélioration |
| Bornes | Retirer une borne peut reproposer le même site enregistré deux fois dans IRVE (Zunder km 214) ; nom brut « Zunder/294123 » affiché | dédoublonnage des sites, non bloquant |
| Péages | Tarifs absents : A79, A355, A69, tunnels du Mont-Blanc, du Fréjus et Prado-Carénage, A86 duplex ; heure exacte de la modulation du dimanche sur l'A1 ; nouvelles grilles au 1er février 2027 | sources |
| Android Auto | Comparaison d'itinéraires et fiche de recharge sur l'écran de la voiture | nouveau |
| OBD2 | Suggestion du véhicule par l'adaptateur ; niveaux de confiance d'après les relevés de l'essai (voir section Alpha 4 ci-dessous) | après l'essai |
| OBD2 | Validation automatique à trois niveaux des données OBD2 (validée par Guillaume le 17/12), connexion simplifiée, corrections issues de l'essai | Alpha 4 |
| Énergie | Autonomie : énergie réellement disponible lue par l'OBD2 quand son décodage est validé ; SOH jamais appliqué deux fois ; pas de consommation hivernale fixe ; modèle adaptatif construit sur les consommations mesurées en trajet ; autonomie VoltNav distincte de celle du constructeur ; estimation toujours prudente pour planifier les recharges | Alpha 4 (décision du 17/12), développé dans la PR 59 |
| Trafic | Bison Futé et Predictive Traffic (PR 50) | hors livraison Alpha 3 (décision du 17/12) |
| Trajet | Smart Journey, pauses intelligentes | idée, hors livraison Alpha 3 |

## Alpha 4 : OBD2 simple et autonomie fiable (en cours, branche `claude/project-thread-0rzviz`)

Demandé par Guillaume le 17/12/2026 après l'essai réel (VoltNav 38 % / 123 km, tableau de bord Peugeot 80 km). Audit :
[`RANGE_AUDIT.md`](RANGE_AUDIT.md). **Ne pas fusionner avant l'analyse des premiers essais Vgate sur la e-208.**

| Point | État |
|---|---|
| Autonomie fondée sur l'énergie lue (si contrôlée), sinon SoC × capacité × SoH ; SoH jamais appliqué deux fois ; pas de facteur hivernal fixe ; fourchette affichée ; prudence pour la planification | développé, tests unitaires |
| Contrôle automatique de l'énergie OBD2 sur 3 niveaux de SoC (`EnergyCheck`) | développé, tests unitaires + simulateur ; **à valider sur la voiture** |
| Connexion Bluetooth OBD2 fiabilisée (audit du 19/12 : socket RFCOMM orpheline, connexions concurrentes, veille non relevée ; reconnexion automatique 2/5/10/20/30 s, « Reconnecter le boîtier », états détaillés ; `reviews/OBD2_BLUETOOTH_AUDIT.md`) | développée, 13 tests JVM ; **non essayée sur le S26 ni dans la voiture** (`OBD2_RECONNECT_TEST_S26.md`) |
| Apprentissage de la consommation sur la même base d'énergie (facteur max 1,6) | développé, tests unitaires ; à valider sur trajets réels |
| Moteur énergétique physique `energy-2.0` (tronçons, météo MET Norway, incertitude, recalcul en trajet, apprentissage par bandes) : [`ENERGY_MODEL.md`](ENERGY_MODEL.md) | développé, tests JVM sur scénarios **synthétiques** ; **rien n'est validé sur route** ; objectif 1-2 points d'écart après calibration, non atteint à ce jour |
| Assistant de connexion en 3 étapes (recherche, appairage, vérification) | développé, capture Robolectric ; **non essayé sur téléphone** |
| Adaptateur mémorisé par véhicule | développé ; non essayé sur téléphone |
| Écran Véhicule électrique en tableau de bord | développé, captures Robolectric ; non essayé sur téléphone |
| Relevé « valeurs du tableau de bord » dans le labo OBD2 (CSV exporté avec les relevés) | développé ; à utiliser pendant l'essai |
| Android Auto, écran éteint | aucun changement ; non revérifié |
| Télémétrie de test (serveur privé, dashboard, collecte volontaire, [TEST_TELEMETRY.md](TEST_TELEMETRY.md)) | développée, tests JVM et serveur ; **non essayée sur téléphone, serveur pas encore déployé** |
| Intégration Alpha 4 : énergie OBD2 dérivée dans l'estimation en trajet, rapport du moteur dans le laboratoire énergétique, producteurs de télémétrie énergie/OBD2 (trajet, prévision initiale, arrivée) | développée, tests JVM ; **non essayée sur téléphone ni en voiture** ; signe du courant D816 toujours inconnu, donc l'énergie dérivée ne sert qu'après détection en trajet |
| Corrections de la campagne 1 de l'Alpha 4 (A1 à A8, points mineurs, V1 à V3 : [`reviews/ALPHA4_CAMPAGNE1_FIXES.md`](reviews/ALPHA4_CAMPAGNE1_FIXES.md)) | développées, tests JVM, Robolectric et C++ (`search_tests`) ; **à rejouer sur l'émulateur puis sur téléphone** ; A7 câblé le 17/12 (`VoltSetup.onVehicleChanged`) ; barre d'état en paysage et marges système des écrans Volt corrigées dans le code le 17/12 (`reviews/ALPHA4_GLOBAL_REVIEW.md` §8), **à vérifier sur émulateur** |
| Temps réel et pénalités du planificateur séparés (décision de Guillaume du 18/12 : 5 arrêts conservés sur Royan, la pénalité perçue de 20 min par arrêt et l'argent converti en temps ne servent qu'au choix, jamais à l'heure d'arrivée affichée) : `ChargePlan.totalTimeS` réel, `penaltyS` et `objectiveS` à part ([`reviews/ALPHA4_GLOBAL_REVIEW.md`](reviews/ALPHA4_GLOBAL_REVIEW.md) §11.C) | développé, tests JVM ; non revérifié sur téléphone ni Android Auto |

## Alpha 4.5 : interface A3 hybride (intégrée sur branche, non essayée)

Direction validée : [`docs/design/alpha45/a3-hybride/A3_HYBRIDE.md`](../design/alpha45/a3-hybride/A3_HYBRIDE.md). Intégration
sur la branche `claude/project-thread-gm7j0x` (chantiers carto, nav, prep, puis navx). **Rien n'a été essayé sur
téléphone, ni en voiture, ni sur Android Auto** : seuls les tests JVM, Robolectric, ktlint et detekt passent. Aucun
algorithme d'énergie, de recharge, de réserve, de trafic ou d'OBD2 modifié.

| Point | État |
|---|---|
| Fondation : jetons de couleur jour/nuit, boutons CTA, bande énergie (`EnergyStrip`) | développée, tests JVM |
| Préparation du trajet, comparaison des itinéraires, écran de recharge restylés A3 | développés, tests JVM et Robolectric ; **non essayés sur téléphone** |
| Guidage : bandeau marine avec ligne « Puis », trio énergie ou ligne batterie, volet replié avec commandes libellées, notification et ligne Android Auto alignées | développé, tests JVM et Robolectric ; **non essayé sur téléphone ni sur Android Auto** |
| Carte : palette A3 du style véhicule, alternatives voiture dans leurs propres couleurs, symbole de péage, borne hexagonale | développée, styles régénérés ; **rendu non vérifié sur téléphone (Vulkan et GL)** |
| Guidage : « Vue d'ensemble » (trajet restant, nord en haut, dans la partie libre de la carte ; retour au suivi par le bouton de position ou seul après 20 s, comportement d'Organic Maps) | développée, cadre testé en JVM ; **non essayée sur téléphone** (à vérifier aussi en 3D et en paysage) |
| Guidage : « Itinéraires » (retour à la préparation depuis la position, trajet, étapes et arrêts conservés comme « Arrêter et garder l'itinéraire ») | développé ; **non essayé sur téléphone**. Limite : le routeur ne propose pas d'alternatives sur un trajet avec étapes ; pour un trajet avec arrêts de recharge VoltNav, les alternatives lues au départ sont oubliées plutôt qu'affichées périmées, seul le trajet en cours est proposé |
| Android Auto : vue d'ensemble et itinéraires pendant le guidage | non fait |
| Carte : coloration énergétique du tracé (expérimental, **éteinte par défaut**, trafic prioritaire, [revue](reviews/ALPHA45_ENERGY_COLORING.md)) | développée, tests JVM et C++, captures bureau avec bandes forcées ; **non essayée sur téléphone, en voiture ni sur Android Auto** |

## Alpha 6 : carte fluide et moderne (en cours, branche `claude/project-thread-yymn07`)

Rapport : [`reviews/CARTE_ALPHA6.md`](reviews/CARTE_ALPHA6.md).

- 🟡 Mouvement continu de la voiture, avec ou sans itinéraire (simulation C++ ; ni téléphone ni voiture)
- 🟡 Suivi à 60 images par seconde ; en cas de retard, la carte retire d'abord les ombres, puis passe à 30, puis efface les bâtiments en 0,6 s (tests C++ ; cadence réelle et chaleur à mesurer)
- 🟡 Numéros de maison retirés de la carte, sauf dans la rue de destination à l'approche d'une adresse précise (images de rendu PC)
- 🟡 Contenu de la carte selon la vitesse, le type de route, la proximité de la destination et la motorisation (tests C++, images de rendu PC)
- 🟡 Événements routiers sur la carte : confirmés, non confirmés, prévus, périmés (tests C++, images de rendu PC ; JNI jamais compilé ni essayé sur téléphone)
- 🟡 Trois thèmes de carte sélectionnables, jour et nuit : Clarté (par défaut, choisie par Guillaume le 22/12), Graphite et Nature ([MAP_THEMES.md](MAP_THEMES.md)) ; réglage sur le téléphone (tests JVM et C++, images de rendu PC), à ajouter dans Android Auto et iOS par leurs chantiers
- 🟡 Itinéraire toujours dessiné au-dessus des bâtiments, qui sont plus bas et plus pâles autour d'un itinéraire (images de rendu PC)
- 🟡 Caméra : zoom selon la vitesse et la prochaine manœuvre, inclinaison conservée sur autoroute (tests C++ ; jamais essayé sur téléphone)
- 🟡 Pictogrammes VoltNav par famille de lieux, couleurs du trafic séparées de celles des routes
- 🟡 Bâtiments lisibles la nuit dans les trois thèmes, aucun nom de rue ni de lieu sur la flèche de manœuvre (images de rendu PC et tests C++ ; à voir sur émulateur et téléphone)
- 🟡 Bâtiments 3D : hauteur réelle si la carte la connaît, sinon estimée ; façades éclairées, ombre portée, apparition progressive
- 🟡 Carte 6.1 : flèche de manœuvre dans le tracé, bordure plus contrastée, grands axes plus lisibles, nuit de Nature sans violet, bâtiments lisibles la nuit, villages nommés sur la vue d'un long trajet, numéros d'autoroute toujours sur leur fond, carte jamais vide au départ du guidage, façades en dégradé, brume à l'horizon, itinéraire en volume, boussole stable à pied, aucun nom sous l'attribution ni sous les boutons, nom de l'arrivée sous le drapeau, pas de côté du tracé aux sorties et aux fourches, `showWholeTrip()` pour « Voir tout le trajet » ([rapport](reviews/CARTE_61.md) ; tests C++ et JVM, images et mesures sur PC ; ni émulateur ni téléphone)
- 🟡 Carte 6.2 : dans un virage ou un rond-point, la voiture tourne d'un mouvement continu et la carte la suit avec un léger retard (tests C++ et simulation sur PC ; ni émulateur, ni téléphone, ni voiture)
- ⬜ Mesure des images de la carte sur téléphone (images par seconde, images manquées, chaleur)
- ⬜ Relief et courbes de niveau sans serveur Organic Maps, avec le chantier Cartes

### Correctif Alpha 6 : retour de test sur téléphone (cadrage, reprise, préparation)

| Point | État |
|---|---|
| Cadrage du trajet préparé : départ, arrivée et tracé dans la partie de la carte laissée libre par le panneau, les boutons et les barres système ; refait quand le panneau ou l'écran change ; un déplacement manuel gagne pour le même trajet | vu sur émulateur en portrait, en paysage et après rotation ; trajet à pied, retour en voiture et vue d'ensemble du guidage après rotation revus sur émulateur ; drapeau d'arrivée sous la carte de manœuvre en paysage corrigé ensuite, et itinéraire calculé pendant une rotation désormais cadré par le nouvel écran, testés en JVM, **à revoir sur émulateur ; non essayé sur téléphone** |
| Reprise d'un trajet interrompu : feuille compacte (destination, reste à parcourir, batterie si elle est fiable, « Reprendre », « Nouveau trajet » avec confirmation) ; l'itinéraire repart de la position même quand le GPS arrive tard après un redémarrage | relance, rotation, abandon, arrêt pendant le recalcul et recharge en cours vus sur émulateur ; guidage figé après un recalcul raté corrigé et revu sur émulateur ; attente d'une position récente avant de relancer le guidage vue sur émulateur ; reprise de la position quand la localisation du téléphone est rallumée, reprise qui ne peut plus lancer un autre trajet, position ancienne qui n'efface plus le trajet et « Démarrer » qui attend la position : vus sur émulateur ; « Réessayer » n'y apparaissait pas après un calcul raté (le moteur restait « en calcul »), corrigé et testé en C++, progression comptée une seule fois testée en C++ : **à revoir sur émulateur ; non essayé sur téléphone** |
| Candidate 6.1 : « Reprendre » restaure, seul « Démarrer » lance le guidage ; un trajet n'est plus confondu avec un autre de même arrivée ou d'arrivée voisine ; une réponse tardive ne touche plus le trajet suivant ; un seul message après un calcul raté | développé, testé sur PC (JVM, Robolectric) ; à revoir sur émulateur, téléphone et DHU |
| Candidate 6.1, guidage : position perdue, recalcul et sortie d'itinéraire dits dans le bandeau et la notification ; alertes et trafic même sans droit de notifier ; position approximative signalée au départ ; cartes d'un trajet téléchargées même feuille fermée ou écran tourné ; borne refusée ou sans carte remplacée au lieu d'une préparation sans fin | 🟡 tests JVM et Robolectric seulement ; **ni émulateur, ni téléphone, ni voiture** |
| Préparation compacte par défaut (destination, durée, distance, batterie à l'arrivée, « Démarrer »), le reste derrière « Détails » | développé, disposition testée en JVM, rendus contrôlés, panneau replié vu sur émulateur ; repli au trajet suivant et au changement de mode de transport vus sur émulateur ; **non essayé sur téléphone** |

## Alpha 4 (étude) : VoltNav Vehicle Intelligence

Demandé par Guillaume le 17/12/2026. **Rien n'est développé** : architecture et feuille de route seulement, l'Alpha 3 n'est pas retardée. Seul ajout immédiat utile à la navigation existante : la détection des signaux réellement fournis par chaque voiture (`SignalAvailability`, Alpha 3) et l'association véhicule / profil OBD2 indépendante de la marque (`docs/volt/OBD2_COMPATIBILITY.md`).

### Fonctions visées

| Id | Fonction | Données nécessaires | Prérequis |
|---|---|---|---|
| A4-1 | Tableau de bord intelligent (à l'arrêt seulement, une ligne sobre en conduite) | tout signal disponible | A4-0 |
| A4-2 | Consommation réelle électrique et thermique | courant × tension (VE) ; débit d'air ou de carburant, PID standard 01 (thermique) | A4-0 |
| A4-3 | Niveau de carburant et autonomie restante | PID standard 01 « niveau carburant » quand la voiture le fournit | A4-0 |
| A4-4 | Températures disponibles (batterie, extérieure, liquide) | selon profil | A4-0 |
| A4-5 | Santé de la batterie de traction | SOH (déjà décodé, jamais affiché comme mesure validée) | validation physique |
| A4-6 | Surveillance batterie 12 V | tension module de contrôle (PID standard 01) ou `ATRV` adaptateur, à distinguer | A4-0 |
| A4-7 | Puissance réelle de recharge | courant × tension pendant la recharge | écran recharge J4 |
| A4-8 | Énergie récupérée au freinage | courant négatif intégré (convention de signe à valider par profil) | validation physique |
| A4-9 | Historique des consommations | trajets locaux (J7) + mesures | A4-2 |
| A4-10 | Bilan intelligent des trajets | A4-2, A4-8, A4-9 | |
| A4-11 | Alertes automobiles compréhensibles (12 V faible, batterie froide, etc.) | A4-4, A4-6 | |
| A4-12 | Lecture et explication des codes défaut | services de lecture des codes (03, 07, 0A, UDS 0x19) | **décision Guillaume** : élargit la liste blanche (lecture seule, jamais 04 « effacer ») ; base d'explications sous licence compatible à trouver |
| A4-13 | Export d'un rapport de diagnostic | A4-12, fichier local partagé par le conducteur | |
| A4-14 | Coaching d'écoconduite non intrusif (après le trajet, jamais pendant) | A4-2, A4-8 | |

### Architecture proposée (générique, sans dépendance à une marque)

- **Capacités** : un registre de signaux étendu (`Signal`, catégorie énergie / thermique / électrique / diagnostic) et, pour chaque véhicule, la liste de ce qu'il fournit vraiment, apprise à la lecture (`SignalAvailability`, déjà en place). Une fonction s'affiche seulement si ses signaux sont disponibles ; sinon elle se replie sur une estimation clairement marquée, ou disparaît.
- **Sources** : profils propriétaires par plateforme (service 22, existants) et PID standard du service 01 communs à toutes les voitures depuis 2001 (essence) et 2004 (diesel) en Europe. Un profil générique « OBD2 standard » permettrait la plupart des thermiques sans profil dédié, à valider par essais.
- **Provenance obligatoire** de chaque valeur : mesurée (lue sur la voiture), calculée (à partir de mesures, ex. puissance = courant × tension), estimée (modèle VoltNav), indisponible. Le modèle `Sourced` / `DataOrigin` existant est étendu, jamais contourné.
- **Moteurs enrichis** : consommation apprise par véhicule (J3) nourrie par les mesures ; coût (J5) et planification énergétique avec la puissance réelle de recharge et la température batterie ; navigation inchangée sans OBD2.
- **Portabilité** : tout dans `android/libs/ev` (Kotlin pur) ou `libs/` C++, données des profils dans des fichiers neutres documentés, pour iOS plus tard.

### Contraintes conservées

Lecture seule ; liste blanche des requêtes (`Elm327.isAllowed`) ; arrêt des interrogations quand la voiture est éteinte ; fréquence d'interrogation maîtrisée par signal ; aucun réveil volontaire des calculateurs à l'arrêt ; fonctionnement complet sans OBD2 ; stockage local, aucun envoi ; interface simple, rien de nouveau à lire pendant la conduite. Toute compatibilité est annoncée selon la matrice (testé physiquement, simulé, théorique, non pris en charge), jamais comme universelle.

### Ordre suggéré

A4-0 (registre de capacités, provenance calculée, profil service 01 standard en simulation) → A4-7 et A4-2 (servent directement recharge, coût et autonomie) → A4-4, A4-6, A4-11 → A4-9, A4-10, A4-14 → A4-12, A4-13 après décision sur la liste blanche et la base d'explications.

## Alpha 6 : énergie et recharges

| Élément | État |
|---|---|
| Arrivée stable au départ (retard de la jauge) et part prolongée selon le type de route ([rapport](reviews/PRECISION_ENERGIE_ALPHA6.md)) | développé, tests JVM et rejeu de 5 trajets réels ; **non essayé en voiture** |
| Consommation et effet de la batterie froide appris séparément | développé, tests JVM ; **non essayé en voiture** |
| Comportement de la jauge appris par véhicule, corpus permanent de cinq trajets jugé sur quatre mesures ([étude](reviews/BATTERIE_PAR_VEHICULE.md)) | développé, tests JVM et rejeu ; une seule voiture réelle ; **non essayé en voiture** |
| Thermiques et hybrides : consommation en litres, réservoir, autonomie, arrêts carburant, apprentissage par véhicule | développé, tests JVM ; écrans vérifiés par captures sur ordinateur ; **aucun véhicule réel** |
| Rentabilité d'un détour carburant : litres manquants à chaque pompe, carburant et temps du détour (aller et retour retranchés de l'autonomie), sortie d'une autoroute à péage signalée jusque dans le résumé (prix du péage **inconnu, non compté**), réservoir de taille inconnue dit « suite non vérifiée » | développé, tests JVM et Robolectric ; **jamais essayé sur téléphone ni en voiture** |
| Stations de supermarché et enseignes préférées, suivies seulement si l’enseigne est assez sûre, jamais au prix d’un long détour ; une enseigne seulement probable pèse moitié moins et est dite telle ; automate 24 h/24 signalé | développé, tests JVM et Robolectric ; **jamais essayé sur téléphone ni en voiture** ; attend le nouveau fichier des enseignes |
| Hybride rechargeable : batterie d'abord, puis carburant ; niveau saisi suivi en roulant, coût des deux énergies ; compté tout au carburant (et dit) si la capacité ou le niveau manque | développé, tests JVM ; non essayé sur émulateur ni téléphone ; **aucun véhicule réel** |
| Surconsommation réelle vue en route : 88 % à mi-parcours (Alpha 5 : 86 %, Alpha 6 figée : 72 %) | rejeu sur ordinateur de cinq trajets d'une e-208 ; correction non essayée en voiture |
| Retour depuis la destination : « retour à vérifier » quand puissance, durée ou route manquent ; averti une fois en route si l'arrivée passe sous ce que le retour demandait | développé, tests JVM ; **jamais essayé sur téléphone ni en voiture** ; retour vers un domicile ailleurs estimé à vol d'oiseau majoré, pas par la route |
| Rejeu privé des trajets réels (`tools/volt/energy_bench`) | essayé sur cinq trajets électriques ; service de prêt des testeurs **non déployé** ; aucun trajet essence, diesel ou hybride |
| Itinéraire économique selon le véhicule | développé, tests JVM ; sur [six trajets types](reviews/ITINERAIRE_ECONOMIQUE_6CAS.md) il garde toujours l'itinéraire recommandé ; **non essayé en route** |
| OBD2 standard (niveau, débit, type de carburant) pour les voitures sans batterie | développé, simulateur ; **aucune voiture réelle** |
| Trafic signalé devant, noté à côté de chaque prévision sans changer les chiffres | développé, tests JVM ; **non essayé en route** |
| Trajet hors de France : dit que les bornes ou stations y sont inconnues, au lieu de « aucune » | développé, tests JVM ; données de recharge et de carburant hors de France **à faire** |
| Recharge proposée en route si la batterie baisse plus vite que prévu : une question (« Ajouter l'arrêt » / « Continuer »), refus respecté tant que la situation ne change pas, guidage conservé pendant le calcul | développé, tests JVM et `routing_tests` ; écran, voix et JNI compilés seulement ; **non essayé sur téléphone, en voiture ni dans Android Auto** |

## Alpha 5 (à l'étude, non développé)

Demandé par Guillaume le 18/12/2026. **Pas développé dans l'Alpha 4** : études seulement. L'Alpha 4 garde le planificateur actuel (20 min perçues par arrêt, 5 arrêts sur Royan) ; ces pénalités restent dans l'objectif du choix et ne sont jamais ajoutées au temps affiché (§11.C de [`reviews/ALPHA4_GLOBAL_REVIEW.md`](reviews/ALPHA4_GLOBAL_REVIEW.md)).

### Trois stratégies de recharge réglables : Rapide, Équilibré, Confort

Un choix dans les préférences du véhicule, qui règle ensemble des paramètres existants de `PlannerPreferences` au lieu de les exposer un par un. Valeurs à fixer par simulation (Royan, Amiens, trajets d'essai) puis par Guillaume :

| Paramètre | Rapide | Équilibré (actuel) | Confort |
|---|---|---|---|
| Pénalité perçue par arrêt (`extraStopPenaltyS`) | 0 à 5 min : le temps réel le plus court, quitte à s'arrêter plus souvent | 20 min (valeur actuelle) | 30 à 40 min : moins d'arrêts, plus longs |
| Valeur du temps (`ChargeChoicePrefs.secondsPerEuro`, aujourd'hui FAST / BALANCED / ECONOMY) | faible : l'argent pèse peu | 2 min par euro | à décider : le confort ne dit rien du prix, la stratégie de prix resterait peut-être un réglage séparé |
| Niveau minimal à l'arrivée en borne / à destination (`stationMinSocPercent`, `arrivalMinSocPercent`) | 10 % / 15 % (jamais sous le plancher prudent) | 10 % / 15 % | plus haut (par exemple 15 % / 20 %) : moins de stress |
| Niveau de charge maximal (`maxChargeSocPercent`) | 80 % environ : la courbe ralentit au-delà | 90 % | 90 à 95 % : moins d'arrêts au prix de charges lentes |

Points à étudier : les noms à l'écran (« Confort » ne doit pas laisser croire à une garantie de place ou de disponibilité), le lien avec la stratégie de prix existante (fusion ou deux réglages), et l'affichage : le temps réel reste le seul temps affiché, quelle que soit la stratégie, et la carte d'une route peut dire « 1 arrêt de moins, 8 min de plus ».

### Optimiser l'énergie rechargée à chaque borne

Aujourd'hui, à chaque borne, le planificateur charge juste assez pour atteindre la borne suivante choisie avec sa marge ; « charger plus ici et sauter une borne » est exploré, mais pas « charger plus ici pour charger moins à la borne suivante, qui reste obligatoire ». Or une recharge plus importante sur une borne rapide peut réduire le temps passé sur une borne plus lente, même quand les deux arrêts restent nécessaires (par exemple +10 points à 150 kW pour 10 points de moins à 50 kW).

Pistes :
- le Dijkstra sur (borne, niveau en %) connaît déjà la puissance de chaque borne et la courbe du véhicule (`chargeSeconds`, cache par puissance) : il suffit d'explorer plusieurs niveaux de départ par borne (le niveau nécessaire, puis par pas de quelques points jusqu'à `maxChargeSocPercent`) au lieu du seul niveau nécessaire ;
- l'arbitrage se fait en ±kWh : chaque kWh de plus à la borne rapide coûte son temps sur la courbe à ce niveau (lente au-dessus d'environ 50 % sur la e-208) et économise le temps de ce même kWh à la borne lente à son niveau ; le prix au kWh des deux bornes entre aussi en jeu avec la valeur du temps ;
- coût de calcul : plus d'arêtes par état, à mesurer sur Royan (aujourd'hui quelques centaines de millisecondes) ; un pas de 5 points peut suffire ;
- le contrôle de route (`PlanCheck`) et l'affichage doivent suivre la cible choisie, pas recalculer « juste assez ».

- ⬜ Étude des trois stratégies (valeurs, simulations, libellés)
- ⬜ Étude de l'optimisation des quantités rechargées (prototype JVM, gain mesuré sur les scénarios)

## Après la 6.1 : mises à jour à distance (27/12, PR 286)

Détails et limites : [REMOTE_UPDATES.md](REMOTE_UPDATES.md). Tests automatiques seulement, rien d'essayé sur un téléphone.

- 🟡 Tables nationales signées (véhicules, bornes, tarifs, péages, réglages bornés), retour arrière, diffusion progressive : codé et testé en JVM, aucune publication sur le serveur
- 🟡 Google Play In-App Updates en mode flexible : codé, testé avec le simulateur de Google ; l'essai réel demande deux versions successives sur Google Play
- 🟡 Écran Réglages > Mises à jour : codé et testé
- ⬜ Lecture des tables sans compte testeur (configuration du serveur)
- ⬜ Nouvelles cartes sans nouvelle version Google Play : interrupteur prêt, éteint
- ⬜ Styles de carte à distance : impossible aujourd'hui, styles compilés

## Alpha 6 : Android Auto (section 9 du cahier du 22/12)

| Sujet | État |
|---|---|
| Recherche vocale : défauts de l'écran de recherche corrigés, diagnostic sans texte recherché | développé, tests JVM et Robolectric ; cause en voiture **non prouvée**, non essayé sur DHU ni en voiture |
| Essai du micro dans l'Aide (diagnostic temporaire, versions debug, Android 13+) | développé ; non essayé, ni sur téléphone ni en voiture |
| Écran véhicule et batterie en deux lignes (origine du niveau, correction à l'arrêt, choix du véhicule) | développé, tests Robolectric ; non essayé |
| Écran adapté à la motorisation (ni batterie ni recharge en essence, diesel ou hybride simple) | développé, tests Robolectric ; non essayé  |
| Ligne carburant (reste, autonomie ou plein à prévoir, litres et coût du trajet) | développé, tests Robolectric ; non essayé |
| Station-service proposée en route, « Avez-vous fait le plein ? » | décision du fil énergie ; affichage commun avec les recharges, tests Robolectric ; non essayé |
| Recharge proposée en route, répondue depuis la voiture (tableau de questions commun) | développé, tests Robolectric ; non essayé |
| Une alerte par question, signe critique, résultat de l'ajout d'arrêt | développé, tests JVM et Robolectric ; non essayé |
| Événements routiers le long de l'itinéraire (liste et alerte sans voix) | affichage développé, tests JVM et Robolectric ; branché sur le fichier national ; demande le relais en service et le réglage trafic allumé ; non essayé |
| Guidage conservé à la déconnexion de la voiture | test automatique ; non essayé avec une vraie liaison |
| Confirmation après pause, niveau après recharge, charge à destination | affichage prêt ; le fil énergie ne pose pas encore ces questions |

## Phase 1 : fondations

- ✅ Clone, sous-modules, compilation d'Organic Maps sans modification (googleDebug arm64)
- ✅ Audit des points d'accroche (Android Auto, routage, recherche, réglages)
- ✅ Identité Volt, id `fr.hexoria.volt`
- ✅ APK compilé
- ✅ CI GitHub Actions (`volt-android.yaml`) : tests, lint, APK debug arm64
- ✅ Fork GitHub `GuillaumeDavid23/volt` et push
- ✅ Installation sur le S26 Ultra (APK debug de la CI, commit `33905b18`, 15/12/2026)
- 🟡 Android Auto : VoltNav Debug visible et activable dans le lanceur Android Auto du S26 Ultra (installé via King Installer, 16/12/2026). Navigation pas encore essayée sur DHU ni en voiture (voir `ANDROID_AUTO.md`)
- ⬜ Distribution officielle compatible Android Auto (Play Console : partage interne d'application, puis test interne)

## Phase 2 : données du véhicule

- ✅ Garde-fou lecture seule, parseur ELM327, PID e-CMP sourcés
- ✅ Simulateur étiqueté « SIM »
- 🟡 Transport Bluetooth SPP, reconnexion, détection de veille
- 🟡 Transport BLE (Vgate iCar Pro), recherche et permissions : écrit, jamais essayé sur le boîtier
- 🟡 Laboratoire OBD2 (valeurs brutes et décodées, confiance, simulateur, journal exportable, relevés CSV, approbation du SoC par le conducteur) : écrit, non essayé sur téléphone
- 🟡 Saisie manuelle du niveau de batterie (repli, périmée après 30 min) et provenance affichée : écrit, testé en JVM, non essayé sur téléphone
- 🟡 Estimation continue du niveau entre deux mesures (GPS + modèle, incertitude affichée, recalage sur mesure) : écrit, testé en JVM, non essayé en voiture
- ⬜ Campagne d'essais e-208 puis Kona (`OBD2_TEST_PROTOCOL.md`) : compatibilité réelle **expérimentale** d'ici là
- ✅ Profils e-208 2019-2023 et 2023+, Kona 1re et 2e génération, sourcés (tests JVM) ; générations sans source tenues hors navigation
- 🟡 Écran Réglages > Véhicule électrique
- ✅ Adaptateur acheté : Vgate iCar Pro BLE 4.0, reçu le 17/12/2026
- ⬜ Premier essai à l'arrêt sur la e-208 (`OBD2_FIRST_TEST.md`) : SoC, puis tension, courant (signe), SoH
- ⬜ Validation sur la e-208 à trois niveaux de batterie avant de marquer le SoC « validé sur la voiture »
- ⬜ Option 11 kW AC de la voiture à vérifier

## Phase 3 : planification électrique

- ✅ Courbe de charge, modèle énergétique, planificateur (tests unitaires)
- ✅ Pack IRVE compact embarqué (`tools/volt/irve_pack.py`, 44 484 stations, 1,1 Mo), lecture et index testés
- ✅ Mise à jour du pack à la demande depuis l'app (Réglages > Véhicule électrique) : sortie identique au script sur le fichier national complet ; 9 tests fonctionnels réussis sur le S26 Ultra le 15/12/2026 (voir `IRVE_REVIEW_REPORT.md`)
- 🟡 Profil de route côté Java (`nativeGetRouteEnergyProfile` : points, distance, temps, altitude) et projection des bornes
- 🟡 Insertion automatique des arrêts comme points intermédiaires (au calcul d'itinéraire, une fois par destination)
- 🟡 TripEnergyMonitor : apprend la consommation réelle par tronçon entre deux recharges, facteur persistant
- ⬜ Recalcul des arrêts pendant la navigation si la batterie baisse plus vite que prévu

## Phase 4 : interface

- ⬜ Pastille batterie et autonomie sur la carte du téléphone
- 🟡 Panneau de navigation : arrivée, durée, distance, vitesse affichée une seule fois, batterie estimée à l'arrivée si lecture fraîche (compilé, non essayé sur téléphone)
- ⬜ Panneau de navigation : prochain arrêt de recharge, durée de recharge
- 🟡 Android Auto : batterie dans les barres d'actions
- 🟡 Android Auto : texte à côté de l'heure d'arrivée, « Arrivée ≈ 18 % » ou « ⚡ Recharge dans 85 km » (compilé, testé en JVM pour la distance ; affichage par l'hôte non vérifié)
- 🟡 Android Auto : catégorie « Borne de recharge » en tête des catégories, à la place du carburant (compilé ; résultats OpenStreetMap, pas encore le pack IRVE)
- 🟡 Android Auto 6.1 : « Démarrer » attend la vérification de l'autonomie et des recharges, position absente ou perdue signalée (tests JVM ; ni DHU, ni voiture)
- ⬜ Android Auto : arrêts de recharge comme destinations du trajet (tableau de bord), bornes IRVE dans la recherche
- 🟡 Direction visuelle Volt : jetons de couleur jour/nuit, typographie, composants, cartes de jour et de nuit harmonisées (palette ardoise et marine), carte nocturne contrastée (interface vue au démarrage sur le S26 Ultra ; finitions compilées, non essayées)
- 🟡 Marqueur mini voiture 3D, couleur et halo réglables dans Paramètres > Apparence de navigation (compilé ; le premier APK plantait au lancement sous Vulkan, corrigé dans 3771137d, démarrage confirmé sur le S26 Ultra ; modèle crossover et halo réduit à essayer)
- 🟡 Barre de catégories (bornes, parking, restauration) à la place du menu circulaire
- 🟡 Alerte d'autonomie insuffisante et « recharge prévue » dans le panneau et sur Android Auto (testé en unitaire, non essayé sur téléphone)
- 🟡 Instructions de manœuvre localisées (TalkBack, route sans nom) (compilé, non essayé sur téléphone)
- 🟡 Pictogrammes de manœuvre redessinés au style Volt, instruction écrite sous la distance, compteur sombre la nuit, bulles d'alternatives en pastilles (compilé, non essayé sur téléphone)
- 🟡 Android Auto : bandeau de manœuvre marine et bouton « Démarrer » bleu VoltNav, nom et icône VoltNav (icône vue dans le lanceur Android Auto ; le reste compilé, non vu)
- 🟡 Voiture 3D 6.2 : roues, vitres, rétroviseurs, reflets, ombre portée, feux arrière et phares la nuit (images et tests sur PC avec OpenGL ; ni Vulkan, ni émulateur, ni téléphone, ni voiture)
- ⬜ Android Auto : marqueur et style de carte Volt (même moteur que le téléphone, à vérifier sur DHU)
- 🟡 Interface VoltNav 2.0, lot 1 : système de design global, splash natif animé, paramètres en 10 catégories, écrans Véhicule / OBD2 / Recharge / À propos, menu et dialogues, logos Organic Maps remplacés (captures Robolectric ; non essayé sur téléphone)
- 🟡 Cap stabilisé à l'arrêt pendant le guidage voiture, libellés de routes plus lisibles la nuit et sur le tracé, bouton favoris masqué en guidage (compilé et testé en JVM, non essayé en voiture)
- 🟡 Interface VoltNav 2.0, lot 2 : recherche, encart borne IRVE des fiches, batterie et arrêts dans la préparation d'itinéraire, cartes hors ligne, états vides (codé et testé hors téléphone, favoris et bouton Démarrer compris, corrections du verdict GO faites ; essais réels restent à faire, voir `docs/design/UI_2_0_LOT2_REPORT.md`)
- 🟡 VoltNav Voice : option E validée ; écran « Voix de navigation » et branchement sur la navigation derrière un interrupteur expérimental éteint par défaut, repli sur la voix système, Laboratoire vocal corrigé ; compilé et testé en JVM, **jamais essayé sur téléphone ni en voiture** (voir `VOICE.md`)
- ⬜ VoltNav Voice, backlog de la relecture du 16/12 (GO alpha expérimental à 0eae5da0) : vérification physique des chevauchements audio malgré la pause de 200 ms ; annonces batterie sur `VoltVehicle.snapshot()` après fusion de la PR #9 ; alertes de la PR #10 sur `VoltNavVoice.announce()`
- 🟡 VoltNav Natural (Pocket TTS intégré, Alpha 2, interrupteur éteint par défaut) : export ONNX, socle Kotlin testé en JVM, moteur Android (ONNX Runtime 1.28), gestion dans les réglages et laboratoire développés ; rien d'essayé sur téléphone, en voiture ni dans Android Auto ; modèles publiés en pré-release `voltnav-natural-fr6-1` le 16/12 (voir `reviews/GLOBAL_REVIEW_NATURAL.md`, `NATURAL_RELEASE.md`, `licenses/VOLTNAV_NATURAL.md`)
- ⬜ VoltNav Voice : mesures sur le S26 Ultra, écoute à l'aveugle, choix de la voix recommandée, essais routiers et Android Auto, activation par défaut

## Phase 5 : améliorations

- 🟡 Disponibilité temps réel (IRVE dynamique, indicative) : fichier réduit par le serveur VoltNav et lu automatiquement (`tools/volt/chargers_live`), testé sur ordinateur ; service ouvert le 29/12/2026, rien vu sur téléphone. Prochaine borne hors service en route : une borne compatible est proposée, l'itinéraire ne change qu'après accord ; testé sur ordinateur seulement
- ⬜ Météo, tarifs, multi-véhicules
- 🟡 Trafic temps réel : étude des flux ouverts Bison Futé / DIR et moteur Kotlin indépendant des fournisseurs, durci après la contre-expertise du 16/12 (testé en JVM sur extraits réels ; dans l'app, affichage seul derrière un interrupteur éteint par défaut, « Infos trafic (expérimental) » dans les alertes de conduite : prochain événement signalé à moins de 100 m de l'itinéraire dans les 30 km, bandeau du panneau de navigation, jamais essayé sur téléphone ; non branché dans le routage, fermetures automatiques interdites tant que l'appariement n'est pas validé sur la carte réelle ; aucune couverture des autoroutes Sanef, aucune vitesse plaçable dans la Somme et le Pas-de-Calais). Relais mutualisé sur le VPS conçu, non déployé. Voir `reviews/GLOBAL_REVIEW_PR11.md`
- 🟡 Aide à la conduite (radars) : zones de danger en France sans position des radars, rien dans les pays dont la loi n'est pas vérifiée, avertissement vocal de dépassement en option ; alertes radars d'Organic Maps coupées (elles donnaient la position exacte, interdite en France). Testé en JVM et compilé, **pas essayé sur téléphone ni dans Android Auto** (alerte et texte de trajet ajoutés à Android Auto, non vus sur un écran réel). Défaut corrigé en 6.1 : le pays n'était jamais cherché, donc aucune zone n'avait pu s'afficher jusque-là. Voir `reviews/pr11-radars.md`
- ⬜ Recevoir une adresse ou un lieu partagé en texte depuis une autre app (partage Android vers VoltNav) : n'existe pas aujourd'hui (aucune réception déclarée), relevé par la campagne émulateur 6.1 ; reporté après la 6.1 (fiabiliser l'existant d'abord). Les liens geo: s'ouvrent déjà.

## Notifications

- 🟡 Notification de navigation VoltNav : icône, manœuvre + distance + rue, arrivée / durée / distance restantes, actions voix, ouvrir, arrêter, rafraîchissement limité (compilé et testé en JVM, non essayé sur téléphone)
- 🟡 Live Update Android 16 (puce de barre d'état, Now Bar Samsung) avec barre de progression (non vérifié sur One UI)
- 🟡 Alertes de conduite (batterie faible et critique, recharge anticipée en trois niveaux selon la réserve, arrêt hors de portée, borne proche sur l'itinéraire, lecture perdue, arrivée), trois canaux, voix par la file VoltNav, désactivées par défaut (testé en JVM, non essayé sur téléphone)
- ⬜ Affichage des alertes dans Android Auto (`DrivingAlertBoard`, PR #7) et entrée dans le hub de réglages (PR #8)
- ⬜ Arrêts de recharge sur la barre de progression
- ⬜ Nom « VoltNav » dans l'en-tête (chantier branding Android)

## Routing Engine 2.0

Détail et mesures : [ROUTING_ENGINE_REVIEW.md](ROUTING_ENGINE_REVIEW.md).

- 🟡 Profils Intelligent / Économique / Rapide / Confort dans le moteur C++ (coût de sélection seulement, durée affichée inchangée ; testés en unitaire et au benchmark, jamais conduits)
- 🟡 Choix des 3 itinéraires (sans péage, sans péage différent, péage si plus rapide ou plus confortable) et mesure de recouvrement (testés, pas encore appelés par l'app)
- 🟡 Hystérésis de recalcul (fonction testée, pas encore branchée)
- 🟡 Distance le long du trajet jusqu'aux étapes (C++ testé, JNI à faire par le fil Android Auto)
- ✅ Benchmark reproductible Somme / Pas-de-Calais / Lille, moteur upstream contre profils VoltNav (`tools/volt/routing_bench/`)
- 🧪 Choix du profil dans les réglages (Navigation › Moteur d'itinéraires expérimental, éteint par défaut ; PR #13, #38)
- ⬜ Vraie deuxième route sans péage (méthode de pénalité)
- ⬜ Trafic branché sur le moteur (avec la PR #11)
- ⬜ Recherche périodique d'une meilleure route pendant la navigation
- ⬜ Consommation apprise par véhicule utilisée par le moteur
- ⬜ Nouvel écran de préparation d'itinéraire et panneau de navigation

## Alpha 4 ou ultérieure (idée) : Smart Journey, pauses intelligentes

Demandé par Guillaume le 17/12/2026. La pause repas, pendant une recharge ou sans, est codée (27/12/2026), non essayée sur téléphone : voir [MEAL_BREAK.md](MEAL_BREAK.md). Le reste est une idée.

Objectif : rendre les longs trajets plus agréables pour tous les véhicules, électriques comme thermiques. Quand un trajet traverse une plage horaire habituelle de repas, VoltNav propose, de façon facultative, une pause déjeuner ou dîner.

Choix proposés au conducteur :
- fast-food, restaurant, boulangerie ou sandwicherie, épicerie ou aire de service ;
- enseigne précise (par exemple Burger King, McDonald's, KFC) ;
- durée souhaitée de la pause ;
- aucune pause.

Pour un véhicule électrique, le moteur combine les pauses repas et les arrêts de recharge. Le temps du repas ne s'ajoute pas à celui de la recharge quand les deux ont lieu en même temps.

Critères à prendre en compte :
- l'heure estimée de passage ;
- les horaires d'ouverture, quand ils sont connus ;
- les préférences du conducteur ;
- la distance à pied entre la borne et le commerce ;
- le détour routier réel ;
- la durée du repas et celle de la recharge ;
- le coût énergétique supplémentaire ;
- la compatibilité et la disponibilité connue des bornes ;
- la faisabilité énergétique du trajet.

Règles :
- ne jamais présenter un commerce comme ouvert, ou équipé d'un service, quand cette information est inconnue ;
- ne pas imposer de détour excessif pour une préférence d'enseigne ;
- rester simple et facultatif, avec des préférences mémorisables ;
- rester indépendant des services payants autant que possible.

Pistes techniques :
- réutiliser Places Engine, Routing Engine, Smart Range et le planificateur de recharge (EVRoutePlanner), sans moteur concurrent ;
- placer l'algorithme dans `libs/ev` pour la portabilité iOS ;
- vérifier la licence de chaque source d'horaires ou d'enseignes avant usage.

Extensions possibles à terme : pauses café, toilettes, repos, animaux, bébé, courses, nuit à l'hôtel.

- 🟡 Étude (horaires et licences faits, enseignes non)
- 🟡 Pause repas facultative (tous véhicules), heures et enseigne réglables : codée, testée automatiquement seulement
- 🟡 Pause repas combinée à la recharge (électrique) : codée, testée automatiquement seulement
- ⬜ Autres types de pauses

## Alpha 5.1 : programme de testeurs privés (prototype sur branche)

Demandé par Guillaume le 22/12/2026, en parallèle de l'Alpha 5. Description et mise en service : [`TESTERS.md`](TESTERS.md).

| Point | État |
|---|---|
| Serveur des testeurs, back-office, niveaux de partage dans la télémétrie | développés, tests automatiques ; **déployés et fermés** sur le VPS depuis le 23/12 (aucune inscription publique) |
| Inscription, partages, signalements, missions, versions retenues dans l'application | développés, tests JVM et captures Robolectric ; **non essayés sur téléphone, en voiture ni dans Android Auto** |
| Pages du programme et de l'invitation | développées ; **non publiées**, texte de confidentialité à valider |
| Bascule K1 et conservation des données entre versions | à faire sur le téléphone de Guillaume ; ne bloque plus les proches (Google Play) |

## Rendez-vous de l'agenda (demandé le 31/12/2026)

- 🟡 Rendez-vous avec un lieu proposés dans le volet d'accueil, trajet direct quand l'adresse est reconnue ([AGENDA.md](AGENDA.md)) : codé, testé sur ordinateur seulement, jamais essayé sur téléphone
- ⬜ Android Auto, iPhone

## Aires d'autoroute annoncées (demandé le 31/12/2026)

- 🟡 Sur un long trajet, prochaine aire à l'écran et à la voix, avec recharge, restauration, carburant et toilettes ([MOTORWAY_AREAS.md](MOTORWAY_AREAS.md)) : codé, testé sur ordinateur et sur émulateur, jamais essayé sur téléphone ni en voiture
- ⬜ Écran Android Auto, iPhone

## Alpha 6 : testeurs Android par Google Play, télémétrie

Préparation et actions de Guillaume : [`PLAY_INTERNAL_TEST_PREP.md`](PLAY_INTERNAL_TEST_PREP.md).

| Point | État |
|---|---|
| Variante `googlePlaytest` (`fr.hexoria.volt`, non débogable) | développée ; bundle arm64 compilé **non signé** et contrôlé ; **jamais installé** |
| Première ouverture sans invitation, pseudonyme facultatif, page Android et iPhone | développées, tests automatiques ; **non essayées sur téléphone ni émulateur** |
| Télémétrie : preuve de la batterie, écran de voiture, santé par version, téléphone et véhicule | développée, tests automatiques ; **déployée** sur le VPS le 23/12 (`dab0588d`) |
| Compte Google Play, clé d'envoi, licence Organic Maps | **attendus de Guillaume** |
| Android Auto en voiture depuis Google Play | **à valider sur matériel réel** |
