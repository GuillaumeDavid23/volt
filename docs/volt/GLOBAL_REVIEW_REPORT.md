# Rapport global de contre-expertise VoltNav (16/12/2026)

Document unique pour la relecture indépendante (ChatGPT) : partie A, assemblage et alpha consolidée ; partie B, une section par chantier, écrite par le fil qui le porte. Niveaux de preuve distingués partout : implémenté, compilé, testé automatiquement, simulé, testé sur téléphone, testé dans Android Auto, validé sur véhicule réel. **Une CI verte n'est pas une validation matérielle.**

# Partie A : assemblage et alpha consolidée

Livrable de l'alpha (version, SHA, SHA-256, mise à jour, retour arrière, limites) : `releases/alpha-17dec.md`. Synthèse de la phase de stabilisation (statut par chantier, licences, vie privée, énergie, services externes, fusion dans `main`) : `GLOBAL_INTEGRATION_REVIEW.md`.

Rédigé le 16/12/2026 pour une relecture indépendante (ChatGPT). Branche `claude/project-thread-cy78aw`. Liste courte de ce qui est intégré : `INTEGRATION_17DEC.md`. Procédure d'essai : `ROAD_TEST_17DEC.md`.

## 1. Résumé

Les chantiers validés pour l'alpha (#6, #7, #8, #9, #10, #12) sont assemblés dans une branche d'intégration, refaite à chaque push d'une PR. Après les GO de Guillaume et son autorisation du 16/12 (9h15), cette branche est fusionnée dans `main` d'un seul bloc (`GLOBAL_INTEGRATION_REVIEW.md` §2). #11 et #13 restent hors alpha. La version consolidée passe par la CI complète : tests JVM de `libs/ev`, tests Robolectric de l'app et d'Android Auto, ktlint, detekt, puis APK arm64. Cette CI a trouvé deux défauts que les branches seules ne montraient pas (§5), tous deux corrigés.

**Rien n'a été essayé sur téléphone, en voiture ni dans Android Auto.** Les vérifications sont la compilation, les tests automatiques et la relecture du code.

## 2. Méthode

- Point de départ : `main` à `3dff4b98` (v0.1.0-alpha.1).
- Ordre : #8 (UI 2.0, référence commune des écrans), puis #6, #7, #9, puis #10 (alertes, dépend de la notification et de la télémétrie), puis #12. Les PR qui ont poussé après coup ont été refusionnées par-dessus (même méthode). Fusions `--no-ff`, une par PR, pour qu'on voie ce que chaque PR apporte et comment ses conflits ont été résolus.
- Têtes intégrées : voir le tableau de `INTEGRATION_17DEC.md` (mis à jour à chaque reprise).
- Corrections propres à l'intégration : commits séparés, à reporter dans la PR concernée quand elles la concernent (§6).

## 3. Conflits techniques et résolutions

