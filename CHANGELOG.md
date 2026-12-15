# Changelog

All notable changes to VoltNav are listed here. Changes inherited from Organic Maps are not repeated: see the [Organic Maps releases](https://github.com/organicmaps/organicmaps/releases).

Release tags follow semantic versioning from v0.1.0-alpha.1 (the first pre-release used the date-based tag `v2026.12.15-debug`); the in-app version name stays date-based, inherited from Organic Maps. Status words are deliberate: **untested** means not yet validated on a phone, in a car or with a real OBD2 adapter.

## [Unreleased]

## [0.1.0-alpha.1] - 2026-12-15

First alpha for road tests: debug APK (arm64) built by CI with every merged feature. **Not yet tried in a car or in Android Auto.** Tested so far on a Samsung Galaxy S26 Ultra: app start of the new interface, and the in-app IRVE update (9 functional tests).

### Added
- VoltNav identity for the repository: logo, banner, social preview, brand guidelines (`docs/branding/`).
- English README with a French version, VoltNav contributing guide, issue templates (bug, feature, vehicle / OBD2 report, charging data), pull request template and release-notes categories.
- In-app update of the IRVE station pack from *Settings › Electric vehicle* ([#1](https://github.com/GuillaumeDavid23/volt/pull/1)). 9 functional tests passed on a Samsung Galaxy S26 Ultra; energy planning on real trips is still not validated.
- Visual redesign ([#2](https://github.com/GuillaumeDavid23/volt/pull/2)): 3D car position marker with color and halo (*Settings › Navigation appearance*), VoltNav day/night palette, navigation panels with written instructions, battery-at-arrival line, permanent category bar (charging, parking, food). App start confirmed on the S26 Ultra; the rest is untested on a phone.
- Navigation notification rebuilt on native templates ([#4](https://github.com/GuillaumeDavid23/volt/pull/4)): maneuver, distance, arrival time, Open / Voice / Stop actions, Android 16 Live Update request. Untested on a phone, on One UI's Now Bar and in Android Auto.

### Changed
- App name "VoltNav" ("VoltNav Debug" for debug builds), adaptive VoltNav launcher icon, APK named `VoltNav-<versionCode>-google-debug.apk`. Application id `fr.hexoria.volt` and signing are unchanged, so it installs over earlier builds.

## [2026.12.15-debug] - 2026-12-15

First pre-release: debug APK (arm64) built by CI, **not tried in a car**. A first debug build was later installed and started on a Samsung Galaxy S26 Ultra; the electric-vehicle features remain to be validated there.

### Added
- Pure Kotlin EV module (`android/libs/ev`): battery state with data origin (measured, estimated, simulated), read-only OBD2 guard and ELM327 parser, Peugeot e-208 (2020) parameters with cited sources, energy model, charging curve, charging-stop planner. Unit-tested.
- Bluetooth SPP transport with reconnection and sleep detection (untested on a real adapter) and a battery simulator labelled `SIM`.
- *Settings › Electric vehicle* screen.
- Battery in the Android Auto action strip (untested on the Desktop Head Unit and in a car).
- Offline IRVE station pack: 44,484 French stations, Licence Ouverte 2.0, data of 15 Dec 2026.
- Route energy profile from the C++ router, route corridor and station projection.
- Automatic charging stops on car routes, once per destination, never over the user's own waypoints (untested on a real trip).
- Trip energy monitor that learns a consumption correction factor from measured data only.
- CI workflow `volt-android.yaml`: unit tests, ktlint, detekt, debug APK.

### Changed
- Application id `fr.hexoria.volt`, app name "Volt", so it installs next to Organic Maps.

[Unreleased]: https://github.com/GuillaumeDavid23/volt/compare/v0.1.0-alpha.1...main
[0.1.0-alpha.1]: https://github.com/GuillaumeDavid23/volt/releases/tag/v0.1.0-alpha.1
[2026.12.15-debug]: https://github.com/GuillaumeDavid23/volt/releases/tag/v2026.12.15-debug
