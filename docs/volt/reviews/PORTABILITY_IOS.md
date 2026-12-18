# Étude de portabilité iOS et Apple CarPlay

Date : 16/12/2026. Base examinée : `integration/alpha-2` (8c3fdf02), `main` (ad48bc9f, Alpha 1) et les PR ouvertes vers l'Alpha 2 (#13, #14, #20, #26, #27).

Étude seulement. Aucun code iOS, aucune refonte, aucun compte Apple Developer, aucune dépense. Rien de ce document n'a été compilé sur macOS ni essayé sur un iPhone ou dans CarPlay.

## 1. Résumé

- **Le socle iOS d'Organic Maps est intact dans le fork.** `iphone/` (app Swift/Objective-C, `CoreApi`, widget), `xcode/` (un projet par bibliothèque C++ + `omim.xcworkspace`) et l'intégration **CarPlay** upstream (`iphone/Maps/Core/CarPlay`, `iphone/Maps/UI/CarPlay`, entitlement `com.apple.developer.carplay-maps`) sont présents et n'ont reçu **aucune modification Volt**.
- **Les modifications C++ de Volt sont jusqu'ici compatibles iOS sur le fond** (C++ standard, pas d'API Android), mais **deux écarts** empêcheraient aujourd'hui un build iOS de profiter de VoltNav, voire de compiler :
  1. **Les nouveaux fichiers C++ ne sont déclarés que dans CMake.** Le build iOS n'utilise pas CMake mais les projets `xcode/<lib>/<lib>.xcodeproj`, qui listent chaque fichier. Les fichiers `libs/routing/volt_*.cpp` de la PR #13 manqueront au lien iOS dès que `index_router.cpp` les appellera.
  2. **De la logique d'extraction de route vit dans la couche JNI** (`android/sdk/src/main/cpp/.../Framework.cpp` : profil énergétique de la route, radars de la route en #27). iOS devrait la réécrire.