| Fichier | Conflit | Résolution | Pourquoi |
|---|---|---|---|
| `prefs_main.xml`, `SettingsPrefsFragment.java` | #6 ajoutait trois entrées Volt en tête des réglages ; #8 a réorganisé tout l'écran en 10 catégories | Version #8 ; l'entrée `volt_nav_voice` va dans la catégorie Voix (`volt_cat_voice`), au-dessus des réglages de voix existants ; son intent passe par `VoltSettings.bind` | Une seule entrée voix, un seul endroit qui relie les lignes aux écrans |
| `VoltVehicleActivity.kt` (1) | #9 ajoutait un bouton Laboratoire à l'ancien écran Véhicule, que #8 a réécrit | Carte « Laboratoire OBD2 » en tête de l'écran Adaptateur OBD2 de #8 ; le message « aucun appareil appairé » renvoie les boîtiers BLE vers la recherche du laboratoire | Le Vgate est BLE : il n'apparaît jamais dans la liste des appareils appairés, l'écran #8 seul aurait conduit à une impasse |
| `VoltVehicleActivity.kt` (2) | #9 (2e push) remplace le texte d'origine de la batterie par `VoltBatteryUi.provenanceLines` et ajoute la saisie manuelle ; l'écran #8 ne distinguait que « simulé » | Écran #8 conservé ; la ligne sous le pourcentage = texte commun de #9 (source, âge, usage par la navigation, attente d'approbation), en orange dès que la valeur n'est pas mesurée ; bouton « Saisir le niveau » ; état de liaison lu sur la source OBD2 | Sans cela une saisie manuelle se serait affichée comme une mesure |
| `VoltSetup.kt` | #8 installe le filtre de cap au démarrage ; #9 réécrit le démarrage (BLE, profils, pause en arrière-plan) | Version #9 + `VoltHeading.install()` | L'appel est idempotent (simple affectation), même si `start` est rappelé à chaque changement de réglage |
| Écran Voix de navigation (#6) | Layout d'origine hors système de design | Layout #8 fourni par le fil voix (mêmes identifiants, styles `Volt.*`) | Un seul langage visuel dans les réglages |
| Alertes de conduite (#10) | Écran sans entrée dans le hub | Ligne `volt_nav_alerts` dans Réglages › Notifications, liée dans `VoltSettings.bind` ; `SettingsTreeTest` vérifie les lignes voix et alertes | Sinon accessible seulement par les réglages Android |
| `AndroidManifest.xml` | Deux activités ajoutées au même endroit | Les deux gardées (`VoltAboutActivity`, `ObdLabActivity`) | |
| `ARCHITECTURE.md`, `ROADMAP.md`, `DECISIONS.md` | Lignes ajoutées au même endroit | Toutes gardées ; liste des points d'accroche upstream fusionnée | |

## 4. Interactions fonctionnelles vérifiées dans le code

| Interaction | Ce que fait la version consolidée | Statut |
|---|---|---|
| OBD2 → navigation | `VoltVehicle.provider` = `PriorityVehicleDataProvider[OBD2, manuel]`. Une mesure OBD2 ne nourrit la navigation qu'après approbation du conducteur dans le laboratoire (ou profil validé sur la voiture, aucun aujourd'hui) | Conforme à la demande ; testé en JVM dans #9 |
| Android Auto → calculs | Les données de la voiture (`VoltCarDataProbe`, #7) ne sont branchées sur aucun calcul ; seulement affichées dans l'Aide | Conforme |
| Batterie dans Android Auto | `VoltVehicle.shortLabel` marque « SIM » et « ✎ », « ? » si périmée ; l'arrivée n'est pas estimée sur une valeur périmée | Conforme, non vu sur la voiture |
| Notification (#4) | Une valeur saisie est étiquetée « estimation », jamais « mesure » | Conforme |
| Apprentissage de consommation | `TripEnergyMonitor` ignore tout ce qui n'est pas `MEASURED` (simulé, saisi) | Conforme |
| Planification des recharges | Utilise la dernière valeur fraîche, y compris saisie (≤ 30 min) ; le plan reste présenté comme estimation | Choix assumé de #9 : la saisie est le repli prévu |
| Voix (#6) × saisie manuelle (#9) | `EvAnnouncements.lowBattery` n'écarte que `ESTIMATED` et ne préfixe que la simulation : un niveau saisi pourrait être annoncé comme une mesure | **Défaut d'interaction, corrigé** : #6 a rendu la vérification d'origine exhaustive (`speakable`, 0e6e67f3) ; l'intégration y ajoute `MANUAL -> false` (jamais d'annonce batterie sur une saisie), couvert par `originsAreWordedExplicitly` |
| Voix × bouton Voix de la notification | Le délégué VoltNav Voice n'est appelé que si `Config.TTS.isEnabled()` : couper la voix depuis la notification coupe aussi la voix naturelle | Conforme à la lecture du code, non essayé |
| Voix × Android Auto | Même `TtsPlayer` pour le téléphone et la voiture | Non essayé : risque de double annonce ou de focus audio à vérifier (`ROAD_TEST_17DEC.md` §3 et §5) |
| Cap GPS (#8) × Android Auto | Le filtre est posé dans `LocationHelper`, commun au téléphone et à la voiture | Non essayé en voiture |
| OBD2 × arrière-plan | Pause quand l'app passe en arrière-plan **sans** navigation, reprise au premier plan ou au départ d'une navigation | Non essayé : la tenue de la liaison BLE écran éteint est inconnue |

## 4 bis. Lecture unique du véhicule (`VoltVehicle.snapshot()`, #9)

Demande de Guillaume : tous les consommateurs passent par l'instantané. #6, #7, #8 et #10 ne peuvent pas l'appeler tant que #9 n'est pas dans `main` ; le branchement est donc fait dans l'intégration (commit « Read the vehicle once through VoltVehicle.snapshot() everywhere »).

| Consommateur | Avant | Après |
|---|---|---|
| Écran Véhicule électrique (#8) | `provider.lastBattery` puis `rangeKm()` : deux lectures | `snapshot()` : pourcentage, couleur (mesuré ou non) et autonomie d'une seule lecture |
| Ligne batterie navigation et préparation d'itinéraire (`VoltNavBattery`, `VoltRouteSummary`) | `arrivalEstimate()` | `snapshot(...).arrival` |
| Planification des recharges (`VoltRouteCharging`) | `freshBattery()` + `VoltVehicle.profile` lu à part | `snapshot()` : batterie utilisable et modèle de véhicule du même instant |
| Android Auto, bouton batterie (`VoltCarUi`, #7) | `arrivalEstimate()` puis `shortLabel()` : deux lectures | `snapshot()` + nouveau `VoltVehicle.shortLabelOf(t)` (testé) |
| Android Auto, texte d'arrivée (`CarTripText.fromVehicle`, #7) | double lecture avec contrôle d'identité | `snapshot()` |
| Alertes de conduite et leur voix (`DrivingAlertCenter`, #10) | `arrivalEstimate()` puis `provider.lastBattery` | `snapshot()` |
| Voix (`EvAnnouncements`, #6) | reçoit un `BatteryState` de l'appelant ; aucun appelant dans l'app | sans objet tant qu'elle n'est branchée que via les alertes #10 |
| Notification de navigation (#4) | aucune donnée batterie | sans objet |

Restent des lectures directes de `VoltVehicle.provider` uniquement pour s'abonner aux changements (écouteurs) et dans `VoltSetup` (cycle de vie de la source), ce qui est voulu.

## 5. Tests sur la version consolidée

Commande de la CI (identique aux vérifications Volt de `CLAUDE.md`, plus l'APK et Robolectric) sur la tête de la branche d'intégration.

| Essai | Résultat |
|---|---|
| CI n° 1 (`e7d0e662`) | Tests ev, ktlint, detekt : OK. **APK : échec** `checkGoogleDebugApkPermissions` : `BLUETOOTH_SCAN` et `BLUETOOTH_ADMIN` (ajoutés par #9 pour le BLE) absents de la liste blanche. Défaut aussi présent dans #9 seule, corrigé depuis dans #9 de la même façon |
| CI n° 2 (`9abe66e8`) | **Échec ktlint** sur une ligne écrite pendant l'intégration (écran Véhicule). Corrigé ; ktlint et detekt repassés en local sur `app` et `libs/ev` |
| CI n° 3 (`6629e892`) | Tests ev, ktlint, detekt : OK. **APK : échec** `checkGoogleDebugApkPermissions` : `CAR_FUEL` (#7) perdu dans une résolution de conflit (§7 bis). Rétabli |
| CI n° 4 (`1f19f90d`) | Tout vert |
| CI n° 5 (`7aeaf5a6`) | Tout vert (APK candidat livré, versionCode 26121668) |
| CI n° 6 (`7acfcd78`) | Annulée par le push suivant (la CI annule un run en cours) |
| CI n° 7 (`5a098643`) | Tout vert, Robolectric compris (#10, #12, patch Android Auto du fil #7) |
| CI n° 8 (`846bb3f2`) | Tests ev, ktlint, detekt : OK. **APK : échec** à la configuration du module `:wear` : versionCode négatif. Cause : 102 commits datés du jour, `version.sh` produisait `261216102` (9 chiffres), multiplié par 10 par `wear`, au-delà de 2³¹. Corrigé dans `tools/unix/version.sh` (compte du jour plafonné à 99). Défaut d'origine upstream, révélé par le volume de commits du jour |
| CI n° 9 (`d60f74a9`) | Tout vert |
| CI n° 10 (#6 à `9036339e`) | voir `GLOBAL_INTEGRATION_REVIEW.md` §3 |

Aucun test n'a été désactivé ni contourné.

## 6. Modifications propres à l'intégration

- Écran Véhicule électrique adapté aux données de #9 (§3). À reprendre dans #8 ou #9 quand l'une sera rebasée sur l'autre.
- Carte Laboratoire OBD2 dans l'écran Adaptateur OBD2, deux chaînes en/fr. À reprendre dans #9 (ou #8).
- `EvAnnouncements.speakable` : branche `DataOrigin.MANUAL -> false` (#6 × #9), à reporter dans #6 quand #9 sera dans `main`.
- Liste blanche des permissions : union de #7 (`CAR_FUEL`) et #9 (`BLUETOOTH_SCAN`, `BLUETOOTH_ADMIN`).
- Plafond du versionCode (CI n° 8) : hook upstream `tools/unix/version.sh`, deux lignes.
- Voix des alertes (#10 × #6) : `VoltDriverAnnouncer` branche `DriverAnnouncements` sur `VoltNavVoice.announce`.
- Identification de l'APK : `BuildConfig.VOLT_COMMIT` (commit court) affiché dans À propos à côté de la version ; la CI suffixe le fichier APK et l'artefact par ce commit. Hook upstream : `android/app/build.gradle` (une ligne `buildConfigField`).

## 7. À valider physiquement

Tout ce qui suit dépend de l'essai du 17/12 :
- Liaison BLE avec le Vgate, veille, reconnexion, export.
- Concordance SoC OBD2 / tableau de bord sur la e-208 ; rien n'est « validé sur la voiture ».
- Voix naturelle en guidage, cohabitation avec la voix système et Android Auto.
- Interface 2.0 sur le S26 Ultra (sombre, clair, paysage, grande police).
- Le trajet combiné (OBD2 + Android Auto + voix + guidage), jamais exécuté.

## 7 bis. Vérification sémantique automatique

Pour chaque PR, chaque ligne ajoutée par rapport à `main` dans `android/` a été recherchée dans la branche consolidée. Les seules absences sont voulues : l'ancien rendu de l'écran Véhicule (#8 puis #9) remplacé par la version fusionnée du §3, l'ancien bouton du laboratoire (déplacé), l'ancienne phrase « aucun appareil appairé » (réécrite pour le BLE), les trois lignes de #6 dans `SettingsPrefsFragment` (passées dans `VoltSettings.bind`), `system_splash.xml` (supprimé par #8) et `EcmpPids.kt` (supprimé par #9). Cette vérification a trouvé une perte réelle : la permission `CAR_FUEL` de #7, retirée de la liste blanche lors d'une résolution de conflit avec #9, rétablie (et la CI l'aurait refusée).

## 8. Points à arbitrer

1. **Planification sur un niveau saisi.** Faut-il interdire la planification des recharges quand la seule source est une saisie, ou l'accepter comme aujourd'hui avec l'étiquette « estimation » ? Je recommande de l'accepter : sans OBD2 c'est la seule information réelle, et l'âge maximal de 30 min limite l'écart.
2. **Annonces vocales sur un niveau saisi.** Retenu pour l'alpha : aucune annonce batterie sur une saisie. Alternative possible : annonce d'arrivée préfixée « Niveau saisi ».
3. **Bouton « Saisir le niveau » sur l'écran principal Véhicule électrique.** Placé là parce que c'est le repli quand l'OBD2 manque ; on pourrait aussi le mettre dans la préparation d'itinéraire (lot 2 de #8).

# Partie B : chantiers

Chaque chantier dépose son rapport sur sa propre PR, dans `docs/volt/reviews/` (convention : `reviews/README.md`). Tous sont présents dans la branche consolidée. « Code audité » = version décrite par le rapport ; « intégrée » = tête de la PR assemblée dans l'alpha. Quand les deux diffèrent, l'écart est indiqué.

| Chantier | PR | Rapport | Code audité | Tête intégrée | Écart |
|---|---|---|---|---|---|
| Voix (VoltNav Voice) | [#6](https://github.com/GuillaumeDavid23/volt/pull/6) | [GLOBAL_REVIEW_PR6.md](reviews/GLOBAL_REVIEW_PR6.md), protocole [VOICE_TEST_PROTOCOL.md](VOICE_TEST_PROTOCOL.md) | `6c990800` | `9036339e` | docs seulement |
| Android Auto | [#7](https://github.com/GuillaumeDavid23/volt/pull/7) | [GLOBAL_REVIEW_PR7.md](reviews/GLOBAL_REVIEW_PR7.md) | `e686a40d` | `0ee0c07c` | docs seulement |
| Interface 2.0 | [#8](https://github.com/GuillaumeDavid23/volt/pull/8) | [GLOBAL_REVIEW_PR8.md](reviews/GLOBAL_REVIEW_PR8.md), captures `reviews/pr8-captures/` | `8e87e8d1` | `e35ea994` | docs seulement |
| OBD2 | [#9](https://github.com/GuillaumeDavid23/volt/pull/9) | [GLOBAL_REVIEW_PR9.md](reviews/GLOBAL_REVIEW_PR9.md), contrat [TELEMETRY.md](TELEMETRY.md) | `20910f3c` | `7759f752` | docs seulement |
| Alertes de conduite (notifications) | [#10](https://github.com/GuillaumeDavid23/volt/pull/10) | [GLOBAL_REVIEW_NOTIFICATIONS.md](reviews/GLOBAL_REVIEW_NOTIFICATIONS.md) | `538f4cc5` | `391991a5` | docs seulement |
| Car App Library rc01, minSdk 23 | [#12](https://github.com/GuillaumeDavid23/volt/pull/12) | description de la PR | `53cb911a` | `53cb911a` | — |

Contrats communs : télémétrie (sources, origines, fraîcheur, instantané) dans `TELEMETRY.md`, porté par #9 ; Android Auto, interface, notifications et futur moteur de routage lisent `VoltVehicle` et n'inventent pas d'autre source.
