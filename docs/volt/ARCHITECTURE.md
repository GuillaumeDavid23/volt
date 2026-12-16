# Architecture de Volt

Volt est un fork d'Organic Maps. Le moteur C++ (cartes, recherche, routage, rendu) reste celui d'upstream. Volt ajoute une couche électrique en Kotlin et touche le moins possible au code existant, pour que les fusions depuis upstream restent faciles.

## Où vit le code Volt

| Emplacement | Rôle |
|---|---|
| `android/libs/ev/` (`fr.hexoria.volt.ev`) | Logique pure, sans API Android : testable en JVM |
| `android/app/src/main/java/fr/hexoria/volt/app/` | Code Android : Bluetooth, démarrage, écran véhicule, arrêts de recharge, mise à jour IRVE |
| `android/libs/car/.../screens/VoltCarUi.java` | Batterie dans les barres d'actions Android Auto |
| `android/libs/car/.../screens/VoltCarTrip.java` | Texte VE à côté de l'heure d'arrivée dans Android Auto (batterie à destination, prochain arrêt) ; logique dans `CarTripText` (ev) |
| `ev/radar/`, `app/radar/SpeedAssistCenter.kt`, `car/screens/VoltCarSpeedAssist.java` | Aide à la conduite : zones de danger en France (jamais la position d'un radar), rien dans les pays non vérifiés, avertissement de dépassement ; alertes radars d'Organic Maps coupées. Voir `reviews/pr11-radars.md` |
| `android/libs/car/.../settings/VoltCarDataProbe.java` | Diagnostic des données fournies par la voiture ; classification dans `CarReportedEnergy` (ev) |
| `android/libs/ev/.../garage/`, `cost/`, `toll/` | Alpha 3 : garage multi-véhicules et provenance (`Provenance`, `Sourced`), fichier `volt_garage.json` versionné, coût réel d'un trajet, péages par tables datées ; garage branché dans l'app par `app/VoltGarage.kt`, `VoltGarageActivity.kt` (écran « Mes véhicules ») et `VoltSetup` ; catalogue ouvert `garage/VehicleCatalog.kt` + `assets/volt/vehicle_catalog.json` (généré par `tools/volt/vehicle_catalog.py`, voir `VEHICLE_CATALOG.md`), choix par `ui/VoltVehiclePicker.kt`, offre au premier lancement `ui/VoltVehicleWelcome.kt` (rappels d'activité, aucun crochet dans le code amont) ; coût et péages pas encore branchés (`ALPHA3_PLAN.md` §10) |
| `android/app/src/main/java/fr/hexoria/volt/app/Vehicle*` | Apparence du marqueur : préférences, aperçu, écran de réglages |
| `android/libs/ev/.../voice/natural/` | VoltNav Natural (expérimental) : tokeniseur, nombres en toutes lettres, boucle Pocket TTS, téléchargement vérifié |
| `android/app/.../voice/natural/` | VoltNav Natural sur Android : moteur ONNX Runtime + AudioTrack, laboratoire, interrupteur éteint par défaut |
| `android/libs/ev/.../ui/VehicleAppearance.kt` | Modèle des préférences du marqueur (testé en JVM) |
| `tools/volt/vehicle_marker.py` | Génère `car.obj`, `car_shadow.obj`, `car.png` |
| `docs/volt/`, `docs/design/` | Documentation Volt, identité visuelle |
| `.github/workflows/volt-android.yaml` | CI Volt (règles et mesures : [CI.md](CI.md)) |

Fichiers upstream modifiés (points d'accroche, à surveiller lors des fusions) : `altitude_chart_panel.xml` (inclusion de `volt_route_vehicle`, ligne « véhicule » de la préparation du trajet, Alpha 3), `android/build.gradle` (appId), `android/settings.gradle`, `tools/unix/version.sh` (nombre de commits du jour plafonné à 99 dans le versionCode Android), `android/app/build.gradle`, `AndroidManifest.xml` (dont permissions Bluetooth `BLUETOOTH_SCAN`/`BLUETOOTH_ADMIN` et activité du laboratoire OBD2), `MwmApplication.java` (deux appels : `VoltAppStart.beforeCore` dans `onCreate`, sans aucun appel natif car le cœur n'existe pas encore, et `VoltAppStart.onCoreReady` une fois les cartes prêtes ; règle vérifiée par `VoltAppStartTest`, après le plantage au démarrage de l'Alpha 2), `SettingsPrefsFragment.java`, `prefs_main.xml`, `MapScreen.java`, `NavigationScreen.java`, Android Auto (`RoutingUtils.java` : surcharge `createTrip(…, tripText)` ; `CategoriesScreen.java` : bornes à la place du carburant ; `Colors.java` : bleu et marine VoltNav ; `RequestPermissionsScreenWithApi.java` et `activity_request_permissions.xml` : texte VoltNav ; `HelpScreen.java` : diagnostic `VoltCarDataProbe` ; `libs/car/src/main/AndroidManifest.xml` et liste des permissions de `app/build.gradle` : `CAR_FUEL` ; `libs/car/build.gradle` : ressources Android dans les tests, `robolectric.properties` en SDK 34), `libs/branding` (nom VoltNav, icône adaptative), `android/app/build.gradle` (`base.archivesName` = `VoltNav-<versionCode>`, liste des permissions autorisées : Bluetooth OBD2), `RoutingController.java` (écouteur `RouteBuiltListener`), `Framework.java` et `Framework.cpp` (JNI `nativeGetRouteEnergyProfile`, `nativeSetVehicleMarker`, `nativeGetRouteSpeedCameras`, `nativeGetRouteDistanceFromBeginM`), `VoiceInstructionsSettingsFragment.java` (réglage radars d'Organic Maps masqué), `RoutingJni.cpp` (alerte « vitesse radar » liée au mode radars), `libs/routing/CMakeLists.txt`, `routing_tests/CMakeLists.txt` et `xcode/routing/routing.xcodeproj` (nouveau `route_speed_cameras`, C++ Volt commun), `data/styles/vehicle/include/Icons.mapcss` et `priorities_4_overlays.prio.txt` (icônes de radars retirées), `NavMenu.java` et `layout_nav_bottom.xml` (bandeau « zone de danger »), `Config.java` (téléchargement automatique des cartes éteint par défaut), `MapManager.java` et `MapManager.cpp` (JNI `nativeFindCountries`, recherche groupée des régions pour « Cartes autour de vous »), `TtsPlayer.java` (interface `Delegate` de VoltNav Voice : consignes, `stop()`, événements début/fin de la voix système ; la perte de focus audio n'arrête plus que la voix système ; voix éteinte, les consignes passent inchangées). `.github/actions/setup-gradle/action.yaml` (entrée `cache-build-outputs` pour conserver le cache de build Gradle).

Recherche : `SearchFragmentController.java` (la touche Rechercher du clavier laisse le volet à mi-hauteur, résultats visibles, au lieu de le replier sur la seule barre de recherche ; voir `docs/volt/reviews/GLOBAL_REVIEW_SEARCH.md`) ; `SearchFragment.java` et `fragment_search.xml` (état « Lieu introuvable ? ») ; `libs/search/geocoder.cpp` et `geocoder_context.hpp` (une requête de cuisine accepte aussi les lieux de restauration dont le nom contient les mots) ; `libs/search/search_quality/CMakeLists.txt` (outil `volt_search_bench`) ; `libs/indexer/search_string_utils.*`, `libs/search/processor.cpp`, `query_params.cpp` (St/Ste → Saint/Sainte en saisie française) et `doc_vec.cpp` (fautes de frappe tolérées dans la présélection des communes).

Refonte visuelle (voir `docs/design/`) : `libs/drape_frontend/arrow3d.*` et `drape_engine_params.hpp` (couleur, halo et contour du marqueur), `backend_renderer.cpp`, `frontend_renderer.cpp` (libellé FPS masqué par défaut), `message*.{hpp,cpp}`, `my_position*.{hpp,cpp}` (message `UpdateArrow3dColors` : recoloration sans rechargement du maillage), `libs/map/framework.*` (`SetCustomArrow3d` conservé entre deux moteurs), `values*/colors.xml` (couleurs OM redirigées vers les jetons `volt_*`), `layout_nav*.xml`, `layout_nav_bottom_numbers.xml`, `map_buttons_zoom.xml`, `map_buttons_search_frame.xml`, `volt_map_buttons_search_row.xml` et les quatre `map_buttons_layout_navigation.xml`, `NavMenu.java` (vitesse retirée, ligne batterie avec niveaux et rafraîchissement), `NavigationController.java` (texte de manœuvre localisé), `NavigationScreen.java` (rafraîchissement batterie Android Auto ; alerte et texte « zone de danger » via `VoltCarSpeedAssist`), `SearchWheel.java` (barre de catégories, bornes en vert), `data/styles/{default,vehicle}/{light,dark}/colors.mapcss`, `default/dark/style.mapcss` et fichiers générés `drules_*`, `colors.txt`, `libs/map/routing_mark.cpp` (bulles de durée des alternatives), `drawable-anydpi/ic_turn_*` et `ic_exit_highway_*` (remplacent les pictogrammes du SDK, générés par `tools/volt/maneuver_icons.py`).

## Composants

Les noms du cahier des charges correspondent à ces classes :

| Composant demandé | Implémentation | État |
|---|---|---|
| VehicleDataProvider | `VehicleDataProvider`, `BaseVehicleDataProvider` | Fait, testé |
| ObdConnectionManager | `ObdVehicleDataProvider` (file de requêtes, fréquences, délais, veille, reconnexion, journal) + `ObdTransport` | Fait, testé avec le simulateur |
| Profils OBD | `ObdVehicleProfile`, `ObdProfiles` (e-208 2019-2023 et 2023+, Kona 1re et 2e gén.), niveaux `PidConfidence` | Fait, testé ; voir [OBD2.md](OBD2.md) |
| — | `BluetoothSppTransport`, `BleObdTransport` (app), `BleSerialProfiles` (ev, choix du canal GATT) | Écrits, **jamais essayés sur un vrai adaptateur** |
| Simulateur OBD | `SimulatedElm327` (faux ELM327 + fausse voiture, 4 scénarios) | Fait, testé |
| Laboratoire OBD2 | `fr.hexoria.volt.app.obd.ObdLabActivity`, `ObdLog` (journal anonymisé), `ObdCsv` + `ObdReadingsStore` (relevés CSV) | Écrit, non essayé sur téléphone |
| Télémétrie multi-sources | `PriorityVehicleDataProvider` [OBD2, manuel], `ManualVehicleDataProvider`, `VoltBatteryUi` (provenance, saisie) | Fait, testé en JVM |
| Multi-sources | `TelemetrySource`, `PriorityVehicleDataProvider` | Testé, pas encore branché |
| VehicleProfile | `VehicleProfile.PEUGEOT_E208_2020` | Fait ; ajouter un véhicule = ajouter une instance |
| BatteryState | `BatteryState` + `DataOrigin` (mesuré / estimé / simulé) | Fait, testé |
| EnergyConsumptionEstimator | `EnergyConsumptionEstimator` | Modèle simple + apprentissage, testé |
| ChargingCurve | `ChargingCurve` | Fait, testé |
| EVRoutePlanner / ChargingOptimizer | `EVRoutePlanner` (Dijkstra sur (arrêt, SoC)) + `VoltRouteCharging` (app) | Testé ; branché sur le calcul d'itinéraire, **jamais essayé sur un vrai trajet** |
| ChargingStationProvider | `IrvePack`, `GridStationIndex`, `CompositeStationProvider` | Pack IRVE embarqué, testé |
| — | `IrveCsv`, `IrvePackUpdater`, `IrvePackChecks` (ev) + `IrvePackStore` (app) | Mise à jour du pack depuis l'app ; conversion identique au script sur le fichier national, validée sur le S26 Ultra |
| — | `RouteCorridor` | Découpe la route en tronçons de 1 km, projette les bornes, testé |
| TripEnergyMonitor | `TripEnergyMonitor` | Testé ; branché sur la navigation, facteur persistant |
| VoltNav Voice (expérimental) | `ev/voice/` (profils, niveaux, `SpeechQueue`, `NavVoice`, `SpeechNormalizer`, `EvAnnouncements`) + `app/.../voice/` (`VoltNavVoice`, `VoiceSettingsActivity`, `VoiceLabActivity`) | Branché sur la navigation derrière un interrupteur **éteint par défaut**, repli voix système ; compilé et testé en JVM, non essayé sur téléphone ; voir `VOICE.md` |
| AndroidAutoIntegration | `VoltCarUi`, `VoltCarTrip` + quelques lignes dans les écrans | Compilé ; app visible dans le lanceur Android Auto du S26 Ultra (16/12) ; navigation non testée sur DHU ni voiture |
| État partagé | `VoltVehicle` | Fait, testé |
| Trafic (prototype) | `ev/traffic` : `TrafficProvider`, `Datex2Parser`, `TrafficMatcher`, `TrafficOverlay` | Testé en JVM, non branché (PR #11) |
| Cartes autour de vous | `ev/maps/` (`NearbyRegions` échantillonnage et tri par distance, `MapBatchPlanner` plafond 10 régions / 1 Go, marge 500 Mo, réseau) + JNI `MapManager.nativeFindCountries` + écran `app/maps/VoltNearbyMapsActivity` (entrée placée par le chantier UX 2.1) | Planificateur testé en JVM ; écran compilé, non essayé sur téléphone ; voir `reviews/GLOBAL_REVIEW_MAPS.md` |

## Flux de données

```
Adaptateur ELM327 ──SPP──> BluetoothSppTransport ──┐
                  ──BLE──> BleObdTransport ───────┼─> ObdVehicleDataProvider (profil du véhicule,
SimulatedElm327 (faux boîtier + fausse voiture) ──┘    garde-fou Elm327.isAllowed, SoC / 10 s) ──> Laboratoire OBD2
SimulatedVehicleDataProvider ──────────────────────────┤
                                                       ▼
                                                  VoltVehicle  ◄── VoltSetup (réglages)
                                                   │      │
                         écran « Véhicule électrique »    Android Auto (MapScreen, NavigationScreen)
```

`VoltVehicle` ne fournit une valeur « fraîche » que si la mesure a moins de 2 minutes. Au-delà, l'affichage ajoute « ? » et les estimations (autonomie, batterie à l'arrivée) disparaissent. La navigation continue sans elles.

## Planificateur

`EVRoutePlanner.plan(route, socDépart, bornesSurLaRoute, préférences)` :

- état = (nœud, SoC entier) ; nœuds = départ, bornes triées le long de la route, arrivée ;
- depuis une borne, Volt recharge juste assez pour atteindre le nœud suivant choisi avec sa marge ; comme ce nœud peut être n'importe quelle borne plus loin, « recharger plus ici et en sauter une » est exploré ;
- coût = conduite + moitié des détours aller et retour + recharge (courbe du véhicule plafonnée par la borne) + 5 min de branchement + pénalité réseau non préféré ;
- bornes hors service, incompatibles ou sous la puissance minimale écartées ; disponibilité `UNKNOWN` acceptée mais jamais présentée comme sûre ;
- SoC d'arrivée arrondi à l'entier inférieur : le plan reste prudent.

## Branchement sur le routage

`VoltRouteCharging` (app) écoute `RoutingController` :

1. **Itinéraire calculé** (`RouteBuiltListener`). Volt n'agit que si : préparation d'un trajet en voiture, départ = ma position, aucun point intermédiaire, lecture batterie fraîche, destination pas déjà traitée. Les arrêts ajoutés par l'utilisateur ne sont jamais touchés.
2. `Framework.nativeGetRouteEnergyProfile()` renvoie, pour chaque point de la route, position, distance et temps cumulés du routeur et altitude. `RouteCorridor` en tire des tronçons d'environ 1 km avec leur vitesse propre (autoroute et ville ne consomment pas pareil) et leur dénivelé, puis cherche les bornes à moins de 3 km du tracé. Détour estimé = 2 × distance à vol d'oiseau × 1,3.
3. Le planificateur tourne sur un fil de fond. Si des arrêts sont nécessaires, Volt les ajoute comme points intermédiaires (`nativeAddRoutePoint` avec optimisation de l'ordre, puis `addStop` pour un seul recalcul) et affiche un message avec le nombre d'arrêts, la durée de charge et le SoC d'arrivée. Avec une batterie simulée, le message commence par « [SIMULATION] ».
4. **Navigation** (`NavigationStateListener`). `TripEnergyMonitor` reçoit les lectures batterie et la distance parcourue (`completionPercent`). À la fin, il compare la consommation mesurée à la prévision, tronçon par tronçon entre deux recharges, et ajuste le facteur de correction, enregistré dans les préférences.

## Modèle énergétique

Consommation de référence (160 Wh/km à 90 km/h pour l'e-208) découpée en 45 % de pertes constantes et 55 % d'aérodynamique proportionnelle à v². S'y ajoutent m·g·h en montée (rendement 88 %), 60 % de récupération en descente, et une surconsommation par degré sous 15 °C ou au-dessus de 25 °C avec climatisation. Un facteur de correction unique apprend des trajets réels (moyenne glissante, bornée entre 0,6 et 1,6, trajets de moins de 5 km ignorés).

## Notifications

Notification de navigation VoltNav : `fr.hexoria.volt.ev.notification` (règles d'affichage, limitation des rafraîchissements, politique des données électriques, testées en JVM) et `fr.hexoria.volt.app.notification.VoltNavigationNotification` (rendu Android, Live Updates sur Android 16+). Points d'accroche upstream supplémentaires : `NavigationService.java` (interface `NotificationRenderer`, actions voix et arrêt), manifeste de `libs/routing` (permission `POST_PROMOTED_NOTIFICATIONS`), `MwmApplication.java` (installation), `DownloaderNotifier.java` et `TrackRecordingService.java` (icône). Détails : [NOTIFICATIONS.md](NOTIFICATIONS.md).

## Interface VoltNav 2.0

Système de design et écrans VoltNav : [docs/design/UI_2_0.md](../design/UI_2_0.md). Code dans `fr.hexoria.volt.app.ui` (réglages, À propos, splash, haptique, cap) et `fr.hexoria.volt.ev.nav.HeadingPolicy` (testé en JVM). Points d'accroche upstream supplémentaires : `themes-base.xml` (jour et nuit : bloc d'attributs Volt en fin de `MwmTheme`), `themes.xml` (`MwmTheme.Splash`, boutons de `MwmTheme.AlertDialog`), `styles.xml` (titre de barre d'outils), `dimens.xml` (rayons), `bottom_sheet*.xml`, `activity_splash.xml`, `BaseXmlSettingsFragment.java` (arbre complet des réglages, cartes), `SettingsPrefsFragment.java` (liaison Volt, suppression par parent), `SplashActivity.java` (sortie animée), `MwmActivity.java` (À propos VoltNav, pas d'entrée « Faire un don »), `MapButtonsController.java` et `map_buttons_layout_navigation.xml` (favoris masqués en guidage), `LocationHelper.java` + `BearingFilter.java` (filtre du cap), `libs/branding` (`logo`, `ic_splash*` remplacés par la marque VoltNav), styles `data/styles/vehicle` (libellés).
Lot 2 ([rapport](../design/UI_2_0_LOT2_REPORT.md)) : `PlacePageView.java` (encart borne `VoltChargerCard`, encart dons masqué) et `place_page_details.xml`, `RoutingBottomMenuController.java` + `altitude_chart_panel.xml` (ligne batterie `VoltRouteSummary`), `SettingsActivity.java` (titre selon l'écran affiché), `SharingUtils.java`, `Utils.java`, `SplashActivity.java`, `DownloadResourcesLegacyActivity.java`, `MapPlaceholderActivity.java` et le manifeste (textes VoltNav au lieu d'Organic Maps), mises en page de recherche, de fiche, de téléchargement, d'états vides et `layout_nav_bottom.xml` (bouton Arrêter), styles `MwmWidget.TextView.Search` et `PlacePageButtonText`.
Finalisation du branding ([revue](reviews/GLOBAL_REVIEW_BRANDING.md)) : `android/settings.gradle` (`rootProject.name = 'VoltNav'`), `android/app/build.gradle` (`SUPPORT_MAIL` vide : plus aucun rapport de bug vers les boîtes d'Organic Maps), `Utils.java` (objets « VoltNav Bugreport/Feedback », libellé du presse-papiers), `fragment_editor.xml`, `item_feature_category_footer.xml`, `fragment_osm_login.xml` (portrait et paysage) : textes VoltNav de l'éditeur OSM, `libs/branding` (`logo` = couleur des notifications en bleu VoltNav, icônes PNG Android ≤ 7.1 générées par `tools/volt/legacy_launcher_icons.py`, icônes PNG debug/beta et `ic_launcher_foreground.png` inutilisées supprimées). `share_my_position` du SDK est redéfini par l'app (même nom, en et fr).

Alertes de conduite : `fr.hexoria.volt.ev.alerts` (`DrivingAlertEngine`, `DrivingAlertBoard`, testés en JVM) et `fr.hexoria.volt.app.alerts` (instantané, notification, voix, réglages `VoltAlertsActivity`). Aucun nouveau point d'accroche upstream : elles passent par le rendu de la notification de navigation. Désactivées par défaut. Détails : [NOTIFICATIONS.md](NOTIFICATIONS.md) §6.

Alertes de conduite : `fr.hexoria.volt.ev.alerts` (`DrivingAlertEngine`, `DrivingAlertBoard`, testés en JVM) et `fr.hexoria.volt.app.alerts` (instantané, notification, voix, réglages `VoltAlertsActivity`). Un seul ajout upstream : `NavigationService.NotificationRenderer.onRouteFinished` (méthode par défaut, appelée juste avant `routingController.cancel()` quand le routeur termine l'itinéraire). Voix par le contrat `fr.hexoria.volt.ev.announce` (`DriverAnnouncements`), implémenté par la voix VoltNav. Désactivées par défaut. Détails : [NOTIFICATIONS.md](NOTIFICATIONS.md) §6.


## Interface VoltNav 2.1

Volet d'accueil unique à la place de la barre inférieure ([propositions et décisions](../design/UI_2_1_PROPOSALS.md)). Code dans `fr.hexoria.volt.app.ui.home` (`VoltHomeBar` niveau replié, `VoltHomeSheet` niveaux mi-hauteur et plein, `VoltMenuGrid` menu Plus) et `fr.hexoria.volt.ev.places` (Domicile/Travail, testé en JVM). Points d'accroche upstream : `map_buttons_bottom.xml` (contenu remplacé par `volt_home_bar`, mêmes identifiants `btn_search`, `btn_bookmarks`, `menu_button`, plus de `help_button`), suppression de `map_buttons_bottom_start.xml` et des alias `values-land/layouts.xml` et `values-w600dp/layouts.xml`, marge basse des boutons de droite dans les trois `map_buttons_layout_regular.xml` (`volt_home_bar_clearance`), `MapButtonsController.java` (un appel à `VoltHomeBar.bind`), `MwmActivity.java` (`MAIN_MENU_ID` public, ordre du menu Plus, entrées Cartes autour de vous, Zones à éviter et Véhicule), `MenuAdapter.java` (mise en page d'élément au choix), `MenuBottomSheetFragment.java` (grille pour le menu principal), `PlacePageView.java` et `place_page_details.xml` (lignes « Enregistrer comme Domicile / Travail » et « Éviter ce secteur »). Écran Mes lieux : `fragment_bookmark_categories.xml` (en-tête `volt_places_header`), `item_bookmark_category.xml` (tuile de couleur, œil à droite), `BookmarkCategoriesAdapter.kt` (un appel à `VoltListStyle.bind`), `BookmarkCategoriesFragment.kt` (`onResume` appelle `VoltPlacesHeader.bind`), `AndroidManifest.xml` (titre « Mes lieux »), `prefs_main.xml` (préférence `volt_nearby_maps`, intent posé par `VoltSettings`), `MwmActivity.java` (`VoltPlaceShortcuts.handleIntent` dans `processIntent` : itinéraire Domicile/Travail ou recherche demandés depuis Mes lieux).

## Places Engine (commerces hors ligne)

Packs régionaux SQLite FTS5 de commerces et services (Overture Maps Places + SIRENE, aucune donnée OpenStreetMap), format : [PLACES_PACK_FORMAT.md](PLACES_PACK_FORMAT.md), étude : [reviews/GLOBAL_REVIEW_PLACES.md](reviews/GLOBAL_REVIEW_PLACES.md). Moteur C++ portable (Android et iOS) : `libs/search/volt/places.{hpp,cpp}` (lecture des packs, normalisation, recherche, synonymes d'enseignes) et `libs/search/volt/places_merge.{hpp,cpp}` (fusion dans les résultats natifs, doublons avec la carte retirés sur le téléphone). SQLite 3.55.0 avec FTS5 : `3party/sqlite` (bibliothèque `sqlite3`). Générateur : `tools/volt/places/build_pack.py`. Android : JNI `PlacesPacks.cpp` / `PlacesPacks.java` (SDK, conversions seulement), `fr.hexoria.volt.app.places` (`VoltPlacesStore`, `VoltPlacesActivity`). Points d'accroche upstream : `libs/search/result.{hpp,cpp}` (`Result::Type::VoltPlace`, `SetVoltPlaceDescription`, `Results::InsertResultAt`), `libs/search/emitter.hpp` (`SetMerger`, appliqué à une copie des résultats avant chaque envoi), `libs/search/processor.cpp` (fusion en mode `Everywhere` quand un pack est chargé), `libs/map/framework.cpp` (`SelectSearchResult` : fiche d'un lieu de pack), `qt/search_panel.cpp` (type affiché), `libs/search/CMakeLists.txt`, `search_tests/CMakeLists.txt`, `3party/CMakeLists.txt`, `xcode/search/search.xcodeproj`, `android/sdk/src/main/cpp/CMakeLists.txt`, `MwmApplication.java` (chargement des packs une fois le cœur prêt), `prefs_main.xml` (préférence `volt_places`), `AndroidManifest.xml`, `volt_screen_about.xml` (mention des sources). iOS : le moteur est prêt, mais `sqlite3` reste à ajouter au projet Xcode (SQLite système ou amalgamation), rien n'est branché.

## Moteur d'itinéraires (Routing Engine 2.0)

Code Volt dans le moteur C++ : `libs/routing/volt_weighting.{hpp,cpp}` (profils, coût de sélection), `libs/routing/volt_route_choice.{hpp,cpp}` (choix des 3 itinéraires, recouvrement, hystérésis), `libs/routing/volt_avoid.{hpp,cpp}` (zones à éviter), outil `libs/routing/routes_builder/volt_routing_bench/` et scripts `tools/volt/routing_bench/`. Côté Kotlin : `fr.hexoria.volt.ev.routing` (`RouteOption`, `NavigationProfile`). Points d'accroche upstream : `edge_estimator.{hpp,cpp}` (profil et zones à éviter appliqués à `Purpose::Weight` de la voiture), `index_graph.cpp` (coût de virage), `index_router.{hpp,cpp}` (profil lu dans le réglage `VoltNavigationProfile`, `SetVoltAvoidAreas`), Android : `Config.java` (`get/setVoltNavigationProfile`) et `res/xml/prefs_main.xml` (interrupteur « Moteur d'itinéraires expérimental », lié par `VoltSettings`), `route.{hpp,cpp}` (`GetRemainingDistancesToCheckpointsM`), `CMakeLists.txt` de `libs/routing`, `routing_tests` et `routes_builder`. Alpha 2 : `libs/routing/volt_route_profile.*` (profil énergétique de la route, JNI ne fait que convertir), `libs/routing/volt_stops.*` (placement d'une étape le long de la route, résumé durée/distance/péage), fichier `volt_avoid_areas.json` ([AVOID_AREAS.md](AVOID_AREAS.md)) ; points d'accroche : `libs/map/routing_manager.cpp` (`ReorderIntermediatePoints`, réglage `VoltStopPlacement=upstream` pour revenir au placement d'origine), `Framework.cpp`/`Framework.java` (`nativeGetRouteSummary`), `MwmApplication.java` (`VoltRouteChanges.init`), `prefs_main.xml` (Zones à éviter, Gabarit du véhicule). Côté app : `VoltRouteChanges`, `VoltAvoidAreas`/`VoltAvoidAreasActivity`, `VoltVehicleSize`/`VoltVehicleSizeActivity` ; côté `libs/ev` : `RouteChange`, `AvoidAreasFile`, `VehicleSizeCheck` ([VEHICLE_RESTRICTIONS.md](VEHICLE_RESTRICTIONS.md)). Détails, mesures et limites : [ROUTING_ENGINE_REVIEW.md](ROUTING_ENGINE_REVIEW.md).
