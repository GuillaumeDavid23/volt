# Rapport de contre-expertise : APK unifié du 17/12/2026 (PR #6, #7, #8, #9)

Rédigé le 16/12/2026 pour une relecture indépendante (ChatGPT). Branche `claude/project-thread-cy78aw`. Liste courte de ce qui est intégré : `INTEGRATION_17DEC.md`. Procédure d'essai : `ROAD_TEST_17DEC.md`.

## 1. Résumé

Les quatre chantiers en cours sont assemblés dans une branche d'intégration. Rien n'est fusionné dans `main`, aucune PR n'est fermée. La branche est refaite à chaque push d'une PR. La version consolidée passe par la CI complète : tests JVM de `libs/ev`, tests Robolectric de l'app et d'Android Auto, ktlint, detekt, puis APK arm64. Cette CI a trouvé deux défauts que les branches seules ne montraient pas (§5), tous deux corrigés.

**Rien n'a été essayé sur téléphone, en voiture ni dans Android Auto.** Les vérifications sont la compilation, les tests automatiques et la relecture du code.

## 2. Méthode

- Point de départ : `main` à `3dff4b98` (v0.1.0-alpha.1).
- Ordre : #8 (UI 2.0, référence commune des écrans), puis #6, #7, #9. Fusions `--no-ff`, une par PR, pour qu'on voie ce que chaque PR apporte et comment ses conflits ont été résolus.
- Têtes intégrées : voir le tableau de `INTEGRATION_17DEC.md` (mis à jour à chaque reprise).
- Corrections propres à l'intégration : commits séparés, à reporter dans la PR concernée quand elles la concernent (§6).

## 3. Conflits techniques et résolutions

