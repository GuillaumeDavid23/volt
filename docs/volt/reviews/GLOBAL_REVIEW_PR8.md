# Revue PR #8 — Interface VoltNav 2.0

**Branche** `claude/project-thread-h9b4u4` · **PR** https://github.com/GuillaumeDavid23/volt/pull/8 · **Version auditée** `8e87e8d1` (code, corrections du verdict GO ; audit précédent : `1779c90c`) · ne pas fusionner sans accord de Guillaume.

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
| Favoris (clair / sombre, icônes posées comme le fait l'adaptateur) | ![](pr8-captures/26-favorites.webp) |
| Placeholder de recherche (clair / sombre) | ![](pr8-captures/20-search-placeholder.webp) |
| Français (réglages, véhicule, recharge, cartes, état vide) | ![](pr8-captures/francais.webp) |
| Français + police 130 % (borne, préparation, favoris, réglages) | ![](pr8-captures/francais-police-130.webp) |
| Paysage | ![](pr8-captures/adaptatif-paysage.webp) |
| Police 130 % (nouvelle fiche borne) | ![](pr8-captures/adaptatif-police-130.webp) |

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Thème global, hub de réglages (10 catégories), splash, À propos | oui | oui (CI lot 1 verte, 0aeae74f) | captures Robolectric, `SettingsTreeTest`, `SettingsInteractionTest` | — | non | non | non |
| Écrans Véhicule / OBD2 / Recharge (`VoltVehicleActivity` sections) | oui | oui | captures | — | non | — | non |
| Recherche, cartes hors ligne, états vides, favoris, bouton Arrêter | oui | oui (local) | captures avant/après | — | non | — | — |
| Encart borne IRVE (`ChargerSummary`, `VoltChargerCard`) | oui | oui (local) | 10 tests JVM + captures | — | non | — | non |
| Batterie + arrêts dans la préparation (`VoltRouteSummary`, relecture toutes les 15 s) | oui | oui (local) | captures (données d'exemple) ; rafraîchissement : lecture du code | — | non | — | non |
| Cap GPS (`HeadingPolicy`, hystérésis 6/4 km/h, rejet NaN) | oui | oui | 12 tests JVM | — | non | non | non |
| Colonne centrée paysage/tablette (dès 720 dp) | oui | oui (local) | captures paysage, tablette, police 130 % | — | non | — | — |

« Compilé (local) » : `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck :app:testGoogleDebugUnitTest` vert sur `8e87e8d1` : 292 tests, 0 échec (environnement cloud, sans NDK). L'APK complet n'est compilé que par la CI : résultat de la CI du commit livré dans la PR. Aucune capture Robolectric ne vaut validation du rendu de la carte.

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

### Corrections du verdict GO (ChatGPT, 7,6/10) — commit `8e87e8d1`

| Demande | Fait | Où | Preuve |
|---|---|---|---|
| Contraste du placeholder de recherche | Indice à 78 % de blanc (`volt_on_toolbar_hint`) au lieu du gris d'origine | `styles-text.xml`, `volt_colors.xml` | capture clair/sombre |
| Bouton Démarrer harmonisé | Pilule `volt_button_bg`, 52 dp, casse normale, `Volt.TextAppearance.Button` (la vue reste `RoutingProgressButton`) | `routing_start_button.xml`, `bg_volt_start_button.xml` | capture préparation |
| Contraste du bouton Arrêter en sombre | `Volt.Button.Stop` : fond `volt_danger`, texte `volt_on_danger` (blanc en clair, #0B1220 sur #F87171 en sombre, ≈ 7:1) | `volt_theme.xml`, `layout_nav_bottom.xml` | capture sombre, couleurs mesurées dans l'image |
| Icônes absentes sur la capture des favoris | Artefact de la scène : l'adaptateur pose les icônes à la liaison ; la scène fait désormais de même (`Graphics.drawCircleAndImage`, œil, import) | `VoltLot2Scenes.favorites` | capture |
| « Data of ? » quand la date IRVE est inconnue | « Date des données inconnue » et attribution sans date | `VoltVehicleActivity` (écran Recharge) | lecture du code |
| < 25 m n'est pas une preuve d'appartenance | Titre « Station IRVE à moins de 25 m » / « Station IRVE la plus proche, à N m » : la fiche dit une distance, plus « borne ici » | `volt_ui_strings.xml` | captures |
| Puissance max de la station ≠ puissance accessible au véhicule | Ligne distincte « Votre Peugeot e-208 (2020) accepte au plus 99 kW (CCS Combo 2) · 7,4 kW (Type 2) », seulement pour les prises communes ; propriété de la voiture (pic de la courbe DC, chargeur embarqué AC), jamais présentée comme la puissance de la borne | `ChargerSummary.vehicleLimitsKw`, `ChargingCurve.peakKw`, `VoltChargerCard.renderVehicleLimit` | `ChargerSummaryTest.vehicleLimitsAreTheCarsOwnAndOnlyForSharedConnectors` |
| Rafraîchissement du SoC dans la préparation | La ligne n'était recalculée qu'au calcul de l'itinéraire. Elle est maintenant relue toutes les 15 s pendant la préparation (même rythme que le panneau de navigation) : une nouvelle mesure apparaît, une mesure périmée disparaît | `VoltRouteSummary.bind` | lecture du code ; à vérifier sur téléphone |
| Tests d'interaction et de persistance des réglages | Interrupteurs de sous-écrans cliqués : clé écrite dans les SharedPreferences par défaut et relue après réinflation ; liste (gestion d'énergie) idem ; lignes VoltNav qui ouvrent le bon écran et la bonne section | `SettingsInteractionTest` | 3 tests Robolectric |
| Captures d'accessibilité régénérées | Police 130 % refaite avec la fiche borne actuelle | `VoltScreenshots.largeFont` | captures |
| Captures françaises | Toutes les scènes en français, plus français + 130 % sur les écrans adaptatifs ; pas de débordement vu (les noms de listes de la scène favoris restent en anglais, ce sont des données d'exemple) | `VoltScreenshots.french`, `frenchLargeFont` | 115 captures dans `voltnav-ui2/corrections-chatgpt/` (fichiers du projet) |

Non traité ici, comme demandé : refonte de la préparation d'itinéraire et du paysage, confiée au chantier Routing Engine 2.0. Rien de cela ne bloque l'alpha.

### Points qui dépendent d'autres fils

- **Voix (PR #6)** : son entrée `volt_nav_voice` doit être dans la catégorie `volt_cat_voice` et son intent dans `VoltSettings.bind` ; ses écrans devraient utiliser `Volt.Card`, `Volt.Row*`, `Volt.Button*`. À vérifier sur la branche d'intégration (pas de doublon avec `pref_tts_screen`).
- **OBD2 (PR #9)** : le laboratoire doit passer par `VoltObdFragment` / l'entrée `volt_obd` (Connectivité et OBD2) ; pas de second écran véhicule.
- **Android Auto (PR #7)** : textes `car_used_on_the_phone_screen`, `aa_location_permissions_request` et l'erreur de stockage de `AndroidAutoSession` nomment encore Organic Maps, laissés à la PR #7. `VoltNavBattery.look()` et `chargingStopsAheadCount()` sont disponibles pour garder la même source de vérité que le téléphone.
- Fichiers upstream touchés par la PR #8 (conflits possibles) : `PlacePageView.java`, `RoutingBottomMenuController.java`, `SettingsActivity.java`, `SettingsPrefsFragment.java`, `BaseXmlSettingsFragment.java`, `SplashActivity.java`, `MwmActivity.java`, `LocationHelper.java`, `SharingUtils.java`, `Utils.java`, `MapPlaceholderActivity.java`, `DownloadResourcesLegacyActivity.java`, `MapButtonsController.java`, `AndroidManifest.xml`, `prefs_main.xml`, `themes*.xml`, `styles*.xml`, `dimens.xml`, plusieurs mises en page (liste complète : [`docs/volt/ARCHITECTURE.md`](../ARCHITECTURE.md), section Interface VoltNav 2.0).

### Anomalies et risques restants

- Rien n'a été vu sur le S26 Ultra ni dans Android Auto.
- Puissance par prise absente du pack IRVE (pack v2 à décider).
- Écrans secondaires encore à la mise en page d'origine (éditeur OSM, horaires, étapes d'itinéraire).
- Puissance accessible au véhicule : limite de la voiture seulement ; la puissance réelle dépend aussi du point de charge, que le pack IRVE ne détaille pas par prise.
- Rayon de 60 m de l'encart borne : peut afficher « Station IRVE la plus proche, à 45 m » sur un commerce voisin (voulu, distance affichée).

### Prochaines étapes

Checklist téléphone : `docs/design/UI_2_0_LOT2_REPORT.md` §10 et `docs/design/UI_2_0.md` §9. Après essais : reprendre les écrans secondaires que l'essai fait remonter, éventuel pack IRVE v2.
