# Contributing to VoltNav

Thank you for helping VoltNav. This guide covers what is specific to VoltNav. For everything inherited from Organic Maps (code style, C++ conventions, translations, map styles), the upstream guide still applies: [docs/CONTRIBUTING.md](docs/CONTRIBUTING.md).

> [!IMPORTANT]
> The in-app "Report a bug" and support links still point to Organic Maps. Please do **not** use them for VoltNav problems: report VoltNav issues on this repository instead.

## Ways to help

- **Test reports.** Install a [pre-release](https://github.com/GuillaumeDavid23/volt/releases) and tell us what you actually tried and on which device, car and adapter.
- **OBD2 logs.** Raw responses from real vehicles are the most valuable contribution. Use the *Vehicle / OBD2 report* issue template.
- **Charging data.** Station data errors (wrong power, connector or location) found in VoltNav.
- **Code and documentation.** See below.

Map errors (roads, places, addresses) come from OpenStreetMap: please [fix them there](https://www.openstreetmap.org/fixthemap). Bugs in the map engine that also happen in Organic Maps are best reported [upstream](https://github.com/organicmaps/organicmaps/issues).

## Ground rules

1. **OBD2 is read-only, forever.** Only service `01`, `09`, `22` requests and local `AT` adapter commands may pass `Elm327.isAllowed`. Never widen it to session, write, actuation, routine or reset services, even behind a flag.
2. **Every OBD2 parameter needs a cited source** in [docs/volt/OBD2.md](docs/volt/OBD2.md), and is only exposed after validation on a real vehicle.
3. **Never present simulated, stale or estimated data as measured**, and never present charger availability as certain when it is not.
4. **Be honest about status.** Do not claim that something works on a phone, in a car or in Android Auto unless it was tested there. Update [docs/volt/ROADMAP.md](docs/volt/ROADMAP.md) accordingly.

## Where code goes

| Kind of change | Location |
|---|---|
| Vehicle, energy, planner, station logic (no Android API) | `android/libs/ev/` (pure Kotlin, JVM tests) |
| Android glue (Bluetooth, screens, routing hooks) | `android/app/src/main/java/fr/hexoria/volt/` |
| Changes to Organic Maps files | Small hooks only, listed in [docs/volt/ARCHITECTURE.md](docs/volt/ARCHITECTURE.md) |

Do not rename inherited namespaces, packages, classes or files: it would make every upstream merge painful.

## Branches

- `main`: VoltNav. Pull requests target `main`.
- `master`: untouched mirror of Organic Maps `master`. Upstream is **merged** into `main`, never rebased. See [docs/volt/BUILD.md](docs/volt/BUILD.md#fusionner-upstream).

## Before opening a pull request

Run the same checks as CI:

```bash
cd android
./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck \
          :app:ktlintCheck :app:detektCheck
```

- New logic comes with unit tests in `android/libs/ev/src/test/`.
- Commit messages follow `[subsystem] Summary in imperative mood` (max 80 characters) and carry a `Signed-off-by` line (`git commit -s`, see [docs/DCO.md](docs/DCO.md)).
- Fill in the pull request template, including **how it was tested** (unit tests, emulator, phone, Desktop Head Unit, car).
- Mention it if AI tools were used to write the change.

## Code of conduct

VoltNav follows the same code of conduct as Organic Maps: [docs/CODE_OF_CONDUCT.md](docs/CODE_OF_CONDUCT.md).

## License

By contributing, you agree that your contributions are licensed under the [Apache License 2.0](LICENSE), like the rest of the code.
