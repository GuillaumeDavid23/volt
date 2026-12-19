# Vehicle catalogue (Alpha 3, lot A3-2)

The « Add a vehicle » screen and the first-launch offer search one file shipped in the APK:
`android/app/src/main/assets/volt/vehicle_catalog.json`. It is built by `tools/volt/vehicle_catalog.py` from two open datasets. Their licences ship next to it in `assets/volt/vehicle_catalog_LICENSES.txt` (copy: `docs/volt/licenses/VEHICLE_CATALOG.txt`).

## Sources

| Vehicles | Source | Licence | Version used | Entries |
|---|---|---|---|---|
| Electric | [OpenEV Data](https://github.com/open-ev-data/open-ev-data-dataset), layered `src/` fragments merged as the dataset documents it, French market only | CDLA-Permissive-2.0: data may be shared modified if the agreement text ships with it (done); no obligation on results | commit 8edb266d (2025-12-30) | 760 |
| Combustion, hybrid, plug-in hybrid | [ADEME Car Labelling](https://www.data.gouv.fr/datasets/ademe-car-labelling), one entry per make + model + commercial description + energy, highest mixed WLTP consumption kept | Licence Ouverte 2.0: attribution (shown in the picker and the licence file) | file of 2026-12-15 | 558 |

Both licences allow a paid version of VoltNav. No personal data. No vehicle registration lookup: no open and free source exists (decision of 16/12/2026).

## Format (version 1)

```json
{"version":1,"generated":"2026-12-16",
 "sources":[{"id":"openev","name":"OpenEV Data","url":"…","licence":"CDLA-Permissive-2.0"}, …],
 "entries":[{"id":"openev:peugeot/e_208/2023/e_208","make":"Peugeot","model":"e-208","year":2023,
   "powertrain":"ELECTRIC","kind":"CAR","usableKwh":46.0,"maxAcKw":11.0,"maxDcKw":100,"wltpKm":362,
   "massKg":1455,"lengthMm":4055,"widthMm":1745,"heightMm":1430,"source":"openev"}, …]}
```

Optional fields: `year`, `variant`, `fuel` (`FuelType` name), `usableKwh`, `maxAcKw`, `maxDcKw`, `wltpKm`, `liters100km`, `electricWhKm`, `electricRangeKm`, `massKg`, `lengthMm`, `widthMm`, `heightMm`. A missing field is unknown, never zero. `powertrain` and `kind` are the names of the Kotlin enums. The file is neutral: a future iOS app reads it as is.

## How the app uses it

- `VehicleCatalog` (`android/libs/ev`, pure Kotlin) parses the file and searches it: every typed word must appear in make, model, year or variant, ignoring case, accents and dashes (`e208` finds `e-208`). VoltNav's own profiles (`VehicleProfile.ALL`, with a reconstructed charging curve) come first.
- `VehicleCatalog.toVehicle` creates the garage vehicle:
  - catalogue figures are marked **source de données** (`Provenance.PROVIDER`) with the source cited;
  - the consumption at 90 km/h is **estimated** as usable kWh / WLTP range × 1.2 (WLTP is measured at low average speed; 1.2 matches the highway figures VoltNav checked for the e-208 and the Kona);
  - the DC charging curve is the cautious curve under the peak power, **estimated**;
  - a missing consumption or peak power gets the same cautious default as a vehicle typed by hand (170 Wh/km, 50 kW), **estimated**;
  - the height fills the vehicle size (toll class, restrictions).
- Plug-in hybrids have no usable battery capacity in ADEME: they get no battery estimate until the driver types it.

## Known limits (checked on 16/12/2026)

- OpenEV Data is young and uneven. Examples found while building the file: the e-208 2023 is listed with 46 kWh net, 100 kW motor and 362 km, which are the 2020 figures (ev-database gives 48.1 kWh for the 2023 car); the 2024 and 2025 e-208 show 50 kWh, which looks like the gross capacity; the Kona Electric "Standard Range" 2023 has the first-generation 39 kWh battery and 7.2 kW single-phase AC. Hence the provenance shown next to every value, the correction in « Mes véhicules », and VoltNav's own profiles listed first.
- Corrections at generation (`OPENEV_CORRECTIONS` in `tools/volt/vehicle_catalog.py`, 18/12/2026): Hyundai Kona Electric 2023-2025 is the 2nd generation, but OpenEV gave it 36/58 kWh, 305/484 km and 4180 mm (none of its versions). Replaced by ev-database cars 1829 (48.4 kWh, 1690 kg, 75 kW DC, 377 km) and 1830 (65.4 kWh, 1773 kg, 105 kW DC, 514 km), 11 kW AC, 4355 × 1825 × 1575 mm, variants named « 48 kWh » / « 65 kWh ». The 48 kWh entries get the Kona physics parameters (`EnergyParamsCatalog`). `KonaParamsTest` checks the shipped file.
- No charging curves and no consumption in OpenEV: both are estimates until trips or OBD2 correct them (lot A3-3).
- 71 electric entries have no WLTP range (only Chinese cycles) and 39 no DC power: they use the cautious defaults.
- ADEME lists the models currently homologated in France, without model years. Older combustion cars are typed by hand.
- The file is 0.36 MB (30 kB gzipped), read once in the background when the picker opens.

## Updating

```
git clone --depth 1 https://github.com/open-ev-data/open-ev-data-dataset /tmp/openev
curl -L -o /tmp/ademe.csv https://data.ademe.fr/data-fair/api/v1/datasets/ademe-car-labelling/raw
python3 -I tools/volt/vehicle_catalog.py /tmp/openev /tmp/ademe.csv android/app/src/main/assets/volt/vehicle_catalog.json
```

Then update the commit and date in `assets/volt/vehicle_catalog_LICENSES.txt` and in this file, and run `VehicleCatalogTest` (it checks every entry of the shipped file parses and yields a vehicle the planner can use).
