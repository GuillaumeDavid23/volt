# Avancement de VoltNav

Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json`. Ne pas modifier à la main. Généré le 17/12/2026 15:50 (heure de Paris). Tableau de bord : `PROJECT_STATUS.html`.

**Développement : 98 % · Validation réelle : 66 %** (moyennes pondérées par importance × complexité).

- Développement = part des sous-tâches dont le code ou l'étude existe.
- Validation = niveau atteint rapporté au niveau cible (téléphone ou voiture pour ce que voit le conducteur) : développé 30 %, intégré 45 %, testé automatiquement 60 %, émulateur 75 %, téléphone 90 %, voiture 100 %. Une fonction peut être développée à 100 % et validée à 60 %.

## Livraison Alpha 3 : préparation 57 %

Périmètre gelé par Guillaume le 17/12 à 15h05 : plus de nouveau chantier fonctionnel ; bugs bloquants et régressions importantes seulement ; le reste va au backlog Alpha 4. La livraison ne dépend ni de Bison Futé ni de Smart Journey.

- ✅ Rejeux émulateur de l'Alpha 3 terminés sans régression bloquante (Satisfait) : 6353e7ce : retrait d'une recharge, Royan 20 % (Recharger d'abord à …), Abbeville 20 % conformes ; avant : 96/50/100 %, reprise, trajet terminé, changement de destination
- ✅ Non-régression vérifiée : Android Auto, OBD2, voix, réglages véhicules (Satisfait) : Fumée 6353e7ce : voix (focus audio en navigation), labo OBD2 simulé, Garage Modifier/Prix/Recharge ; aucun fichier AA/voix modifié depuis l'Alpha 2 ; Android Auto à valider en voiture
- ✅ Aucun bug bloquant ouvert (Satisfait) : Dernier bloquant (retrait d'une recharge → plan impossible) corrigé en 4fbf9474 et rejoué conforme
- ⬜ Travaux validés fusionnés (PR 43 → integration/alpha-3, « Ready to merge » vert) (À faire)
- ⬜ Vérifications finales sur le commit fusionné (CI complète + démarrage sur émulateur) (À faire)
- ⬜ APK unique versionnée avec SHA-256 et changelog (À faire)
- ✅ Procédure d'essai réel e-208 (avec et sans OBD2, S26 Ultra, Android Auto) (Satisfait) : docs/volt/ALPHA3_TEST_PROTOCOL.md (branche Alpha 3, 90d0bb7d)

Tests (commit `6353e7ce`) : 7 réussis, 0 échoués, 7 restants.

Reporté en Alpha 4 : Comparer le profil Intelligent au standard sur 5 à 10 trajets avant d'en faire le défaut; Premier couloir calculé sans les cartes du trajet (743 km au lieu de 721 km vers Royan); Durée des calculs par les bornes : mesurer sur le S26 puis réduire; « Recharger d'abord à … » : distance par la route plutôt que ×1,35; Grilles des autres sociétés de péage ; noms des gares OSM sur 20 trajets; Gares en double dans le journal VoltTolls (cosmétique); Comparaison d'itinéraires et fiche de recharge sur Android Auto; Suggestion du véhicule par l'adaptateur ; confiance OBD2 d'après les relevés; Bison Futé et Predictive Traffic (PR 50); Smart Journey, pauses intelligentes; VoltNav Vehicle Intelligence; Trafic (PR 50) › Influence sur l'itinéraire; Android Auto › Coût et comparaison sur AA; Android Auto › Arrivée probable sur AA; Péages › Sanef et autres sociétés

| Chantier | Développement | Validation | Niveau réel | À développer | À tester (Claude) | Attend Guillaume | Validé | État | Actualisé |
|---|---|---|---|---|---|---|---|---|---|
| Alpha 2 stabilisée | 100 % | 76 % | Intégré | 0 | 3 | 3 | 2 | En attente | 17/12/2026 15:10 |
| Alpha 3 : fiabilisation et planificateur | 100 % | 63 % | Testé automatiquement | 0 | 9 | 0 | 0 | En cours | 17/12/2026 15:10 |
| Choix multicritère des bornes | 100 % | 58 % | Développé | 0 | 4 | 0 | 1 | En cours | 17/12/2026 15:10 |
| Reprise de trajet | 100 % | 64 % | Testé automatiquement | 0 | 3 | 0 | 0 | En cours | 17/12/2026 15:10 |
| Tests Android et qualité | 80 % | 80 % | Intégré | 1 | 0 | 0 | 4 | En cours | 17/12/2026 15:10 |
| Trafic (PR 50) | 100 % | 73 % | Testé automatiquement | 0 | 2 | 0 | 1 | Bloqué | 17/12/2026 15:10 |
| OBD2 | 100 % | 62 % | Testé automatiquement | 0 | 0 | 4 | 0 | En attente | 17/12/2026 15:10 |
| Android Auto | 100 % | 50 % | Intégré | 0 | 3 | 0 | 0 | En attente | 17/12/2026 15:10 |
| Péages | 100 % | 63 % | Testé automatiquement | 0 | 2 | 0 | 0 | En cours | 17/12/2026 15:10 |

## Qui doit agir

### Claude doit développer (1)

- Tests Android et qualité : Android Auto sur DHU (À faire → Validé sur émulateur)


### Claude doit intégrer ou tester (26)

- Alpha 2 stabilisée : FB-024 recherche à la saisie (Testé automatiquement → Validé sur téléphone)
- Alpha 2 stabilisée : FB-025 zoom lissé en navigation (Testé automatiquement → Validé en voiture)
- Alpha 2 stabilisée : FB-027 recherche vocale (Intégré → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : J1 garage multi-véhicules (Testé automatiquement → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : J2 catalogue et configuration initiale (Testé automatiquement → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : J3 consommation apprise et batterie (Testé automatiquement → Validé en voiture)
- Alpha 3 : fiabilisation et planificateur : J4 plan de recharge et accompagnement borne (Testé automatiquement → Validé en voiture)
- Alpha 3 : fiabilisation et planificateur : J5 coût du trajet (Testé automatiquement → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : J6 comparaison d'itinéraires (Testé automatiquement → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : J7 retours de trajet locaux (Testé automatiquement → Validé sur téléphone)
- Alpha 3 : fiabilisation et planificateur : Planificateur fiabilisé (cycle unique, volet, chronologie) (Testé automatiquement → Validé en voiture)
- Alpha 3 : fiabilisation et planificateur : Recalcul après recharge (Testé automatiquement → Validé en voiture)
- Choix multicritère des bornes : Coût perçu prix / temps (3 stratégies) (Testé automatiquement → Validé en voiture)
- Choix multicritère des bornes : Tarifs QualiCharge embarqués (Testé automatiquement → Validé sur téléphone)
- Choix multicritère des bornes : Réglages Garage › Prix › Recharge (Développé → Validé sur téléphone)
- Choix multicritère des bornes : Disponibilité à fraîcheur stricte (Développé → Validé en voiture)
- Reprise de trajet : Sauvegarde locale du trajet (Testé automatiquement → Validé sur téléphone)
- Reprise de trajet : Carte « Reprendre votre trajet » (Testé automatiquement → Validé sur téléphone)
- Reprise de trajet : Recalcul depuis la position et batterie revérifiée (Testé automatiquement → Validé en voiture)
- Trafic (PR 50) : Affichage trafic DIR (DISPLAY_ONLY, Alpha 2) (Testé automatiquement → Validé en voiture)
- Trafic (PR 50) : Zones de danger conformes (radars) (Testé automatiquement → Validé en voiture)
- Android Auto : Lanceur et guidage (Intégré → Validé en voiture)
- Android Auto : Zones de danger sur AA (Intégré → Validé en voiture)
- Android Auto : Véhicule actif suivi (Testé automatiquement → Validé en voiture)
- Péages : Prix inconnu jamais affiché gratuit (Testé automatiquement → Validé sur téléphone)
- Péages : APRR/AREA : grilles et gares (Testé automatiquement → Validé en voiture)


### Attend une intervention physique de Guillaume (7)

- Alpha 2 stabilisée : FB-026 annonces de rond-point (Validé sur émulateur → Validé en voiture)
- Alpha 2 stabilisée : FB-029 arrivée confirmée / probable (Validé sur émulateur → Validé en voiture)
- Alpha 2 stabilisée : Voix Natural (#42) (Validé sur émulateur → Validé sur téléphone)
- OBD2 : Lecture BLE et laboratoire (Testé automatiquement → Validé en voiture)
- OBD2 : Association adaptateur ↔ véhicule (générique) (Testé automatiquement → Validé sur téléphone)
- OBD2 : Profil e-208 (Testé automatiquement → Validé en voiture)
- OBD2 : Profil Kona (Testé automatiquement → Validé en voiture)


### Entièrement validé (8)

- Alpha 2 stabilisée : Démarrage sans plantage (#39) (Validé sur téléphone → Validé sur téléphone)
- Alpha 2 stabilisée : Livraison APK et rapport (Intégré → Intégré)
- Choix multicritère des bornes : Étude QualiCharge et licences (Développé → Développé)
- Tests Android et qualité : Démarrage sur émulateur en CI (smoke) (Validé sur émulateur → Validé sur émulateur)
- Tests Android et qualité : Tests instrumentés (Validé sur émulateur → Validé sur émulateur)
- Tests Android et qualité : Protections GitHub (Ready to merge) (Intégré → Intégré)
- Tests Android et qualité : Rejeux des retours terrain (FB) (Validé sur émulateur → Validé sur émulateur)
- Trafic (PR 50) : Analyse licences Action B/C (Développé → Développé)


## Alpha 2 stabilisée : développement 100 %, validation 76 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Stabiliser et coordonner l'Alpha 2. Importance 5, complexité 3.
- Validation réelle : Intégré
- Étape en cours : Essais de Guillaume sur S26 et en voiture
- Prochaine action : Classer les retours terrain ; aucun nouvel APK avant regroupement des correctifs validés
- Branche `integration/alpha-2`, commit `621da780`, PR [#44](https://github.com/GuillaumeDavid23/volt/pull/44)
- Compilation : verte ([run 50008793757](https://github.com/GuillaumeDavid23/volt/actions/runs/50008793757))
- Tests : routing_tests verts, libs/ev, Robolectric et smoke émulateur verts en CI
- Blocages : aucun
- Dépendances : Essais physiques de Guillaume

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Démarrage sans plantage (#39) | Validé sur téléphone | Validé sur téléphone | 100 % | Validé |
| FB-024 recherche à la saisie | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| FB-025 zoom lissé en navigation | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| FB-026 annonces de rond-point | Validé sur émulateur | Validé en voiture | 75 % | Attend Guillaume |
| FB-027 recherche vocale | Intégré | Validé sur téléphone | 50 % | À tester (Claude) |
| FB-029 arrivée confirmée / probable | Validé sur émulateur | Validé en voiture | 75 % | Attend Guillaume |
| Voix Natural (#42) | Validé sur émulateur | Validé sur téléphone | 83 % | Attend Guillaume |
| Livraison APK et rapport | Intégré | Intégré | 100 % | Validé |

## Alpha 3 : fiabilisation et planificateur : développement 100 %, validation 63 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 5, complexité 5.
- Validation réelle : Testé automatiquement
- Étape en cours : Rejeux émulateur de l'APK de fiabilisation (941a2eed) sur le PC
- Prochaine action : Corriger d'après les rejeux, puis essai routier sur S26
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Tests libs/ev et app verts ; 17 scénarios du plan pas encore rejoués en entier
- Blocages : aucun
- Dépendances : PC de tests (rejeux émulateur); Essai routier de Guillaume

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| J1 garage multi-véhicules | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| J2 catalogue et configuration initiale | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| J3 consommation apprise et batterie | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| J4 plan de recharge et accompagnement borne | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| J5 coût du trajet | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| J6 comparaison d'itinéraires | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| J7 retours de trajet locaux | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| Planificateur fiabilisé (cycle unique, volet, chronologie) | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Recalcul après recharge | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |

## Choix multicritère des bornes : développement 100 %, validation 58 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 4.
- Validation réelle : Développé
- Étape en cours : Code poussé sur la PR 43, compilation CI
- Prochaine action : Rejeu émulateur des réglages et d'un plan Royan
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Tests unitaires libs/ev du coût perçu et des tarifs
- Blocages : aucun
- Dépendances : Fiabilisation Alpha 3

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Étude QualiCharge et licences | Développé | Développé | 100 % | Validé |
| Coût perçu prix / temps (3 stratégies) | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Tarifs QualiCharge embarqués | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| Réglages Garage › Prix › Recharge | Développé | Validé sur téléphone | 33 % | À tester (Claude) |
| Disponibilité à fraîcheur stricte | Développé | Validé en voiture | 30 % | À tester (Claude) |

## Reprise de trajet : développement 100 %, validation 64 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 2.
- Validation réelle : Testé automatiquement
- Étape en cours : Codé dans la fiabilisation, scénario émulateur 5 en attente
- Prochaine action : Rejeu émulateur (arrêt forcé puis relance)
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Tests unitaires de sauvegarde et d'expiration
- Blocages : aucun
- Dépendances : PC de tests

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Sauvegarde locale du trajet | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| Carte « Reprendre votre trajet » | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| Recalcul depuis la position et batterie revérifiée | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |

## Tests Android et qualité : développement 80 %, validation 80 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Mettre en place les tests Android réels. Importance 4, complexité 3.
- Validation réelle : Intégré (1 à faire)
- Étape en cours : Rejeux de l'APK Alpha 3 de fiabilisation
- Prochaine action : Déposer les comptes rendus dans alpha3/rejeux-fiabilisation
- Branche `integration/alpha-3`, commit `ca19163c`, PR [#41](https://github.com/GuillaumeDavid23/volt/pull/41), [#45](https://github.com/GuillaumeDavid23/volt/pull/45), [#46](https://github.com/GuillaumeDavid23/volt/pull/46), [#47](https://github.com/GuillaumeDavid23/volt/pull/47)
- Compilation : verte ([run 49922389502](https://github.com/GuillaumeDavid23/volt/actions/runs/49922389502))
- Tests : Smoke émulateur sur chaque APK en CI, tests instrumentés
- Blocages : Le PC de Guillaume doit rester allumé (Remote Control)
- Dépendances : aucune

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Démarrage sur émulateur en CI (smoke) | Validé sur émulateur | Validé sur émulateur | 100 % | Validé |
| Tests instrumentés | Validé sur émulateur | Validé sur émulateur | 100 % | Validé |
| Protections GitHub (Ready to merge) | Intégré | Intégré | 100 % | Validé |
| Rejeux des retours terrain (FB) | Validé sur émulateur | Validé sur émulateur | 100 % | Validé |
| Android Auto sur DHU | À faire | Validé sur émulateur | 0 % | À développer |

## Trafic (PR 50) : développement 100 %, validation 73 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Intégrer trafic et alertes radars conformes. Importance 3, complexité 4.
- Validation réelle : Testé automatiquement
- Étape en cours : Licences Bison Futé Action B/C analysées, socle libs/ev non branché
- Prochaine action : Réponse du fournisseur et décision de Guillaume sur les licences
- Branche `claude/project-thread-ex02pm`, commit `53e367d9`, PR [#50](https://github.com/GuillaumeDavid23/volt/pull/50)
- Compilation : en échec ([run 50022625720](https://github.com/GuillaumeDavid23/volt/actions/runs/50022625720))
- Tests : Tests unitaires du socle trafic
- Blocages : Décision de Guillaume (licences Action B/C non signées)
- Dépendances : aucune

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Affichage trafic DIR (DISPLAY_ONLY, Alpha 2) | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Zones de danger conformes (radars) | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Analyse licences Action B/C | Développé | Développé | 100 % | Validé |
| Influence sur l'itinéraire | À faire | Validé en voiture | 0 % | À développer |

## OBD2 : développement 100 %, validation 62 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 4, complexité 3.
- Validation réelle : Testé automatiquement
- Étape en cours : Protocole OBD2 Alpha 3 prêt, boîtier Vgate reçu
- Prochaine action : Essai Vgate + e-208 par Guillaume, puis niveaux de confiance d'après ses relevés
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Simulateur ELM327 et tests libs/ev
- Blocages : aucun
- Dépendances : Essai physique de Guillaume

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Lecture BLE et laboratoire | Testé automatiquement | Validé en voiture | 60 % | Attend Guillaume |
| Association adaptateur ↔ véhicule (générique) | Testé automatiquement | Validé sur téléphone | 67 % | Attend Guillaume |
| Profil e-208 | Testé automatiquement | Validé en voiture | 60 % | Attend Guillaume |
| Profil Kona | Testé automatiquement | Validé en voiture | 60 % | Attend Guillaume |

## Android Auto : développement 100 %, validation 50 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 4, complexité 3.
- Validation réelle : Intégré
- Étape en cours : Guidage et zones de danger intégrés, jamais vus sur écran de voiture
- Prochaine action : Essai DHU sur le PC ou en voiture
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Tests libs/car et libs/ev
- Blocages : Aucun essai DHU ni voiture
- Dépendances : Tests Android et qualité

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Lanceur et guidage | Intégré | Validé en voiture | 45 % | À tester (Claude) |
| Zones de danger sur AA | Intégré | Validé en voiture | 45 % | À tester (Claude) |
| Véhicule actif suivi | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Coût et comparaison sur AA | À faire | Validé en voiture | 0 % | À développer |
| Arrivée probable sur AA | À faire | Validé en voiture | 0 % | À développer |

## Péages : développement 100 %, validation 63 %

- Actualisé le 17/12/2026 15:10, dernière activité du fil le 17/12/2026 11:18 (heure de Paris).
- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 4.
- Validation réelle : Testé automatiquement
- Étape en cours : Grilles APRR/AREA embarquées, appariement des gares à vérifier
- Prochaine action : Comparer les gares OSM aux grilles (logs VoltToll sur émulateur), puis essai routier
- Branche `claude/project-thread-ib40yx`, commit `90d0bb7d`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50071833658](https://github.com/GuillaumeDavid23/volt/actions/runs/50071833658))
- Tests : Tests libs/ev et C++ des gares le long de l'itinéraire
- Blocages : aucun
- Dépendances : PC de tests

| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |
|---|---|---|---|---|
| Prix inconnu jamais affiché gratuit | Testé automatiquement | Validé sur téléphone | 67 % | À tester (Claude) |
| APRR/AREA : grilles et gares | Testé automatiquement | Validé en voiture | 60 % | À tester (Claude) |
| Sanef et autres sociétés | À faire | Validé en voiture | 0 % | À développer |

## Mettre à jour

Voir `docs/volt/status/README.md`.
