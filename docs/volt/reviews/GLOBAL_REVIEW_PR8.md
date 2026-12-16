# Revue PR #8 — Interface VoltNav 2.0

**Branche** `claude/project-thread-h9b4u4` · **PR** https://github.com/GuillaumeDavid23/volt/pull/8 · **Version auditée** `1779c90c` (code ; le commit qui ajoute ce fichier ne contient que de la documentation) · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : [`docs/design/UI_2_0.md`](../../design/UI_2_0.md) (lot 1), [`docs/design/UI_2_0_LOT2_REPORT.md`](../../design/UI_2_0_LOT2_REPORT.md) (lot 2 et contre-expertise). Toutes les captures : [`docs/design/ui2/`](../../design/ui2/).

### Captures (Robolectric, données d'exemple, pas de carte)

Avant à gauche, après à droite quand il y a un « avant » :

| Écran | Capture |
|---|---|
| Réglages (hub) | ![](pr8-captures/01-settings-light.webp) |
| Menu principal (sombre) | ![](pr8-captures/04-main-menu-dark.webp) |
| Splash Android 12+ (sombre) | ![](pr8-captures/02-splash-android12-dark.webp) |
| Recherche | ![](pr8-captures/20-search-light.webp) |
| Fiche borne, station unique (clair / sombre, nouveau) | ![](pr8-captures/21-place-charger-light.webp) ![](pr8-captures/21-place-charger-dark.webp) |
| Préparation d'itinéraire | ![](pr8-captures/22-route-plan-light.webp) |
| Panneau de navigation (sombre) | ![](pr8-captures/23-nav-panel-dark.webp) |
| Cartes hors ligne | ![](pr8-captures/24-offline-maps-light.webp) |
| Favoris (clair / sombre) | ![](pr8-captures/26-favorites.webp) |
| Paysage | ![](pr8-captures/adaptatif-paysage.webp) |
| Police 130 % | ![](pr8-captures/adaptatif-police-130.webp) |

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
- Fichiers upstream touchés par la PR #8 (conflits possibles) : `PlacePageView.java`, `RoutingBottomMenuController.java`, `SettingsActivity.java`, `SettingsPrefsFragment.java`, `BaseXmlSettingsFragment.java`, `SplashActivity.java`, `MwmActivity.java`, `LocationHelper.java`, `SharingUtils.java`, `Utils.java`, `MapPlaceholderActivity.java`, `DownloadResourcesLegacyActivity.java`, `MapButtonsController.java`, `AndroidManifest.xml`, `prefs_main.xml`, `themes*.xml`, `styles*.xml`, `dimens.xml`, plusieurs mises en page (liste complète : [`docs/volt/ARCHITECTURE.md`](../ARCHITECTURE.md), section Interface VoltNav 2.0).

### Anomalies et risques restants

- Rien n'a été vu sur le S26 Ultra ni dans Android Auto.
- Puissance par prise absente du pack IRVE (pack v2 à décider).
- Écrans secondaires encore à la mise en page d'origine (éditeur OSM, horaires, étapes d'itinéraire, bouton Démarrer).
- Rayon de 60 m de l'encart borne : peut afficher « Bornes à 45 m » sur un commerce voisin (voulu, distance affichée).

### Prochaines étapes

Checklist téléphone : `docs/design/UI_2_0_LOT2_REPORT.md` §10 et `docs/design/UI_2_0.md` §9. Après essais : reprendre les écrans secondaires que l'essai fait remonter, bouton Démarrer, éventuel pack IRVE v2.