- **La logique métier VoltNav est déjà bien séparée** : `android/libs/ev` (66 fichiers Kotlin sur l'Alpha 2, ≈ 100 avec les PR ouvertes) n'importe **aucune API Android**. Ce n'est pas du code iOS pour autant : c'est du Kotlin JVM. Deux chemins existent pour le réutiliser sur iOS (§5), sans réécrire les moteurs.
- **Ce qui devra être réécrit pour iOS est surtout l'interface et les services système** : écrans, Bluetooth, voix, notifications, Android Auto → CarPlay. C'est attendu et inévitable.
- **Les formats de données sont déjà presque tous communs** (pack IRVE CSV gzip, modèles vocaux ONNX + `model.json`, DATEX II, cartes `.mwm`). Les profils véhicule et OBD2 sont du code Kotlin, pas des données : à transformer en fichiers à terme (§6).

## 2. Socle iOS d'Organic Maps dans le fork

| Élément | État | Vérification |
|---|---|---|
| `iphone/Maps` (app, `Bridging-Header.h`, `OMaps.plist`, entitlements) | Présent, identique à upstream | `git diff origin/master origin/integration/alpha-2 -- iphone` vide |
| `iphone/CoreApi` (pont Objective-C++ vers le C++) | Présent, identique | idem |
| CarPlay upstream (`CarPlayService.swift`, `CarPlayMapViewController.swift`, recherche, tableau de bord) | Présent, identique | `find iphone -ipath '*carplay*'` |
| Entitlement `com.apple.developer.carplay-maps` | Déclaré dans `OMaps-*.entitlements` | lu dans le fichier |
| `xcode/*.xcodeproj` + `omim.xcworkspace` | Présents, identiques | `git diff … -- xcode` vide |
| Workflows `ios-check.yaml`, `ios-beta.yaml`, `ios-release.yaml` | Présents, **désactivés à la main** sur GitHub | `gh api …/actions/workflows` |
| Fichiers `data/` modifiés par Volt (styles, couleurs, `car.obj`, `car_*.png`) | Communs au C++ ; à ajouter aux ressources du projet iOS le jour venu | `git diff --stat` |

Conclusion : le jour où un chantier iOS démarrera, il partira d'une app Organic Maps iOS fonctionnelle (carte, recherche, routage, navigation, CarPlay). Ce qu'il faudra lui ajouter, c'est VoltNav.

**Non vérifié** : que `xcodebuild` passe réellement sur le fork. Cela demande un runner macOS (§8).

## 3. Modifications C++ de Volt et compatibilité iOS

| Modification | Où | Compatible iOS ? | Action |
|---|---|---|---|
| Marqueur voiture 3D teinté (`Arrow3dCustomDecl::m_color/m_haloColor`, `Framework::SetCustomArrow3d`) | `libs/drape_frontend`, `libs/map` | Oui : C++ standard, pas de nouveau fichier, appelable depuis `CoreApi` | Aucune. Le shader non texturé est à vérifier sur Metal le jour du build iOS |
| Recherche (`geocoder.cpp`, `geocoder_context.hpp`) | `libs/search` | Oui, pas de nouveau fichier | Aucune |
| Banc `volt_search_bench` | `libs/search/search_quality` | Outil desktop, hors app | Aucune |
| Routing Engine 2.0 (#13) : `volt_weighting`, `volt_avoid`, `volt_route_choice`, edits `edge_estimator`, `index_router`, `route` | `libs/routing` | Code compatible, **mais 3 fichiers `.cpp/.hpp` nouveaux absents de `xcode/routing/routing.xcodeproj`** | Les ajouter au projet Xcode dans la même PR, ou au plus tard au démarrage d'iOS (dette listée) |
| Banc `volt_routing_bench` (#13) | `libs/routing/routes_builder` | Outil desktop | Aucune |
| Profil énergétique de la route (`nativeGetRouteEnergyProfile`) | **JNI** `android/sdk/.../Framework.cpp` | **Non portable tel quel** | Déplacer le calcul dans une fonction C++ de `libs/map` ou `libs/routing` ; le JNI ne fait plus que convertir |
| Radars de la route, distance parcourue (#27 : `nativeGetRouteSpeedCameras`, `nativeGetRouteDistanceFromBeginM`) | **JNI** | **Non portable tel quel** | Idem, avant fusion si possible |
| Recherche de pays par lot (`MapManager.nativeFindCountries`, #19) | JNI | Mince (boucle sur `GetRegionsCountryIdByRect`) | Acceptable ; même règle si ça grossit |
| Marqueur voiture (`nativeSetVehicleMarker`) | JNI | Mince (construit un `Arrow3dCustomDecl`) | Acceptable |

## 4. Où est le code VoltNav aujourd'hui

### 4.1 `android/libs/ev` : logique métier sans API Android

Vérifié par `grep '^import android|androidx'` : **aucun import Android** dans `src/main`. Imports utilisés : `kotlin.*`, `java.util` (Locale, TimeZone, Date, Calendar, PriorityQueue, ArrayDeque, ConcurrentHashMap), `java.io` (flux, `File` dans 2 fichiers), `java.text` (SimpleDateFormat, Normalizer), `java.util.zip` (gzip), `java.math`, `java.net` (un seul fichier, `UrlConnectionHttpFetcher`). Le module est déclaré `com.android.library` mais n'en dépend pas fonctionnellement.

### 4.2 `android/app/.../fr/hexoria/volt/app` et `android/libs/car` : spécifique Android

Écrans (`*Activity`, cartes de réglages, splash, volet 2.1), Bluetooth (`BleObdTransport`, `BluetoothSppTransport`), voix (`TtsEngineSession`, `NavAudioFocus`, `OrtNaturalBackend`), notifications, stockage (`SharedPreferences`), orchestration (`VoltSetup`, `VoltRouteCharging`, `DrivingAlertCenter`, `SpeedAssistCenter`), Android Auto (`VoltCarSpeedAssist`, écrans `car`).

Les orchestrateurs contiennent peu d'algorithmes : ils branchent les moteurs de `libs/ev` sur `RoutingController`, `Framework.native*` et les services Android. Points à surveiller : `VoltRouteCharging` (déclencheurs d'insertion d'arrêts), `VoltNavVoice` (662 lignes, politique de repli et disjoncteur `EngineCircuitBreaker`), `DrivingAlertCenter` (cycle de vie des alertes). Une partie de leurs règles pourra descendre dans `libs/ev` quand on y touchera, sans chantier dédié.

## 5. Réutiliser `libs/ev` sur iOS : options

| Option | Principe | Pour | Contre |
|---|---|---|---|
| **A. Kotlin Multiplatform** (recommandée à étudier) | `libs/ev` devient un module KMP ; `commonMain` compilé pour Android (JVM) et iOS (Kotlin/Native → XCFramework appelé depuis Swift) | Moteurs et tests actuels réutilisés tels quels ; un seul code, une seule suite de tests ; KMP stable depuis fin 2023, licence Apache 2.0 | Remplacer les `java.*` restants par des équivalents communs ou des `expect/actual` ; 2e chaîne de build (Kotlin/Native, macOS pour le lien iOS) |
| B. Descendre en C++ | Réécrire les moteurs dans `libs/` (comme Organic Maps) | Partagé avec desktop et iOS sans outillage nouveau | Réécriture complète de ≈ 75 fichiers et de leurs tests : exactement ce que Guillaume veut éviter |
| C. Réécrire en Swift | Port manuel | Aucun outillage | Deux implémentations à garder identiques ; dérive garantie |

**Décision (Guillaume, 16/12)** : A, Kotlin Multiplatform, préparé sans migration pendant l'Alpha 2. Preuve de concept, inventaire et étapes : `docs/volt/KMP.md`. D'ici là, on ne fait que **ne pas aggraver** la dépendance au JVM (règles §11). Ce qui touche au graphe routier ou à la carte reste en C++ (B), comme aujourd'hui pour #13.

Écarts JVM à résorber le jour de la migration KMP (estimation, non mesurée par une compilation) : dates (`SimpleDateFormat`, `Calendar`, `TimeZone` → `kotlinx-datetime`), flux et gzip (`java.io`, `java.util.zip` → `okio` ou `expect/actual`), `java.text.Normalizer` (recherche), `BigDecimal` (1 usage), concurrence (`synchronized`, `@Volatile`, `AtomicBoolean`, `ConcurrentHashMap` dans 10 fichiers, dont `ObdVehicleDataProvider` et `TrafficOverlay`), HTTP (`HttpURLConnection` → interface déjà en place, `UrlConnectionHttpFetcher` n'est qu'une implémentation).

## 6. Formats de données communs

| Donnée | Format actuel | Commun iOS ? | Recommandation |
|---|---|---|---|
| Cartes | `.mwm` Organic Maps | Oui | Question de licence/serveurs en cours (`GLOBAL_REVIEW_MAPS.md`), indépendante de la plateforme |
| Bornes IRVE | `assets/volt/irve_stations.pack` = CSV gzip versionné + date | Oui | Documenter le format (colonnes, version) dans `CHARGING_DATA.md` ; futur Places Engine : même principe (fichier, pas base Android) |
| Packs Places (A2-14, à venir) | À définir | — | Fichier de données neutre (CSV/JSON gzip ou SQLite standard), jamais un format propre à Android (Room, `SharedPreferences`) |
| Trafic | DATEX II (XML) en entrée ; cache binaire `TrafficCache` v1 | Oui (entrée standard) ; cache = interne | Futur paquet du relais (`manifest.json`) : JSON ou binaire documenté |
| Profils véhicule | Constantes Kotlin (`VehicleProfile.ALL`) | Seulement via KMP | À terme fichier `vehicles.json` versionné, lu par `libs/ev` |
| Profils OBD2 (PID, init ECMP/Kona) | Constantes Kotlin (`ObdProfiles`) | Seulement via KMP | Idem `obd_profiles.json` ; les sources de chaque PID restent dans `OBD2.md` |
| Modèles vocaux Natural | ONNX + `model.json` + `SafeTensors`, `SHA256SUMS` | Oui (ONNX Runtime existe sur iOS) | Garder ce format ; ne rien ajouter de propre à Android dans le pack |
| Lieux de l'utilisateur (Domicile/Travail, #20) | `SharedPreferences` | Non | Sérialisation JSON définie dans `libs/ev` (`PlaceShortcuts`), stockage par plateforme |
| Réglages | `SharedPreferences` | Non (normal) | Clés et valeurs par défaut définies dans `libs/ev` quand elles pilotent un moteur |

## 7. Matrice de portabilité des fonctionnalités

Légende : **Partagé** = réutilisable sur iOS sans réécriture (C++, ou `libs/ev` via KMP) ; **À extraire** = logique encore dans la couche Android, à descendre ; **iOS natif** = à écrire pour iOS de toute façon.

| Fonctionnalité | Logique métier | Couche Android | Équivalent iOS | Bilan |
|---|---|---|---|---|
| Carte, recherche, routage de base, guidage | C++ upstream | SDK upstream | `CoreApi` + app iOS upstream | Partagé (existe déjà) |
| Marqueur voiture 3D teinté | C++ `drape_frontend` / `Framework` | JNI mince + `VehicleMarkerPainter` (aperçu) | Appel `CoreApi` + aperçu SwiftUI | Partagé, aperçu iOS natif |
| Styles VoltNav (couleurs, carte nuit) | `data/styles`, `drules_*.bin` | — | Mêmes fichiers | Partagé |
| Recherche VoltNav (#21, #28) | C++ `geocoder` + `SearchQueryRelaxer` (ev) | Volet résultats | UI iOS | Partagé / UI iOS natif |
| Routing Engine 2.0 (#13 : profils, évitements, 3 itinéraires) | C++ `libs/routing/volt_*` + `RouteOption` (ev) | Réglages | UI iOS | Partagé, **xcodeproj à compléter** |
| Modèle énergétique, SoC à l'arrivée | `libs/ev` (`EnergyConsumptionEstimator`, `SocEstimator`, `ArrivalEstimate`) | — | — | Partagé (KMP) |
| Profil énergétique de la route | **JNI** `nativeGetRouteEnergyProfile` | — | — | **À extraire en C++** |
| Arrêts de recharge automatiques | `EVRoutePlanner`, `RouteCorridor`, `ChargingCurve` (ev) | `VoltRouteCharging` (déclencheurs) | Orchestrateur iOS | Partagé + orchestration à alléger |
| Bornes IRVE (pack, mise à jour, encart fiche lieu) | `IrveCsv`, `IrveStations`, `IrvePackUpdate`, `ChargerSummary` (ev) | `IrvePackStore`, `VoltChargerCard` | Stockage + UI iOS | Partagé / UI iOS natif |
| Profils véhicule, apparence | `VehicleProfile`, `VoltVehicle`, `VehicleAppearance` (ev) | `VoltVehicleActivity`, stores | UI iOS | Partagé ; profils → fichier à terme |
| OBD2 : protocole ELM327, PID, profils e-208/Kona, garde lecture seule | `Elm327`, `ObdVehicleProfile`, `ObdVehicleDataProvider`, `BleSerialProfiles` (ev) | `BleObdTransport`, `BluetoothSppTransport`, labo | **CoreBluetooth** (BLE). **Bluetooth classique SPP impossible sur iOS** hors accessoires MFi | Partagé ; transport iOS natif, **BLE seulement** |
| Sources de données véhicule (priorité OBD/manuel/estimé) | `PriorityVehicleDataProvider`, `ManualVehicleDataProvider` (ev) | `VoltSetup` | Orchestrateur iOS | Partagé |
| Notification de navigation | `NavigationNotificationModel`, `EvNotification` (ev) | `VoltNavigationNotification` | Live Activity / notification iOS | Modèle partagé, rendu iOS natif |
| Alertes de conduite (#10) | `DrivingAlerts`, `ChargeOutlook` (ev) | `DrivingAlertCenter`, `DrivingAlertNotifier` | Orchestrateur iOS | Partagé + orchestration à alléger |
| Aide à la conduite / zones de danger (#27) | `SpeedAssist`, `DangerZones`, `SpeedCameraRules` (ev) | `SpeedAssistCenter`, AA | UI iOS / CarPlay | Partagé ; **radars de route à extraire du JNI** |
| Trafic temps réel (#11) | `ev/traffic` (DATEX II, appariement, cache, résumé, garde routage) | — (non branché) | — | Partagé ; HTTP déjà derrière une interface |
| Cartes autour de vous (#19, #26) | `ev/maps` + C++ `GetRegionsCountryIdByRect` | `VoltNearbyMapsActivity`, JNI mince | UI iOS | Partagé / UI iOS natif |
| Voix : file, priorités, normalisation, annonces | `ev/voice` (`SpeechQueue`, `SpeechNormalizer`, `Announcement`, `EvAnnouncements`) | `VoltNavVoice`, `TtsEngineSession`, `NavAudioFocus` | `AVSpeechSynthesizer`, `AVAudioSession` | Partagé ; moteur et audio iOS natifs |
| Voix option E (moteur TTS installé à part) | — | API Android `TextToSpeech` | **Pas d'équivalent direct** : iOS n'accepte pas de moteurs TTS tiers comme Android (extensions de synthèse limitées) | Android seulement ; sur iOS, voix système ou Natural intégrée |
| Voix VoltNav Natural (#14) | `ev/voice/natural` (tokenizer, générateur, packs) | `OrtNaturalBackend` (ONNX Runtime Android) | ONNX Runtime iOS (non essayé) | Partagé ; backend iOS natif, perfs à mesurer |
| Lieux : Domicile/Travail, Mes lieux (#20) | `PlaceShortcuts` (ev) | Volet, menu Plus, `VoltPlaceStore` | UI iOS | Partagé / UI iOS natif |
| Interface VoltNav 2.0 / 2.1 | — | Thème, écrans, volet | SwiftUI/UIKit | iOS natif (le design system se reporte, pas le code) |
| Android Auto | `DrivingAlertBoard`, textes (`CarTripText`) partagés | `libs/car` (Car App Library) | **CarPlay** (templates `CPMapTemplate`, base upstream existante) | Textes partagés, écrans CarPlay natifs |
| Laboratoires OBD2 et voix | Scénarios (`SimulatedElm327`, `VoiceScenario`, `VoiceBench`) dans ev | Écrans | Écrans iOS (ou outil de dev seulement) | Partagé / UI iOS optionnelle |

## 8. CarPlay et Apple : ce qui demandera une validation

- **Entitlement CarPlay navigation** : l'app upstream le déclare, mais Apple l'accorde par compte développeur, sur demande et après examen. Il faut un compte Apple Developer payant. **Aucune inscription ni demande sans l'accord de Guillaume.** Les délais de réponse remontés sur les forums Apple vont de quelques semaines à plusieurs mois.
- **Pas de données batterie du véhicule via CarPlay** pour une app tierce : le routage EV d'Apple Plans s'appuie sur des intégrations constructeur. VoltNav iOS dépendra donc, comme sur Android, de l'OBD2 BLE, de la saisie manuelle ou de l'estimation. Point à revérifier au démarrage du chantier iOS.
- **Bluetooth** : le Vgate iCar Pro **BLE** fonctionne a priori avec CoreBluetooth (non essayé). Les adaptateurs Bluetooth classiques (SPP) ne sont pas utilisables sur iOS.
- **Signature et distribution** : TestFlight et App Store demandent le même compte payant. Le simulateur iOS fonctionne sans compte.

## 8 bis. CarPlay déjà présent dans le socle Organic Maps

Inventaire du code upstream (≈ 2 900 lignes Swift/Objective-C++ dans `iphone/Maps/Core/CarPlay` et `iphone/Maps/UI/CarPlay`, plus 3 fichiers de tests dans `iphone/Maps/Tests/Classes/CarPlay`). Lu, ni compilé ni essayé.

| Fonction CarPlay | Où | Réutilisable pour VoltNav |
|---|---|---|
| Carte rendue par le moteur commun dans la fenêtre CarPlay, déplacement, zoom, recentrage | `CarPlayMapViewController`, `MapTemplateBuilder` (`CPMapTemplate`, `CPMapButton`) | Oui, tel quel : le marqueur voiture et les styles Volt viennent du C++ |
| Tableau de bord CarPlay (Dashboard) et passage de la carte entre téléphone et voiture | `CarPlaySceneDelegate`, `DashboardBuilder`, `CarPlayMapOwnershipState`, `OMaps.plist` (`CPSupportsDashboardNavigationScene`) | Oui |
| Recherche au clavier, historique, catégories | `SearchTemplateBuilder`, `ListTemplateBuilder`, `MWMCarPlaySearchService` | Oui (la recherche VoltNav améliorée est en C++) |
| Signets (listes, observation des changements) | `ListTemplateBuilder`, `CarPlayBookmarkListObserver` | Oui, base de « Mes lieux » |
| Aperçu d'itinéraire et départ (`CPTrip`, `CPRouteChoice`) | `MapTemplateBuilder.buildTripPreviewTemplate`, `CarPlayRouter` | Oui, mais **un seul choix d'itinéraire** aujourd'hui : les 3 itinéraires de #13 seront à ajouter |
| Guidage : manœuvres et manœuvre suivante, estimations de trajet | `CarPlayRouter`, `CarPlayManeuverMapper` (`CPManeuver`, `CPTravelEstimates`) | Oui |
| Vitesse actuelle et limite, radars | `CarPlaySpeedInfoView`, mode radars dans `CarPlayRouter` | Base pour l'aide à la conduite conforme (#27) : zones de danger à brancher |
| Réglages d'itinéraire : péages, routes non revêtues, ferries, radars | `SettingsTemplateBuilder` (`CPGridTemplate`) | Oui ; profils et évitements de #13 à ajouter |
| Alertes : arrivée, recalcul proposé, sourdine | `CarPlayService` (`CPNavigationAlert`, `CPAlertTemplate`) | Oui ; alertes de conduite (#10) à brancher |

**À écrire pour VoltNav sur CarPlay** (équivalents de `libs/car`) : batterie et SoC à l'arrivée dans les estimations, arrêts de recharge comme étapes, liste des bornes proches, alertes énergie et de conduite, choix entre les 3 itinéraires. Les textes et les règles viennent de `libs/ev` (règle §11.8), seuls les templates sont à écrire.

**À vérifier avant de concevoir l'écran des bornes** : quels templates (`CPPointOfInterestTemplate`, `CPInformationTemplate`) Apple autorise pour une app de catégorie navigation.

## 9. CI iOS (à terme)

- Les workflows upstream `ios-check.yaml` (build simulateur `xcodebuild`, sans signature) existent mais sont désactivés.
- Le dépôt est public : les runners macOS standard de GitHub sont gratuits pour les dépôts publics (à revérifier le jour J), mais lents (le build C++ complet d'Organic Maps sur macOS dure de l'ordre de l'heure sans cache ; non mesuré sur le fork).
- **Proposition, non appliquée** : un job manuel ou hebdomadaire « iOS compile » (simulateur, sans signature, sans compte Apple) dérivé d'`ios-check.yaml`, déclenché seulement quand `libs/**`, `xcode/**` ou `data/**` changent. Premier objectif : détecter un fichier C++ oublié dans un `xcodeproj` ou une API non portable. À confier au fil CI après l'Alpha 2, avec l'accord de Guillaume sur le temps de runner.
- En attendant, un **contrôle léger sans macOS** est possible sur Linux : vérifier que chaque `.cpp` ajouté à un `CMakeLists.txt` de `libs/` figure aussi dans le `project.pbxproj` correspondant (script de quelques lignes). Proposé au fil CI, pas appliqué ici.

## 10. Dette iOS connue (à ne pas laisser grossir)

1. `libs/routing/volt_weighting.*`, `volt_avoid.*`, `volt_route_choice.*` (#13) absents de `xcode/routing/routing.xcodeproj`.
2. `nativeGetRouteEnergyProfile` : extraction de route dans le JNI.
3. `nativeGetRouteSpeedCameras` et `nativeGetRouteDistanceFromBeginM` (#27) : idem.
4. Profils véhicule et OBD2 codés en Kotlin plutôt qu'en fichiers de données.
5. Concurrence JVM (`synchronized`, `@Volatile`, `ConcurrentHashMap`) dans 10 fichiers de `libs/ev`.
6. Ressources `data/symbols/default/car*.{obj,png}` à déclarer dans le projet iOS le jour du build.

Aucun de ces points ne bloque l'Alpha 2. Les points 1 à 3 sont les moins chers à corriger maintenant, dans leurs PR respectives.

## 11. Règles de portabilité pour tous les chantiers

À appliquer dès maintenant, sans refonte ni chantier iOS :

1. **Algorithmes dans `android/libs/ev` ou dans `libs/` (C++), jamais dans `app/`, `libs/car` ou le JNI.** `app/` branche, affiche et stocke ; il ne décide pas.
2. **Aucun import `android.*` / `androidx.*` dans `libs/ev`.** Pas de nouvelle dépendance JVM lourde non plus (réflexion, `java.nio.file`, `java.net` hors d'un adaptateur).
3. **Entrées/sorties derrière une interface** dans `libs/ev` (HTTP, fichiers, Bluetooth, horloge, voix) ; l'implémentation Android vit dans `app/`. Modèle : `ObdTransport`, `HttpFetcher`.
4. **Le JNI ne fait que convertir.** Toute extraction ou calcul sur la route ou la carte va dans une fonction C++ de `libs/map` ou `libs/routing`, appelable aussi depuis `iphone/CoreApi`.
5. **Tout nouveau fichier C++ de `libs/` est ajouté aussi au `xcode/<lib>/<lib>.xcodeproj`**, pas seulement au `CMakeLists.txt`. Pas de `#ifdef __ANDROID__` dans `libs/` hors de `libs/platform/*_android*`.
6. **Formats de données neutres et documentés** : cartes, packs Places et IRVE, trafic, profils véhicule et OBD2, packs vocaux en fichiers (CSV/JSON/binaire versionné, gzip, ONNX), jamais en `SharedPreferences`, Room ou ressource Android. Format décrit dans `docs/volt/`.
7. **Pas de nouvelle concurrence JVM dans `libs/ev`** quand on peut l'éviter : état confiné à un thread appelant, verrous seulement dans l'adaptateur Android.
8. **Textes et règles d'annonce dans `libs/ev`** (comme `CarTripText`, `EvAnnouncements`), pour qu'Android Auto, la notification, CarPlay et la voix iOS disent la même chose.
9. **Android Auto : écrans dans `libs/car`, contenu calculé dans `libs/ev`**, afin que CarPlay n'ait que les templates à écrire.
10. **Aucune dépense, inscription Apple Developer, demande d'entitlement CarPlay ni activation de workflow iOS sans la validation de Guillaume.**

Sources consultées (16/12/2026) : [Requesting CarPlay entitlements](https://developer.apple.com/documentation/carplay/requesting-carplay-entitlements), [CarPlay Navigation App Programming Guide](https://developer.apple.com/carplay/documentation/CarPlay-Navigation-App-Programming-Guide.pdf), [forum Apple sur les délais d'entitlement](https://developer.apple.com/forums/thread/860940), [Kotlin Multiplatform pour iOS](https://kotlinlang.org/docs/multiplatform/kmp-for-ios.html), [export Swift Package](https://kotlinlang.org/docs/multiplatform/multiplatform-spm-export.html), [KMP stable (InfoQ, 2023)](https://www.infoq.com/news/2023/11/kotlin-multiplatform-stable).
