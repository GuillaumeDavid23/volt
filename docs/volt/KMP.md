# Kotlin Multiplatform : architecture cible et migration progressive

Date : 16/12/2026. Orientation **validée par Guillaume** le 16/12 : préparer la future version iOS avec Kotlin Multiplatform (KMP), **sans migration massive et sans retarder l'Alpha 2**, sans abonnement Apple ni interface iOS complète. Contexte général : `reviews/PORTABILITY_IOS.md`.

> **Mise à jour du 22/12/2026.** Les §2 et 3 décrivent la preuve de concept du 16/12. Depuis, presque tout `libs/ev` compile pour iOS avec ses tests, grâce à des équivalents des appels Java côté iOS plutôt qu'à des retouches de `libs/ev`. État à jour : `IOS.md`. Le 26/12, l'app iPhone utilise ce code par le module `phone` (`IOS.md` §7 quater).

## 1. Architecture cible

```
                ┌──────────────── Android ────────────────┐   ┌──────────────── iOS ────────────────┐
  Interface     app/ (écrans, volet, réglages)              │   SwiftUI/UIKit (iphone/Maps)          │
  Voiture       libs/car (Android Auto)                     │   CarPlay (iphone/Maps/Core/CarPlay)    │
  Système       BLE Android, TextToSpeech, notifications,   │   CoreBluetooth, AVSpeechSynthesizer,   │
                SharedPreferences, HttpURLConnection        │   Live Activities, UserDefaults, URLSession
                └───────────────────┬─────────────────────┘   └───────────────────┬─────────────────┘
                                    │  interfaces (ObdTransport, HttpFetcher, Clock, stockage, voix)
                ┌───────────────────┴───────────────────────────────────────────────┴─────────────────┐
  Métier KMP    libs/ev : commonMain (énergie, planificateur, IRVE, OBD2 protocole, alertes, voix,
                trafic, cartes, recherche, Places) ; jvmMain/androidMain et iosMain = petits adaptateurs
                └───────────────────────────────────────┬─────────────────────────────────────────────┘
  Moteur C++    libs/ (carte, routage + volt_*, recherche, stockage)  ← JNI (Android) / CoreApi (iOS), minces
  Données       .mwm, pack IRVE (CSV gzip), packs Places, DATEX II, profils véhicule/OBD (JSON), voix ONNX
```