| Fichier | Conflit | Résolution | Pourquoi |
|---|---|---|---|
| `prefs_main.xml`, `SettingsPrefsFragment.java` | #6 ajoutait trois entrées Volt en tête des réglages ; #8 a réorganisé tout l'écran en 10 catégories | Version #8 ; l'entrée `volt_nav_voice` va dans la catégorie Voix (`volt_cat_voice`), au-dessus des réglages de voix existants ; son intent passe par `VoltSettings.bind` | Une seule entrée voix, un seul endroit qui relie les lignes aux écrans |
| `VoltVehicleActivity.kt` (1) | #9 ajoutait un bouton Laboratoire à l'ancien écran Véhicule, que #8 a réécrit | Carte « Laboratoire OBD2 » en tête de l'écran Adaptateur OBD2 de #8 ; le message « aucun appareil appairé » renvoie les boîtiers BLE vers la recherche du laboratoire | Le Vgate est BLE : il n'apparaît jamais dans la liste des appareils appairés, l'écran #8 seul aurait conduit à une impasse |
| `VoltVehicleActivity.kt` (2) | #9 (2e push) remplace le texte d'origine de la batterie par `VoltBatteryUi.provenanceLines` et ajoute la saisie manuelle ; l'écran #8 ne distinguait que « simulé » | Écran #8 conservé ; la ligne sous le pourcentage = texte commun de #9 (source, âge, usage par la navigation, attente d'approbation), en orange dès que la valeur n'est pas mesurée ; bouton « Saisir le niveau » ; état de liaison lu sur la source OBD2 | Sans cela une saisie manuelle se serait affichée comme une mesure |
| `VoltSetup.kt` | #8 installe le filtre de cap au démarrage ; #9 réécrit le démarrage (BLE, profils, pause en arrière-plan) | Version #9 + `VoltHeading.install()` | L'appel est idempotent (simple affectation), même si `start` est rappelé à chaque changement de réglage |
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
| Voix (#6) × saisie manuelle (#9) | `EvAnnouncements.lowBattery` n'écarte que `ESTIMATED` et ne préfixe que la simulation : un niveau saisi pourrait être annoncé comme une mesure | **Défaut d'interaction**, signalé au fil voix ; voix naturelle éteinte par défaut, donc sans effet tant qu'on ne l'active pas |
| Voix × bouton Voix de la notification | Le délégué VoltNav Voice n'est appelé que si `Config.TTS.isEnabled()` : couper la voix depuis la notification coupe aussi la voix naturelle | Conforme à la lecture du code, non essayé |
| Voix × Android Auto | Même `TtsPlayer` pour le téléphone et la voiture | Non essayé : risque de double annonce ou de focus audio à vérifier (`ROAD_TEST_17DEC.md` §3 et §5) |
| Cap GPS (#8) × Android Auto | Le filtre est posé dans `LocationHelper`, commun au téléphone et à la voiture | Non essayé en voiture |
| OBD2 × arrière-plan | Pause quand l'app passe en arrière-plan **sans** navigation, reprise au premier plan ou au départ d'une navigation | Non essayé : la tenue de la liaison BLE écran éteint est inconnue |

## 5. Tests sur la version consolidée

Commande de la CI (identique aux vérifications Volt de `CLAUDE.md`, plus l'APK et Robolectric) sur la tête de la branche d'intégration.

| Essai | Résultat |
|---|---|
| CI n° 1 (`e7d0e662`) | Tests ev, ktlint, detekt : OK. **APK : échec** `checkGoogleDebugApkPermissions` : `BLUETOOTH_SCAN` et `BLUETOOTH_ADMIN` (ajoutés par #9 pour le BLE) absents de la liste blanche. Défaut aussi présent dans #9 seule, corrigé depuis dans #9 de la même façon |
| CI n° 2 (`9abe66e8`) | **Échec ktlint** sur une ligne écrite pendant l'intégration (écran Véhicule). Corrigé ; ktlint et detekt repassés en local sur `app` et `libs/ev` |
| CI n° 3 (`6629e892`) | _en cours au moment de la rédaction ; résultat ajouté dans `INTEGRATION_17DEC.md`_ |

Aucun test n'a été désactivé ni contourné.

## 6. Modifications propres à l'intégration

- Écran Véhicule électrique adapté aux données de #9 (§3). À reprendre dans #8 ou #9 quand l'une sera rebasée sur l'autre.
- Carte Laboratoire OBD2 dans l'écran Adaptateur OBD2, deux chaînes en/fr. À reprendre dans #9 (ou #8).
- Identification de l'APK : `BuildConfig.VOLT_COMMIT` (commit court) affiché dans À propos à côté de la version ; la CI suffixe le fichier APK et l'artefact par ce commit. Hook upstream : `android/app/build.gradle` (une ligne `buildConfigField`).

## 7. À valider physiquement

Tout ce qui suit dépend de l'essai du 17/12 :
- Liaison BLE avec le Vgate, veille, reconnexion, export.
- Concordance SoC OBD2 / tableau de bord sur la e-208 ; rien n'est « validé sur la voiture ».
- Voix naturelle en guidage, cohabitation avec la voix système et Android Auto.
- Interface 2.0 sur le S26 Ultra (sombre, clair, paysage, grande police).
- Le trajet combiné (OBD2 + Android Auto + voix + guidage), jamais exécuté.

## 8. Points à arbitrer

1. **Planification sur un niveau saisi.** Faut-il interdire la planification des recharges quand la seule source est une saisie, ou l'accepter comme aujourd'hui avec l'étiquette « estimation » ? Je recommande de l'accepter : sans OBD2 c'est la seule information réelle, et l'âge maximal de 30 min limite l'écart.
2. **Annonces vocales sur un niveau saisi.** Je recommande de ne pas annoncer « batterie faible » sur une saisie (le conducteur connaît la valeur qu'il vient de taper) et de préfixer l'annonce d'arrivée.
3. **Bouton « Saisir le niveau » sur l'écran principal Véhicule électrique.** Placé là parce que c'est le repli quand l'OBD2 manque ; on pourrait aussi le mettre dans la préparation d'itinéraire (lot 2 de #8).
