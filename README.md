<p align="center">
  <a href="#readme"><img src="docs/branding/assets/voltnav-banner.svg" alt="VoltNav - Built for electric journeys." width="100%"></a>
</p>

<p align="center">
  <a href="https://github.com/GuillaumeDavid23/volt/actions/workflows/volt-android.yaml"><img src="https://img.shields.io/github/actions/workflow/status/GuillaumeDavid23/volt/volt-android.yaml?branch=main&label=CI&logo=githubactions&logoColor=white" alt="CI status"></a>
  <a href="https://github.com/GuillaumeDavid23/volt/releases"><img src="https://img.shields.io/github/v/release/GuillaumeDavid23/volt?include_prereleases&label=pre-release&color=00C8FF" alt="Latest pre-release"></a>
  <img src="https://img.shields.io/badge/status-prototype-F59E0B" alt="Status: prototype">
  <img src="https://img.shields.io/badge/platform-Android-53D8A1?logo=android&logoColor=white" alt="Platform: Android">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-0079A3" alt="License: Apache 2.0"></a>
  <a href="https://github.com/organicmaps/organicmaps"><img src="https://img.shields.io/badge/based%20on-Organic%20Maps-006C35" alt="Based on Organic Maps"></a>
</p>

<p align="center">
  <b>English</b> · <a href="README.fr.md">Français</a>
</p>

**VoltNav** is an open-source, offline-first navigation app for electric vehicles on Android. It reads the car's battery through a Bluetooth OBD2 adapter, estimates energy use along the route and plans charging stops, all on the phone: no account, no subscription, no server.

