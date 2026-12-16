# Rapport global de contre-expertise VoltNav (16/12/2026)

Document unique pour la relecture indépendante (ChatGPT) : partie A, assemblage et alpha consolidée ; partie B, une section par chantier, écrite par le fil qui le porte. Niveaux de preuve distingués partout : implémenté, compilé, testé automatiquement, simulé, testé sur téléphone, testé dans Android Auto, validé sur véhicule réel. **Une CI verte n'est pas une validation matérielle.**

# Partie A : assemblage et alpha consolidée

Livrable de l'alpha (version, SHA, SHA-256, mise à jour, retour arrière, limites) : `releases/alpha-17dec.md`.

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
| Voix (#6) × saisie manuelle (#9) | `EvAnnouncements.lowBattery` n'écarte que `ESTIMATED` et ne préfixe que la simulation : un niveau saisi pourrait être annoncé comme une mesure | **Défaut d'interaction, corrigé** : #6 a rendu la vérification d'origine exhaustive (`speakable`, 0e6e67f3) ; l'intégration y ajoute `MANUAL -> false` (jamais d'annonce batterie sur une saisie), couvert par `originsAreWordedExplicitly` |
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
| CI n° 3 (`6629e892`) | Tests ev, ktlint, detekt : OK. **APK : échec** `checkGoogleDebugApkPermissions` : `CAR_FUEL` (#7) perdu dans une résolution de conflit (§7 bis). Rétabli |
| CI n° 4 (`1f19f90d`) | _en cours_ |

Aucun test n'a été désactivé ni contourné.

## 6. Modifications propres à l'intégration

- Écran Véhicule électrique adapté aux données de #9 (§3). À reprendre dans #8 ou #9 quand l'une sera rebasée sur l'autre.
- Carte Laboratoire OBD2 dans l'écran Adaptateur OBD2, deux chaînes en/fr. À reprendre dans #9 (ou #8).
- `EvAnnouncements.speakable` : branche `DataOrigin.MANUAL -> false` (#6 × #9), à reporter dans #6 quand #9 sera dans `main`.
- Liste blanche des permissions : union de #7 (`CAR_FUEL`) et #9 (`BLUETOOTH_SCAN`, `BLUETOOTH_ADMIN`).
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

Chaque section est fournie par le fil du chantier et collée telle quelle ; la tête indiquée est celle intégrée dans l'alpha quand elle est notée « intégrée ».

## PR #8 — Interface VoltNav 2.0

**Branche** `claude/project-thread-h9b4u4` · **PR** https://github.com/GuillaumeDavid23/volt/pull/8 · **Tête** `1779c90c` (10 commits sur main) · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : `docs/design/UI_2_0.md` (lot 1), `docs/design/UI_2_0_LOT2_REPORT.md` (lot 2 et contre-expertise).

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Thème global, hub de réglages (10 catégories), splash, À propos | oui | oui (CI lot 1 verte, 0aeae74f) | captures Robolectric, `SettingsTreeTest` | — | non | non | non |
| Écrans Véhicule / OBD2 / Recharge (`VoltVehicleActivity` sections) | oui | oui | captures | — | non | — | non |
| Recherche, cartes hors ligne, états vides, favoris, bouton Arrêter | oui | oui (local) | captures avant/après | — | non | — | — |
| Encart borne IRVE (`ChargerSummary`, `VoltChargerCard`) | oui | oui (local) | 9 tests JVM + captures | — | non | — | non |
| Batterie + arrêts dans la préparation (`VoltRouteSummary`) | oui | oui (local) | captures (données d'exemple) | — | non | — | non |
| Cap GPS (`HeadingPolicy`, hystérésis 6/4 km/h, rejet NaN) | oui | oui | 12 tests JVM | — | non | non | non |
| Colonne centrée paysage/tablette (dès 720 dp) | oui | oui (local) | captures paysage, tablette, police 130 % | — | non | — | — |

« Compilé (local) » : `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck :app:testGoogleDebugUnitTest` vert sur 1779c90c (environnement cloud, sans NDK). L'APK complet n'est compilé que par la CI ; CI de 1779c90c en cours au moment de l'écriture. Aucune capture Robolectric ne vaut validation du rendu de la carte.

### Corrections demandées (contre-expertise) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| `ChargerSummary` ne doit pas mélanger plusieurs bornes | Une seule station décrite (la plus proche, ex aequo par id) ; voisines listées avec leurs propres données ; puissance libellée « maximum de la station » | `libs/ev/.../ChargerSummary.kt`, `app/.../ui/VoltChargerCard.kt`, `volt_place_charger.xml` (commit 1779c90c) | `ChargerSummaryTest.describesOnlyTheNearestStationNeverAMix`, `aNeighboursDataNeverFillsAGap`, `tiesAreBrokenByIdSoTheCardIsStable` |
| Préférences historiques fonctionnelles après déplacement | 32 anciennes clés présentes, catégories attendues, clés uniques, titres de sous-écrans | `SettingsTreeTest` | 5 tests |
| Restauration des sous-écrans | Titre recalculé à chaque changement de pile (3 niveaux) | `SettingsActivity.syncTitleWithScreen` | lecture du code ; à vérifier sur téléphone |
| HeadingPolicy NaN/infini, hystérésis | Fait | `HeadingPolicy.kt` | 12 tests |
| Filtre de cap en Android Auto | Même `LocationHelper` pour téléphone et voiture | lecture du code | non essayé |
| Splash froid/chaud/sans animations | Sans animations : retrait immédiat ; chaud : pas d'écran système | `VoltSplash.kt` | captures portrait/paysage ; à vérifier sur téléphone |
| Favoris, paysage | Faits | `styles-bookmarks.xml`, `bg_card_item_*`, `values-w720dp` | captures |
| Plus d'apparence « Organic Maps recoloré » | 8 textes visibles remplacés, encart dons retiré, logos et splash VoltNav ; attributions gardées | voir rapport lot 2 §5 | `MapPlaceholderActivityReadinessTest` adapté |
| Régression OpenGL/Vulkan | La PR ne touche ni C++ ni shaders : seuls `data/styles/vehicle` (couleurs de libellés nuit, halos opaques) et les fichiers régénérés `drules_vehicle.*`, `colors.txt` | `git diff --stat origin/main...HEAD -- libs data` | rendu réel à vérifier sur téléphone (marqueur, halos, ombres) |

### Points qui dépendent d'autres fils

- **Voix (PR #6)** : son entrée `volt_nav_voice` doit être dans la catégorie `volt_cat_voice` et son intent dans `VoltSettings.bind` ; ses écrans devraient utiliser `Volt.Card`, `Volt.Row*`, `Volt.Button*`. À vérifier sur la branche d'intégration (pas de doublon avec `pref_tts_screen`).
- **OBD2 (PR #9)** : le laboratoire doit passer par `VoltObdFragment` / l'entrée `volt_obd` (Connectivité et OBD2) ; pas de second écran véhicule.
- **Android Auto (PR #7)** : textes `car_used_on_the_phone_screen`, `aa_location_permissions_request` et l'erreur de stockage de `AndroidAutoSession` nomment encore Organic Maps, laissés à la PR #7. `VoltNavBattery.look()` et `chargingStopsAheadCount()` sont disponibles pour garder la même source de vérité que le téléphone.
- Fichiers upstream touchés par la PR #8 (conflits possibles) : `PlacePageView.java`, `RoutingBottomMenuController.java`, `SettingsActivity.java`, `SettingsPrefsFragment.java`, `BaseXmlSettingsFragment.java`, `SplashActivity.java`, `MwmActivity.java`, `LocationHelper.java`, `SharingUtils.java`, `Utils.java`, `MapPlaceholderActivity.java`, `DownloadResourcesLegacyActivity.java`, `MapButtonsController.java`, `AndroidManifest.xml`, `prefs_main.xml`, `themes*.xml`, `styles*.xml`, `dimens.xml`, plusieurs mises en page (liste complète : `docs/volt/ARCHITECTURE.md`, section Interface VoltNav 2.0).

### Anomalies et risques restants

- Rien n'a été vu sur le S26 Ultra ni dans Android Auto.
- Puissance par prise absente du pack IRVE (pack v2 à décider).
- Écrans secondaires encore à la mise en page d'origine (éditeur OSM, horaires, étapes d'itinéraire, bouton Démarrer).
- Rayon de 60 m de l'encart borne : peut afficher « Bornes à 45 m » sur un commerce voisin (voulu, distance affichée).

### Prochaines étapes

Checklist téléphone : `docs/design/UI_2_0_LOT2_REPORT.md` §10 et `docs/design/UI_2_0.md` §9. Après essais : reprendre les écrans secondaires que l'essai fait remonter, bouton Démarrer, éventuel pack IRVE v2.

## PR #6 : voix (VoltNav Voice)

_Section attendue du fil de ce chantier._

## PR #7 : Android Auto

_Section attendue du fil de ce chantier._

## PR #9 : OBD2

_Section attendue du fil de ce chantier._

## Notifications

_Section attendue du fil de ce chantier._

