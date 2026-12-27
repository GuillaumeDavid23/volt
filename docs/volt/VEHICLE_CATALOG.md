# Vehicle catalogue (Alpha 3, lot A3-2)

The « Add a vehicle » screen and the first-launch offer search one file shipped in the APK:
`android/app/src/main/assets/volt/vehicle_catalog.json`. It is built by `tools/volt/vehicle_catalog.py` from four open datasets (3 819 cars on 22/12/2026) and three cars checked by hand. Their licences ship next to it in `assets/volt/vehicle_catalog_LICENSES.txt` (copy: `docs/volt/licenses/VEHICLE_CATALOG.txt`).

## Sources

| Vehicles | Source | Licence | Version used | Entries |
|---|---|---|---|---|
| Electric | [OpenEV Data](https://github.com/open-ev-data/open-ev-data-dataset), layered `src/` fragments merged as the dataset documents it, French market only | CDLA-Permissive-2.0: data may be shared modified if the agreement text ships with it (done); no obligation on results | commit 8edb266d (2025-12-30), years 2023-2025 | 760 |
| Combustion, hybrid, plug-in hybrid | [ADEME Car Labelling](https://www.data.gouv.fr/datasets/ademe-car-labelling), one entry per make + model + commercial description + energy, highest mixed WLTP consumption kept | Licence Ouverte 2.0: attribution (shown in the picker and the licence file) | file of 2026-12-22, cars on sale now | 558 |
| Electric, 2011-2020 | [open-ev-data](https://github.com/OpenChargingCloud/open-ev-data): usable capacity, AC and DC power, sockets, mean consumption | MIT (text shipped) | commit 051ec6f (2020-07-30) | 109 |
| Combustion, hybrid, plug-in hybrid, 2012-2015 | [ADEME yearly files](https://www.data.gouv.fr/datasets/emissions-de-co2-et-de-polluants-des-vehicules-commercialises-en-france), one entry per make + model + energy + power, median consumption and mass | Licence Ouverte | June 2012, June 2013, March 2014, March 2015 | 2 392 |
| Hyundai Inster (42 kWh, 49 kWh, Cross 49 kWh), in none of the above | Hyundai sheets, see below | figures only, no database copied | 27/12/2026 | 3 |

### Hyundai Inster (`CHECKED_ENTRIES`)

| Figure | 42 kWh | 49 kWh | Cross 49 kWh | Source |
|---|---|---|---|---|
| Usable capacity | 39.0 | 46.0 | 46.0 | not published by Hyundai (42 and 49 are nominal): ev-database cars [2230](https://ev-database.org/car/2230/Hyundai-INSTER-Standard-Range) and [2231](https://ev-database.org/car/2231/Hyundai-INSTER-Long-Range); 46.0 also in the [auto motor und sport test](https://www.auto-motor-und-sport.de/test/hyundai-inster-mit-49-kwh-akku-im-test/technische-daten/); the Cross has the same battery |
| WLTP range, 17-inch wheels where they exist | 323 km | 359 km | 359 km | [French price list and sheet, 2 November 2026](https://www.hyundai.news/newsroom/dam/fr/fiches-tarif-et-%C3%A9quipements-2026/novembre-2026/Fiche%20technique%2C%20tarif%2C%20%C3%A9quipements%20-%20INSTER%20-%20Novembre%202026.pdf) |
| Mass with driver | 1386 kg | 1416 kg | 1439 kg | same |
| AC, DC peak | 11, 74 kW | 11, 85 kW | 11, 85 kW | [German technical data](https://www.hyundai.news/newsroom/dam/de/Pressemappen/Hyundai_INSTER_Technische_Daten_0226.pdf) |
| Size (height with roof bars, for the toll class) | 3825 × 1610 × 1610 mm | same | 3845 × 1610 × 1610 mm | French sheet |

No drag coefficient was found: the energy model uses the class defaults, on the cautious side, with their wider uncertainty, until trips correct them. The heat pump is an option in France. Nothing was measured on a real Inster, and no OBD2 profile exists for it.

All these licences allow a paid version of VoltNav. No personal data. No vehicle registration lookup: see [PLATE_LOOKUP.md](PLATE_LOOKUP.md).

## Format (version 1)

```json
{"version":1,"generated":"2026-12-16",
 "sources":[{"id":"openev","name":"OpenEV Data","url":"…","licence":"CDLA-Permissive-2.0"}, …],
 "entries":[{"id":"openev:peugeot/e_208/2023/e_208","make":"Peugeot","model":"e-208","year":2023,
   "powertrain":"ELECTRIC","kind":"CAR","usableKwh":46.0,"maxAcKw":11.0,"maxDcKw":100,"wltpKm":362,
   "massKg":1455,"lengthMm":4055,"widthMm":1745,"heightMm":1430,"source":"openev"}, …]}
```

Optional fields: `year`, `variant`, `fuel` (`FuelType` name), `usableKwh`, `maxAcKw`, `maxDcKw`, `wltpKm`, `liters100km`, `electricWhKm`, `electricRangeKm`, `massKg`, `lengthMm`, `widthMm`, `heightMm`, `yearTo` (last year listed, `year` being the first), `cycle` (`NEDC` when the consumption predates WLTP), `meanWhKm`, `connectors`, `dcCurve`, `noDc` (the source says there is no fast charging socket). A missing field is unknown, never zero. `powertrain` and `kind` are the names of the Kotlin enums. The file is neutral: a future iOS app reads it as is.

## How the app uses it

- `VehicleCatalog` (`android/libs/ev`, pure Kotlin) parses the file and searches it: every typed word must appear in make, model, year or variant, ignoring case, accents and dashes (`e208` finds `e-208`). VoltNav's own profiles (`VehicleProfile.ALL`, with a reconstructed charging curve) come first.
- `VehicleCatalog.toVehicle` creates the garage vehicle:
  - catalogue figures are marked **source de données** (`Provenance.PROVIDER`) with the source cited;
  - the consumption at 90 km/h is **estimated** as usable kWh / WLTP range × 1.2 (WLTP is measured at low average speed; 1.2 matches the highway figures VoltNav checked for the e-208 and the Kona);
  - the DC charging curve is the cautious curve under the peak power, **estimated**;
  - a missing consumption or peak power gets the same cautious default as a vehicle typed by hand (170 Wh/km, 50 kW), **estimated**;
  - the height fills the vehicle size (toll class, restrictions).
  - a consumption measured on the NEDC cycle (2012-2015) is raised to its WLTP equivalent, x 1.19 for petrol and x 1.24 for diesel, and marked **estimated** ([ICCT, May 2020](https://theicct.org/sites/default/files/publications/On-the-way-to-real-world-WLTP_May2020.pdf), p. 12; hybrids have no published ratio and use the one of their fuel);
  - a car without a fast charging socket (`noDc`: most Zoe) gets no DC power and is planned at its AC power.
- `VehicleChooser` (same package) gives the lists of the first launch: `makes`, `models(make)`, `years(make, model)`, `powertrains(make, model, year)`, `versions(...)`, then `VehicleChooser.vehicle(choice, id, year)`. No step is a dead end. A year no source lists offers the nearest version with `exactYear = false`, which the screen says.
- No open source gives the **tank capacity**: it stays unknown until the driver types it, never guessed.
- Plug-in hybrids have no usable battery capacity in ADEME: it is estimated as `electricRangeKm` × `electricWhKm`, shown as an estimate and editable. Without both figures it stays unknown until the driver types it.

## Known limits (checked on 16/12/2026)

- OpenEV Data is young and uneven. Examples found while building the file: the e-208 2023 is listed with 46 kWh net, 100 kW motor and 362 km, which are the 2020 figures (ev-database gives 48.1 kWh for the 2023 car); the 2024 and 2025 e-208 show 50 kWh, which looks like the gross capacity; the Kona Electric "Standard Range" 2023 has the first-generation 39 kWh battery and 7.2 kW single-phase AC. Hence the provenance shown next to every value, the correction in « Mes véhicules », and VoltNav's own profiles listed first.
- Corrections at generation (`OPENEV_CORRECTIONS` in `tools/volt/vehicle_catalog.py`, 18/12/2026): Hyundai Kona Electric 2023-2025 is the 2nd generation, but OpenEV gave it 36/58 kWh, 305/484 km and 4180 mm (none of its versions). Replaced by ev-database cars 1829 (48.4 kWh, 1690 kg, 75 kW DC, 377 km) and 1830 (65.4 kWh, 1773 kg, 105 kW DC, 514 km), 11 kW AC, 4355 × 1825 × 1575 mm, variants named « 48 kWh » / « 65 kWh ». The 48 kWh entries get the Kona physics parameters (`EnergyParamsCatalog`). `KonaParamsTest` checks the shipped file. Still sold with these figures in 2026 ([Hyundai France, technical sheet and prices, November 2026](https://www.hyundai.news/newsroom/dam/fr/fiches-tarif-et-%C3%A9quipements-2026/novembre-2026/Fiche%20technique%2C%20tarif%2C%20%C3%A9quipements%20-%20KONA%20Electric%20-%20Novembre%202026.pdf)): the 65 kWh entry of 2025 runs to 2026, or the year 2026 only offered the 48 kWh one.
- No charging curves and no consumption in OpenEV: both are estimates until trips or OBD2 correct them (lot A3-3).
- 71 electric entries have no WLTP range (only Chinese cycles) and 39 no DC power: they use the cautious defaults.
- **Gaps**: combustion cars of 2016-2025 no longer on sale, and electric cars first sold in 2021-2022 and dropped since. The nearest known version is offered. The European Environment Agency's registrations (`CO2 emissions from new passenger cars`, mass and WLTP consumption per version, every year since 2010) would fill the first gap; its servers were down on 22/12/2026 (« Temporary disruption »): to try again.
- The file is 1.06 MB (94 kB compressed in the APK), read once in the background when the picker opens.

## Updating

```
git clone --depth 1 https://github.com/open-ev-data/open-ev-data-dataset /tmp/openev
git clone --depth 1 https://github.com/OpenChargingCloud/open-ev-data /tmp/openev2020
curl -L -o /tmp/ademe.csv https://data.ademe.fr/data-fair/api/v1/datasets/ademe-car-labelling/raw
# and the yearly ADEME files 2012 to 2015 from the data.gouv.fr page above, unzipped
python3 -I tools/volt/vehicle_catalog.py --openev /tmp/openev --ademe /tmp/ademe.csv \
  --openev2020 /tmp/openev2020/data/ev-data.json --ademe-old 2012=A.csv 2013=B.csv 2014=C.csv 2015=D.csv \
  --out android/app/src/main/assets/volt/vehicle_catalog.json
```

Then update the commit and date in `assets/volt/vehicle_catalog_LICENSES.txt` and in this file, and run `VehicleCatalogTest` and `VehicleChooserTest` (they check every entry of the shipped file parses and yields a vehicle the planner can use).
