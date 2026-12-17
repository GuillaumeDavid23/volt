# Avancement de VoltNav

Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json`. Ne pas modifier à la main. Dernière mise à jour : 2026-12-17T10:19:04+00:00. Tableau de bord : `PROJECT_STATUS.html`.

**Avancement global pondéré : 57 %** (pondération = importance × complexité de chaque chantier).

Règle : une sous-tâche ne compte entièrement que lorsqu'elle atteint son niveau cible (téléphone ou voiture pour tout ce que voit le conducteur). Développé = 30 %, intégré = 45 %, testé automatiquement = 60 %, émulateur = 75 %, téléphone = 90 %, voiture = 100 % du niveau voiture.

| Chantier | Avancement | Validation réelle | État | Étape en cours | Compilation | PR | Dernière activité |
|---|---|---|---|---|---|---|---|
| Alpha 2 stabilisée | 76 % | Intégré | En attente | Essais de Guillaume sur S26 et en voiture | verte | [#44](https://github.com/GuillaumeDavid23/volt/pull/44) | 2026-12-17 10:18 |
| Alpha 3 : fiabilisation et planificateur | 63 % | Testé automatiquement | En cours | Rejeux émulateur de l'APK de fiabilisation (941a2eed) sur le PC | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |
| Choix multicritère des bornes | 58 % | Développé | En cours | Code poussé sur la PR 43, compilation CI | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |
| Reprise de trajet | 64 % | Testé automatiquement | En cours | Codé dans la fiabilisation, scénario émulateur 5 en attente | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |
| Tests Android et qualité | 80 % | Intégré (1 à faire) | En cours | Rejeux de l'APK Alpha 3 de fiabilisation | verte | [#41](https://github.com/GuillaumeDavid23/volt/pull/41), [#45](https://github.com/GuillaumeDavid23/volt/pull/45), [#46](https://github.com/GuillaumeDavid23/volt/pull/46), [#47](https://github.com/GuillaumeDavid23/volt/pull/47) | 2026-12-17 10:18 |
| Trafic (PR 50) | 55 % | Testé automatiquement (1 à faire) | Bloqué | Licences Bison Futé Action B/C analysées, socle libs/ev non branché | en échec | [#50](https://github.com/GuillaumeDavid23/volt/pull/50) | 2026-12-17 10:18 |
| OBD2 | 32 % | Testé automatiquement (2 à faire) | En attente | Protocole OBD2 Alpha 3 prêt, boîtier Vgate reçu | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |
| Android Auto | 30 % | Intégré (2 à faire) | En attente | Guidage et zones de danger intégrés, jamais vus sur écran de voiture | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |
| Péages | 42 % | Testé automatiquement (1 à faire) | En cours | Grilles APRR/AREA embarquées, appariement des gares à vérifier | en cours | [#43](https://github.com/GuillaumeDavid23/volt/pull/43) | 2026-12-17 10:18 |

## Alpha 2 stabilisée : 76 %

- Fil : Stabiliser et coordonner l'Alpha 2. Importance 5, complexité 3.
- Étape en cours : Essais de Guillaume sur S26 et en voiture
- Prochaine action : Classer les retours terrain ; aucun nouvel APK avant regroupement des correctifs validés
- Branche `integration/alpha-2`, commit `621da780`, PR [#44](https://github.com/GuillaumeDavid23/volt/pull/44)
- Compilation : verte ([run 50008793757](https://github.com/GuillaumeDavid23/volt/actions/runs/50008793757))
- Tests : routing_tests verts, libs/ev, Robolectric et smoke émulateur verts en CI
- Blocages : aucun
- Dépendances : Essais physiques de Guillaume
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| ✅ Démarrage sans plantage (#39) | Validé sur téléphone | Validé sur téléphone | 100 % |
| 🟡 FB-024 recherche à la saisie | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 FB-025 zoom lissé en navigation | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 FB-026 annonces de rond-point | Validé sur émulateur | Validé en voiture | 75 % |
| 🟡 FB-027 recherche vocale | Intégré | Validé sur téléphone | 50 % |
| 🟡 FB-029 arrivée confirmée / probable | Validé sur émulateur | Validé en voiture | 75 % |
| 🟡 Voix Natural (#42) | Validé sur émulateur | Validé sur téléphone | 83 % |
| ✅ Livraison APK et rapport | Intégré | Intégré | 100 % |

## Alpha 3 : fiabilisation et planificateur : 63 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 5, complexité 5.
- Étape en cours : Rejeux émulateur de l'APK de fiabilisation (941a2eed) sur le PC
- Prochaine action : Corriger d'après les rejeux, puis essai routier sur S26
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Tests libs/ev et app verts ; 17 scénarios du plan pas encore rejoués en entier
- Blocages : aucun
- Dépendances : PC de tests (rejeux émulateur); Essai routier de Guillaume
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 J1 garage multi-véhicules | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 J2 catalogue et configuration initiale | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 J3 consommation apprise et batterie | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 J4 plan de recharge et accompagnement borne | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 J5 coût du trajet | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 J6 comparaison d'itinéraires | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 J7 retours de trajet locaux | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 Planificateur fiabilisé (cycle unique, volet, chronologie) | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 Recalcul après recharge | Testé automatiquement | Validé en voiture | 60 % |

## Choix multicritère des bornes : 58 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 4.
- Étape en cours : Code poussé sur la PR 43, compilation CI
- Prochaine action : Rejeu émulateur des réglages et d'un plan Royan
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Tests unitaires libs/ev du coût perçu et des tarifs
- Blocages : aucun
- Dépendances : Fiabilisation Alpha 3
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| ✅ Étude QualiCharge et licences | Développé | Développé | 100 % |
| 🟡 Coût perçu prix / temps (3 stratégies) | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 Tarifs QualiCharge embarqués | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 Réglages Garage › Prix › Recharge | Développé | Validé sur téléphone | 33 % |
| 🟡 Disponibilité à fraîcheur stricte | Développé | Validé en voiture | 30 % |

## Reprise de trajet : 64 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 2.
- Étape en cours : Codé dans la fiabilisation, scénario émulateur 5 en attente
- Prochaine action : Rejeu émulateur (arrêt forcé puis relance)
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Tests unitaires de sauvegarde et d'expiration
- Blocages : aucun
- Dépendances : PC de tests
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 Sauvegarde locale du trajet | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 Carte « Reprendre votre trajet » | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 Recalcul depuis la position et batterie revérifiée | Testé automatiquement | Validé en voiture | 60 % |

## Tests Android et qualité : 80 %

- Fil : Mettre en place les tests Android réels. Importance 4, complexité 3.
- Étape en cours : Rejeux de l'APK Alpha 3 de fiabilisation
- Prochaine action : Déposer les comptes rendus dans alpha3/rejeux-fiabilisation
- Branche `integration/alpha-3`, commit `ca19163c`, PR [#41](https://github.com/GuillaumeDavid23/volt/pull/41), [#45](https://github.com/GuillaumeDavid23/volt/pull/45), [#46](https://github.com/GuillaumeDavid23/volt/pull/46), [#47](https://github.com/GuillaumeDavid23/volt/pull/47)
- Compilation : verte ([run 49922389502](https://github.com/GuillaumeDavid23/volt/actions/runs/49922389502))
- Tests : Smoke émulateur sur chaque APK en CI, tests instrumentés
- Blocages : Le PC de Guillaume doit rester allumé (Remote Control)
- Dépendances : aucune
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| ✅ Démarrage sur émulateur en CI (smoke) | Validé sur émulateur | Validé sur émulateur | 100 % |
| ✅ Tests instrumentés | Validé sur émulateur | Validé sur émulateur | 100 % |
| ✅ Protections GitHub (Ready to merge) | Intégré | Intégré | 100 % |
| ✅ Rejeux des retours terrain (FB) | Validé sur émulateur | Validé sur émulateur | 100 % |
| ⬜ Android Auto sur DHU | À faire | Validé sur émulateur | 0 % |

## Trafic (PR 50) : 55 %

- Fil : Intégrer trafic et alertes radars conformes. Importance 3, complexité 4.
- Étape en cours : Licences Bison Futé Action B/C analysées, socle libs/ev non branché
- Prochaine action : Réponse du fournisseur et décision de Guillaume sur les licences
- Branche `claude/project-thread-ex02pm`, commit `53e367d9`, PR [#50](https://github.com/GuillaumeDavid23/volt/pull/50)
- Compilation : en échec ([run 50022625720](https://github.com/GuillaumeDavid23/volt/actions/runs/50022625720))
- Tests : Tests unitaires du socle trafic
- Blocages : Décision de Guillaume (licences Action B/C non signées)
- Dépendances : aucune
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 Affichage trafic DIR (DISPLAY_ONLY, Alpha 2) | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 Zones de danger conformes (radars) | Testé automatiquement | Validé en voiture | 60 % |
| ✅ Analyse licences Action B/C | Développé | Développé | 100 % |
| ⬜ Influence sur l'itinéraire | À faire | Validé en voiture | 0 % |

## OBD2 : 32 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 4, complexité 3.
- Étape en cours : Protocole OBD2 Alpha 3 prêt, boîtier Vgate reçu
- Prochaine action : Essai Vgate + e-208 par Guillaume, puis niveaux de confiance d'après ses relevés
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Simulateur ELM327 et tests libs/ev
- Blocages : aucun
- Dépendances : Essai physique de Guillaume
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 Lecture BLE et laboratoire | Testé automatiquement | Validé en voiture | 60 % |
| 🟡 Association adaptateur ↔ véhicule (générique) | Testé automatiquement | Validé sur téléphone | 67 % |
| ⬜ Profil e-208 validé sur véhicule | À faire | Validé en voiture | 0 % |
| ⬜ Profil Kona validé sur véhicule | À faire | Validé en voiture | 0 % |

## Android Auto : 30 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 4, complexité 3.
- Étape en cours : Guidage et zones de danger intégrés, jamais vus sur écran de voiture
- Prochaine action : Essai DHU sur le PC ou en voiture
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Tests libs/car et libs/ev
- Blocages : Aucun essai DHU ni voiture
- Dépendances : Tests Android et qualité
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 Lanceur et guidage | Intégré | Validé en voiture | 45 % |
| 🟡 Zones de danger sur AA | Intégré | Validé en voiture | 45 % |
| 🟡 Véhicule actif suivi | Testé automatiquement | Validé en voiture | 60 % |
| ⬜ Coût et comparaison sur AA | À faire | Validé en voiture | 0 % |
| ⬜ Arrivée probable sur AA | À faire | Validé en voiture | 0 % |

## Péages : 42 %

- Fil : Fiabiliser la planification des trajets électriques. Importance 3, complexité 4.
- Étape en cours : Grilles APRR/AREA embarquées, appariement des gares à vérifier
- Prochaine action : Comparer les gares OSM aux grilles (logs VoltToll sur émulateur), puis essai routier
- Branche `claude/project-thread-ib40yx`, commit `40c399fb`, PR [#43](https://github.com/GuillaumeDavid23/volt/pull/43)
- Compilation : en cours ([run 50029625763](https://github.com/GuillaumeDavid23/volt/actions/runs/50029625763))
- Tests : Tests libs/ev et C++ des gares le long de l'itinéraire
- Blocages : aucun
- Dépendances : PC de tests
- Dernière activité : 2026-12-17T10:18:39+00:00

| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |
|---|---|---|---|
| 🟡 Prix inconnu jamais affiché gratuit | Testé automatiquement | Validé sur téléphone | 67 % |
| 🟡 APRR/AREA : grilles et gares | Testé automatiquement | Validé en voiture | 60 % |
| ⬜ Sanef et autres sociétés | À faire | Validé en voiture | 0 % |

## Mettre à jour

Voir `docs/volt/status/README.md`.
