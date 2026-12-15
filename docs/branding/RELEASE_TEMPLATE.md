# Release notes template

Copy this layout into each GitHub release. GitHub's "Generate release notes" button fills the change list using the categories in [`.github/release.yml`](../../.github/release.yml); keep the sections above it written by hand.

Release title: `VoltNav <version> (<debug|beta|stable>)`, for example `VoltNav 2026.12.20 (debug)`.
Tag: `v<version>[-debug|-beta]`. Mark every debug or beta build as **pre-release**.

```markdown
![VoltNav](https://raw.githubusercontent.com/GuillaumeDavid23/volt/main/docs/branding/assets/voltnav-banner.svg)

> [!WARNING]
> <One sentence on the build type and what it was tested on. Example: "Debug build, signed with a debug key. Tested on a Pixel 8 (Android 16) and the Android Auto Desktop Head Unit; not yet in a car.">

## Highlights
- <Feature>: <what it does for the driver>. <Status: tested on ... / untested>

## Known limitations
- <Copy the relevant lines from docs/volt/DECISIONS.md "Limites connues">

## Install
- APK: `VoltNav-<version>-<variant>-arm64.apk` (rename the CI artifact, which still uses the Organic Maps file name; arm64)
- Application id: `fr.hexoria.volt[.debug]`, installs next to Organic Maps
- SHA-256: `<checksum>`
- Built by CI run <link> from commit <sha>

## Data
- Maps: © OpenStreetMap contributors (ODbL), compiled by Organic Maps
- Charging stations: IRVE, transport.data.gouv.fr, Licence Ouverte 2.0, data of <date>

<!-- Generated release notes go below this line -->
```

Rules:

- A feature listed under Highlights says where it was tested. "Untested" is a valid and expected answer.
- Never present simulated, estimated or stale data as measured, or charger availability as certain.
- Keep the OpenStreetMap and IRVE attribution lines in every release.
