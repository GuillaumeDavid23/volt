# Architecture de Volt

Volt est un fork d'Organic Maps. Le moteur C++ (cartes, recherche, routage, rendu) reste celui d'upstream. Volt ajoute une couche électrique en Kotlin et touche le moins possible au code existant, pour que les fusions depuis upstream restent faciles.

## Où vit le code Volt

| Emplacement | Rôle |
|---|---|
| `android/libs/ev/` (`fr.hexoria.volt.ev`) | Logique pure, sans API Android : testable en JVM |
| `android/app/src/main/java/fr/hexoria/volt/app/` | Code Android : Bluetooth, démarrage, écran véhicule, arrêts de recharge, mise à jour IRVE |
| `android/libs/car/.../screens/VoltCarUi.java` | Affichage batterie dans Android Auto |
| `android/app/src/main/java/fr/hexoria/volt/app/Vehicle*` | Apparence du marqueur : préférences, aperçu, écran de réglages |
| `android/libs/ev/.../ui/VehicleAppearance.kt` | Modèle des préférences du marqueur (testé en JVM) |
| `tools/volt/vehicle_marker.py` | Génère `car.obj`, `car_shadow.obj`, `car.png` |
| `docs/volt/`, `docs/design/` | Documentation Volt, identité visuelle |
| `.github/workflows/volt-android.yaml` | CI Volt |

Fichiers upstream modifiés (points d'accroche, à surveiller lors des fusions) : `android/build.gradle` (appId), `android/settings.gradle`, `android/app/build.gradle`, `AndroidManifest.xml` (dont permissions Bluetooth `BLUETOOTH_SCAN`/`BLUETOOTH_ADMIN` et activité du laboratoire OBD2), `MwmApplication.java` (deux lignes), `SettingsPrefsFragment.java`, `prefs_main.xml`, `MapScreen.java`, `NavigationScreen.java`, `libs/branding` (nom VoltNav, icône adaptative), `android/app/build.gradle` (`base.archivesName` = `VoltNav-<versionCode>`, liste des permissions autorisées : Bluetooth OBD2), `RoutingController.java` (écouteur `RouteBuiltListener`), `Framework.java` et `Framework.cpp` (JNI `nativeGetRouteEnergyProfile`, `nativeSetVehicleMarker`).

Refonte visuelle (voir `docs/design/`) : `libs/drape_frontend/arrow3d.*` et `drape_engine_params.hpp` (couleur, halo et contour du marqueur), `backend_renderer.cpp`, `frontend_renderer.cpp` (libellé FPS masqué par défaut), `message*.{hpp,cpp}`, `my_position*.{hpp,cpp}` (message `UpdateArrow3dColors` : recoloration sans rechargement du maillage), `libs/map/framework.*` (`SetCustomArrow3d` conservé entre deux moteurs), `values*/colors.xml` (couleurs OM redirigées vers les jetons `volt_*`), `layout_nav*.xml`, `layout_nav_bottom_numbers.xml`, `map_buttons_zoom.xml`, `map_buttons_search_frame.xml`, `volt_map_buttons_search_row.xml` et les quatre `map_buttons_layout_navigation.xml`, `NavMenu.java` (vitesse retirée, ligne batterie avec niveaux et rafraîchissement), `NavigationController.java` (texte de manœuvre localisé), `NavigationScreen.java` (rafraîchissement batterie Android Auto), `SearchWheel.java` (barre de catégories, bornes en vert), `data/styles/{default,vehicle}/{light,dark}/colors.mapcss`, `default/dark/style.mapcss` et fichiers générés `drules_*`, `colors.txt`, `libs/map/routing_mark.cpp` (bulles de durée des alternatives), `drawable-anydpi/ic_turn_*` et `ic_exit_highway_*` (remplacent les pictogrammes du SDK, générés par `tools/volt/maneuver_icons.py`).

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
| AndroidAutoIntegration | `VoltCarUi` + 2 lignes dans les écrans | Batterie affichée ; non testé sur DHU ni voiture |
| État partagé | `VoltVehicle` | Fait, testé |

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