Principes :
- Un seul code métier Kotlin, compilé en bytecode JVM pour Android (comme aujourd'hui) et en framework natif `VoltEvCore` pour iOS.
- Le C++ reste le moteur commun de carte, routage et recherche. Ce qui touche au graphe routier reste en C++.
- Chaque plateforme n'écrit que l'interface, la voiture (Android Auto / CarPlay) et les adaptateurs système.

## 2. Preuve de concept (faite)

Module autonome `android/libs/ev-kmp-poc` (pas inclus dans le build Android, donc aucun effet sur l'APK ni sur la CI). Il compile `ChargingCurve.kt`, `EnergyConsumptionEstimator.kt` et `VehicleProfile.kt` **lus directement dans `libs/ev`**, sans copie.

Résultats mesurés le 16/12 dans le cloud Linux, avec Kotlin 2.5.0 et Gradle 9.8.2 :

| Étape | Résultat |
|---|---|
| `compileKotlinJvm` (Android/JVM) | OK |
| `compileKotlinIosArm64` (iPhone, klib) | OK, depuis Linux |
| `compileKotlinIosSimulatorArm64` (klib) et `compileTestKotlinIosSimulatorArm64` | OK, depuis Linux |
| `jvmTest` : 5 tests communs (`kotlin.test`) sur le modèle énergétique | 5/5 réussis |
| `linkDebugFrameworkIosSimulatorArm64` (framework `VoltEvCore`) | **Sauté : il faut macOS et Xcode** |
| `iosSimulatorArm64Test` | **Sauté : il faut macOS** |

Le seul changement nécessaire dans `libs/ev` a été une ligne : `import kotlin.jvm.JvmField` dans `VehicleProfile.kt`. Sur la JVM, cette annotation est importée implicitement, ce qui n'est pas le cas en code commun. Ce changement n'a aucun effet sur Android.

**Ce que ça prouve** : le modèle énergétique tel qu'il est compile aujourd'hui pour iOS, et la vérification peut tourner sur un runner Linux gratuit.

**Ce que ça ne prouve pas encore** :
- l'édition de liens du framework ;
- l'exécution sur un iPhone ou sur le simulateur ;
- l'appel depuis Swift.

Ces trois points demandent un Mac (le runner macOS de GitHub, gratuit pour un dépôt public, suffit pour le simulateur, sans compte Apple). Aucun workflow n'a été ajouté.

## 3. Inventaire des dépendances incompatibles KMP

Méthode : `libs/ev/src/main` entier (66 fichiers de l'Alpha 2) compilé en `commonMain` pour `iosArm64` (build jetable, hors dépôt). 651 erreurs au total, regroupées ci-dessous par fichier. Les erreurs en cascade sont comptées une seule fois.

### 3.1 Compile déjà en commun : 28 fichiers

`BatteryState`, `ChargingCurve`, `ChargingStation`, `DrivingDetector`, `EnergyConsumptionEstimator`, `TripEnergyMonitor`, `VehicleProfile` (après la ligne d'import), `VehicleTelemetry`, `alerts/ChargeOutlook`, `maps/MapBatchPlan`, `notification/EvNotification`, `notification/NavigationNotificationModel`, `obd/BleSerialProfiles`, `obd/Elm327` (dont la garde lecture seule `isAllowed`), `obd/ObdApproval`, `obd/ObdModel`, `traffic/RouteTrafficSummary`, `traffic/TrafficRoutingGate`, `voice/Announcement`, `voice/AssistanceLevel`, `voice/EvAnnouncements`, `voice/NavVoice`, `voice/SpeechNormalizer`, `voice/SpeechQueue`, `voice/UtteranceTracker`, `voice/VoiceBench`, `voice/VoiceIdentity`, `voice/VoiceScenario`.

### 3.2 Corrections triviales : annotations d'interopérabilité Java (7 fichiers)

`@JvmStatic`, `@JvmField` et `@JvmOverloads` existent en commun mais doivent être importés (`kotlin.jvm.*`). Fichiers concernés : `ArrivalEstimate`, `CarReportedEnergy`, `ChargerSummary`, `ChargingStopMarks`, `RouteCorridor`, `nav/HeadingPolicy`, `ui/VehicleAppearance`. Ces annotations reviennent aussi dans les fichiers des catégories suivantes.

### 3.3 Fonctions JVM simples

| Dépendance | Fichiers | Remplacement commun |
|---|---|---|
| `Math.toRadians`, `toDegrees`, `PI`, `round` | `Geo`, `CarTripText`, `maps/NearbyMaps`, `traffic/TrafficMatcher`, `IrveStations` | `kotlin.math` (`PI`, `round`) + fonctions `toRadians`/`toDegrees` dans `Geo` |
| `System.currentTimeMillis` | `ManualVehicleDataProvider`, `PriorityVehicleDataProvider`, `SocEstimator`, `VehicleDataProvider`, `VoltVehicle`, `obd/*` | Horloge injectée (déjà paramètre `clock` dans plusieurs classes) ou `kotlin.time.Clock` |
| `String.format`, `Locale` | `IrveCsv`, `obd/ObdCsv`, `obd/ObdLog`, `obd/SimulatedElm327`, `voice/SpeechRouter`, `search/SearchQueryRelaxer`, `obd/ObdVehicleDataProvider` | Formatage explicite (Kotlin pur), `expect/actual` pour la locale |
| `java.util.PriorityQueue` | `EVRoutePlanner` (le planificateur d'arrêts) | Petit tas binaire commun (≈ 40 lignes) ou liste triée ; tests du planificateur inchangés |
| `java.text.Normalizer` (accents) | `search/SearchQueryRelaxer` | Table de translittération commune ou `expect/actual` |
| `BigDecimal`/`MathContext` | `IrveCsv` (arrondi des coordonnées à l'export) | Arrondi décimal explicite |

### 3.4 Concurrence JVM : à revoir, pas seulement à recompiler

`synchronized(...)`, `@Synchronized`, `@Volatile`, `AtomicBoolean`, `ConcurrentHashMap`, `Thread`, `InterruptedException` apparaissent dans `ManualVehicleDataProvider`, `PriorityVehicleDataProvider`, `SocEstimator`, `VehicleDataProvider`, `RouteProfileCache`, `alerts/DrivingAlerts`, `announce/DriverAnnouncements`, `traffic/TrafficOverlay`, `IrvePackUpdate`, `obd/ObdLog`, `obd/SimulatedElm327` et `obd/ObdVehicleDataProvider`.

`@Synchronized` compile en commun mais **ne protège rien sur iOS**. Il faut donc un vrai choix :
- soit confiner l'état à un seul thread (la règle déjà appliquée dans `DrivingAlertCenter` et `VoltNavVoice`) ;
- soit utiliser `kotlinx-atomicfu` (Apache 2.0) ou des coroutines.

`ObdVehicleDataProvider` est le cas le plus lourd. Il faut séparer le **protocole** (commun : requêtes, décodage, approbation, profils) de la **boucle de lecture sur thread** (adaptateur par plateforme).

### 3.5 Entrées/sorties, dates, XML : adaptateurs par plateforme

| Dépendance | Fichiers | Cible |
|---|---|---|
| `java.io` (flux, `Reader`/`Writer`, `File`), `java.util.zip` (gzip) | `CsvReader`, `IrveCsv`, `IrveStations`, `IrvePackUpdate`, `traffic/TrafficCache`, `traffic/DirSiteTable` | Le cœur reçoit des `String`/`ByteArray` ou une interface de source de lignes ; lecture de fichier et gzip dans l'adaptateur (ou `okio`, Apache 2.0) |
| `SimpleDateFormat`, `Calendar`, `TimeZone`, `Date` | `IrvePackUpdate`, `obd/ObdCsv`, `obd/ObdLog`, `traffic/TrafficModel` | `kotlinx-datetime` (Apache 2.0) |
| `javax.xml` DOM (DATEX II) | `traffic/Datex2Parser` | Parseur XML commun (par exemple `xmlutil`, Apache 2.0, à vérifier) ou `expect/actual` (DOM sur JVM, `NSXMLParser` sur iOS) |
| `HttpURLConnection` | `traffic/UrlConnectionHttpFetcher` | Reste en `jvmMain` : c'est déjà l'adaptateur de l'interface `HttpFetcher`. iOS : `URLSession` |
| Exceptions JVM (`IOException`…) | plusieurs | Exceptions Kotlin communes ou `expect class` |

Total : 28 fichiers prêts, 7 triviaux, ≈ 15 fichiers avec des remplacements simples, ≈ 15 fichiers à scinder entre cœur commun et adaptateur. **Aucun fichier n'est à réécrire entièrement.**

## 4. Étapes de migration progressive (après l'Alpha 2)

Chaque étape est livrable seule, garde l'APK identique et réutilise les tests existants.

0. **Fait** : preuve de concept, inventaire, règles de portabilité (`CLAUDE.md`, `PORTABILITY_IOS.md` §11).
1. **Garde-fou CI sur Linux**. Le module PoC devient un contrôle : compilation `iosArm64` de la liste des fichiers déjà communs. Coût : un job Linux de moins d'une minute. Tout ajout JVM dans ces fichiers casse alors le contrôle, ce qui empêche d'aggraver la dette. À faire par le fil CI, avec l'accord de Guillaume.
2. **Corrections triviales** (§3.2 et §3.3 hors planificateur) : imports `kotlin.jvm.*`, `Geo.toRadians`, horloge injectée. On agrandit la liste des fichiers vérifiés au fur et à mesure.
3. **Bascule de `libs/ev` en module KMP** (`kotlin("multiplatform")` + cible Android) : `src/main/java` devient `commonMain`, et ce qui reste JVM part dans `androidMain`. Les tests JUnit existants tournent en `androidUnitTest`, puis passent progressivement en `commonTest`. L'app ne change pas : elle voit le même module `:libs:ev`. C'est le seul pas qui touche le build Android ; à faire dans une PR dédiée, avec la CI complète.
4. **Planificateur et IRVE** : tas binaire commun, lecture IRVE à partir de lignes, `kotlinx-datetime`.
5. **Concurrence et OBD2** : confinement ou atomicfu ; séparation du protocole OBD et de la boucle de lecture.
6. **Trafic** : parseur DATEX II commun ou `expect/actual`, cache à partir d'octets.
7. **Profils en données** : `vehicles.json` et `obd_profiles.json` lus par `libs/ev`, avec les sources des PID dans `OBD2.md`.
8. **Démarrage iOS** (décision de Guillaume, Mac nécessaire) : lien du framework `VoltEvCore`, tests sur simulateur dans un job macOS, premier écran Swift qui appelle le modèle énergétique.

Pendant l'Alpha 2 : seulement les règles et ce document. Aucune de ces étapes n'est lancée.

## 5. Licences

KMP, la bibliothèque standard Kotlin, `kotlinx-datetime`, `kotlinx-atomicfu`, `kotlinx-coroutines` et `okio` sont sous Apache 2.0, ce qui est compatible avec la licence de VoltNav et la version payante prévue. `xmlutil` est à vérifier avant tout ajout.