VoltNav is a fork of [Organic Maps](https://organicmaps.app). The map engine, offline maps, search and turn-by-turn navigation come from the Organic Maps Project; VoltNav adds an electric-vehicle layer on top and keeps the upstream code as untouched as possible.

> [!WARNING]
> **VoltNav is a prototype.** Nothing has been tried in a car yet: the OBD2 link, the charging-stop planner and the Android Auto display are verified by unit tests and CI builds only. Do not rely on it to reach a charger. The first target vehicle is a 2020 Peugeot e-208.

## Contents

- [Preview](#preview)
- [Features](#features)
- [Roadmap](#roadmap)
- [Download and install](#download-and-install)
- [Build from source](#build-from-source)
- [Architecture](#architecture)
- [Contributing](#contributing)
- [Data sources](#data-sources)
- [Credits and licenses](#credits-and-licenses)

## Preview

> [!NOTE]
> These are **design mockups**, not screenshots. They set the visual direction for the app ([docs/design](https://github.com/GuillaumeDavid23/volt/pull/2), in review) and were produced with an image-generation tool. The current app does not look like this yet.

<p align="center">
  <img src="docs/branding/previews/mockup-navigation-dark.jpg" width="300" alt="Design mockup: night navigation with battery at arrival">
  &nbsp;&nbsp;
  <img src="docs/branding/previews/mockup-vehicle-customization.jpg" width="300" alt="Design mockup: vehicle marker customization">
</p>
<p align="center"><sub>Mockup: night navigation · Mockup: navigation appearance settings</sub></p>

## Features

<!-- Maintainers: #1, #2 and #4 are merged. Move 🧪 rows to ✅ only once validated, replace the mockups with real screenshots and update README.fr.md the same way. -->

Status legend: ✅ inherited unchanged from Organic Maps, covered by unit tests, or validated on a phone where stated · 🧪 implemented, **not yet validated on a phone, never tested in a car or on a real adapter** · 🔍 in review (open pull request, not merged)

### Inherited from Organic Maps

| | Feature |
|---|---|
| ✅ | Offline maps based on OpenStreetMap, offline search |
| ✅ | Turn-by-turn car navigation with voice guidance |
| ✅ | No ads, no tracking, no account |
| 🧪 | Android Auto: the Organic Maps implementation, with two small VoltNav hooks; not yet run with the VoltNav build |

A VoltNav debug build (CI, commit `33905b18`) runs on the maintainer's phone (Samsung Galaxy S26 Ultra), where the in-app station-pack update passed 9 functional tests. The other electric-vehicle features and the new interface still have to be validated separately on the phone, then in the car.

### Electric-vehicle layer (VoltNav)

| | Feature | Notes |
|---|---|---|
| ✅ | Read-only OBD2 safety guard | Only read services (`01`, `09`, `22`) and local `AT` commands can be sent; everything else is refused before it leaves the phone. Unit-tested. |
| ✅ | Battery simulator | Lets you try the app without a car. Simulated values are always labelled `SIM`. |
| ✅ | Offline charging-station pack | 44,484 French stations from the IRVE open dataset (snapshot of 15 Dec 2026), shipped in the APK. Station availability is **not known**. |
| 🧪 | Battery level over Bluetooth OBD2 | State of charge and pack voltage for the Peugeot e-208 (2020), with reconnection and sleep detection. Never run against a real adapter. |
| 🧪 | Charging-stop planner | Optimises total trip time over a route corridor with the vehicle's charging curve. Unit-tested; wired to car routing but never tried on a real trip. |
| 🧪 | Automatic charging stops | When a car route is built from your position with a fresh battery reading, stops are added as waypoints once per destination. Your own waypoints are never touched. |
| 🧪 | Consumption learning | Compares measured and predicted energy during navigation and adjusts a correction factor. Learns from measured data only, never from simulated data. |
| 🧪 | Battery in Android Auto | Current and estimated-at-arrival battery in the action strip. Not yet run on the Desktop Head Unit or a car. |
| ✅ | In-app update of the station pack | *Settings › Electric vehicle*, over Wi-Fi. Output identical to the generation script on the full national file; 9 functional tests passed on a Samsung Galaxy S26 Ultra ([report](docs/volt/IRVE_REVIEW_REPORT.md)). This validates the station update only, not energy planning on real trips. |
| 🧪 | VoltNav visual redesign | 3D vehicle marker, night palette, navigation panels ([#2](https://github.com/GuillaumeDavid23/volt/pull/2), [design notes](docs/design/README.md)). App start confirmed on a Samsung Galaxy S26 Ultra; the rest is untested |
| 🧪 | Navigation notification | Maneuver, arrival time, Open / Voice / Stop actions, Android 16 Live Update request ([#4](https://github.com/GuillaumeDavid23/volt/pull/4), [notes](docs/volt/NOTIFICATIONS.md)) |

Data older than 2 minutes is shown with a `?` and the estimates that depend on it are hidden. VoltNav never presents simulated, stale or estimated data as measured.

## Roadmap

The detailed, honest status lives in [docs/volt/ROADMAP.md](docs/volt/ROADMAP.md) (French). In short:

- [x] Fork, VoltNav module, CI and debug APK
- [x] Read-only OBD2 stack, e-208 parameters with cited sources, simulator
- [x] Energy model, charging curve, charging-stop planner, offline station pack
- [x] First install of a debug build on a phone (Samsung Galaxy S26 Ultra)
- [x] In-app update of the station pack, validated on the phone
- [ ] Validate the electric-vehicle features and the new interface on the phone, then in the car (OBD2 adapter to choose: OBDLink MX+ or vLinker MC+)
- [ ] Validate the e-208 parameters on the real vehicle
- [ ] Android Auto validation on the Desktop Head Unit, then in the car
- [ ] Battery and range on the phone map, arrival battery and next stop in the navigation panel
- [ ] Charging stops and station icons in Android Auto
- [ ] Re-plan stops during navigation when the battery drops faster than expected
- [ ] Indicative real-time availability (IRVE dynamic data), always shown with its age
- [ ] Weather, prices, multiple vehicles

## Download and install

> [!CAUTION]
> Only debug builds exist. They are signed with a debug key and are not on any app store. So far a build has only been installed on one phone (Samsung Galaxy S26 Ultra), where only the station-pack update has been validated.

- **Pre-release APK** (arm64): [Releases](https://github.com/GuillaumeDavid23/volt/releases). Each release lists the commit it was built from and the APK's SHA-256.
- **Latest CI build**: the `volt-google-debug-arm64` artifact of the [Volt Android workflow](https://github.com/GuillaumeDavid23/volt/actions/workflows/volt-android.yaml) (GitHub sign-in required, kept 30 days).

Builds are for testing only: see the note on map servers under [Data sources](#data-sources) before sharing an APK publicly.

The app installs next to Organic Maps (application id `fr.hexoria.volt.debug`) and is labelled "VoltNav Debug" on the home screen, with the VoltNav icon. Minimum Android version is inherited from Organic Maps (API 21).

## Build from source

Requirements: JDK 21, Android SDK, NDK 29.0.14206865, CMake 3.31.6, Python 3.11+. Details and troubleshooting: [docs/volt/BUILD.md](docs/volt/BUILD.md) (French).

```bash
git clone https://github.com/GuillaumeDavid23/volt.git && cd volt
git submodule update --init --recursive

cd android
./gradlew assembleGoogleDebug -Parm64          # debug APK
./gradlew :libs:ev:testDebugUnitTest \
          :libs:ev:ktlintCheck :libs:ev:detektCheck \
          :app:ktlintCheck :app:detektCheck     # VoltNav checks (same as CI)
```

The VoltNav logic in `android/libs/ev` is pure Kotlin and its tests run on the JVM, without the NDK.

## Architecture

```mermaid
flowchart LR
  OBD["OBD2 adapter<br/>(Bluetooth SPP)"] --> Guard["Read-only guard<br/>Elm327.isAllowed"]
  Guard --> Provider["Vehicle data provider"]
  Sim["Simulator (SIM)"] --> Provider
  Provider --> State["VoltVehicle<br/>shared state"]
  IRVE["Offline IRVE pack"] --> Planner
  Route["Organic Maps router<br/>(C++ core)"] --> Corridor["Route corridor<br/>and energy profile"]
  Corridor --> Planner["Charging-stop planner"]
  State --> Planner
  Planner --> Stops["Waypoints"] --> Route
  State --> UI["Phone UI and Android Auto"]
```

| Location | Role |
|---|---|
| `android/libs/ev/` | VoltNav logic in pure Kotlin (OBD2, energy model, planner, stations), JVM tests |
| `android/app/src/main/java/fr/hexoria/volt/` | Android glue: Bluetooth, settings screen, routing hooks |
| `docs/volt/` | VoltNav technical documentation (French) |
| `docs/branding/` | Brand guidelines, logo and banner sources |
| everything else | Organic Maps, kept close to upstream |

Upstream files touched by VoltNav are small hooks, listed in [docs/volt/ARCHITECTURE.md](docs/volt/ARCHITECTURE.md). The `master` branch mirrors Organic Maps; `main` is VoltNav and merges upstream regularly.

## Contributing

Contributions are welcome, especially OBD2 logs from real vehicles and testing reports. Read [CONTRIBUTING.md](CONTRIBUTING.md) first: it covers the branch model, the safety rules for OBD2 code and how to report what was actually tested.

Two rules matter more than any other:

1. **OBD2 stays read-only.** No write, actuation, routine, session or reset service, ever. Every new parameter needs a cited source in [docs/volt/OBD2.md](docs/volt/OBD2.md).
2. **Be honest about status.** A feature is not "working" until it has been tested where it runs (phone, car, Android Auto).

Map data issues belong to [OpenStreetMap](https://www.openstreetmap.org/fixthemap). Bugs in the inherited map engine are best reported to [Organic Maps](https://github.com/organicmaps/organicmaps/issues) if they also happen there.

## Data sources

| Data | Source | License |
|---|---|---|
| Maps | © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), compiled and hosted by Organic Maps | [ODbL 1.0](https://opendatacommons.org/licenses/odbl/) · see [DATA_LICENSE.txt](DATA_LICENSE.txt) |
| Charging stations | [IRVE consolidated dataset](https://transport.data.gouv.fr/datasets/fichier-consolide-des-bornes-de-recharge-pour-vehicules-electriques), transport.data.gouv.fr | [Licence Ouverte 2.0 (Etalab)](https://www.data.gouv.fr/pages/legal/licences/etalab-2-0) |
| Terrain, Wikipedia and other map data | See [DATA_LICENSE.txt](DATA_LICENSE.txt) | Various |
| OBD2 parameters (e-208) | Public community research, each source cited in [docs/volt/OBD2.md](docs/volt/OBD2.md) | — |

> [!IMPORTANT]
> Map files are currently downloaded from the Organic Maps servers, as in the upstream app. **Before any public distribution of VoltNav, this must be settled**: either an agreement with Organic Maps (they ask to be contacted at `legal@organicmaps.app` before their servers are used by another product) or VoltNav's own map servers.

The app shows the station data source, license and date in *Settings › Electric vehicle*, next to the OpenStreetMap and Organic Maps notices. Station coverage is France (plus a few Belgian stations); availability is not known.

## Credits and licenses

<img src="docs/branding/assets/voltnav-mark.svg" width="56" align="right" alt="VoltNav mark">

VoltNav is built on the **[Organic Maps Project](https://organicmaps.app)** and would not exist without the work of its contributors and of the OpenStreetMap community. If you enjoy the maps, please consider [supporting Organic Maps](https://organicmaps.app/donate/).

- Source code: [Apache License 2.0](LICENSE). Copyright notices of Organic Maps and earlier authors are kept in [NOTICE](NOTICE), [data/copyright.html](data/copyright.html) and [.reuse/dep5](.reuse/dep5). Third-party libraries in `3party/` keep their own licenses ([LICENSES/](LICENSES)).
- Map and other binary data: see [DATA_LICENSE.txt](DATA_LICENSE.txt).
- VoltNav logo and banner: original work for this project, see [docs/branding](docs/branding/BRAND_GUIDELINES.md). The wordmark is drawn from Inter Display (SIL Open Font License 1.1).
- Contributors: [CONTRIBUTORS](CONTRIBUTORS) (Organic Maps) and the [commit history](https://github.com/GuillaumeDavid23/volt/commits/main).

VoltNav is an independent project. It is not affiliated with, endorsed by or supported by Organic Maps, OpenStreetMap, Stellantis, Peugeot or Google. Android and Android Auto are trademarks of Google LLC.
