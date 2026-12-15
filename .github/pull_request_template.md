## What changed

<!-- One or two sentences: what and why. Link the issue: "Fixes #123" or "Related #123". -->

## How it was tested

<!-- Tick only what you actually did. -->
- [ ] Unit tests (`./gradlew :libs:ev:testDebugUnitTest`)
- [ ] ktlint and detekt
- [ ] Emulator
- [ ] Phone (model, Android version):
- [ ] Android Auto Desktop Head Unit
- [ ] Car (vehicle, adapter):

## Checklist

- [ ] OBD2 stays read-only: `Elm327.isAllowed` is not widened, any new parameter has a cited source in `docs/volt/OBD2.md`
- [ ] Simulated, stale or estimated data is never shown as measured; charger availability is never shown as certain
- [ ] Edits to Organic Maps files are small hooks, listed in `docs/volt/ARCHITECTURE.md`
- [ ] `docs/volt/ROADMAP.md` reflects the real status (tested or not)
- [ ] Commits follow `[subsystem] Summary` and are signed off (`git commit -s`)
- [ ] Licenses and attributions kept (Organic Maps, OpenStreetMap, IRVE)

## AI assistance

<!-- If AI tools were used, name the tool and model. Otherwise delete this section. -->
