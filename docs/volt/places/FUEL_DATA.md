# Fuel stations and official prices (Alpha 6, thermal and hybrid vehicles)

Guillaume's brief of 22/12, §6: suggest stations that sell the selected fuel, with price, detour and the remaining
range. The energy thread owns the vehicle model and the refuelling choice. Places provides the data described
here. Measured on the flow downloaded on 22/12 at 17:55 UTC.

## 1. Source

| | |
|---|---|
| Dataset | « Prix des carburants en France - Flux instantané - v2 », [data.gouv.fr](https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree), harvested from data.economie.gouv.fr |
| Producer | Ministère de l'Économie (DGCCRF). Stations listed on prix-carburants.gouv.fr (order of 12/12/2006) |
| Licence | Licence Ouverte 2.0 (Etalab): reuse allowed, commercial use included, with attribution and the date of the data |
| Refresh | The source updates every 10 minutes; data.gouv.fr harvests every 15 minutes |
| Download | `https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/exports/json` (gzip, 4.6 MB, 29 MB once decompressed) |

No scraping and no other price source. A price discrepancy is reported by the user on prix-carburants.gouv.fr.

## 2. What the flow holds (22/12, 17:55 UTC)

9,850 stations, 436 of them declared on a motorway (`pop` = A). 134 have no price at all.

| Fuel (flow → file) | Stations with a price | Median age | Older than 7 days | Older than 30 days | Temporary ruptures | National median |
|---|---|---|---|---|---|---|
| Gazole → `diesel` | 9,606 | 1.3 days | 13 % | 1 % | 201 | 1.907 €/l |
| E10 → `e10` | 7,699 | 1.2 days | 14 % | 1 % | 331 | 1.879 €/l |
| SP98 → `sp98` | 7,935 | 1.4 days | 22 % | 2 % | 415 | 1.989 €/l |
| SP95 → `sp95` | 2,852 | 5.0 days | 35 % | 5 % | 637 | 1.958 €/l |
| E85 → `e85` | 4,015 | 4.2 days | 39 % | 9 % | 414 | 0.858 €/l |
| GPLc → `lpg` | 1,315 | 4.5 days | 43 % | 27 % | 740 | 1.077 €/l |

Limits measured:

- **A price is only what the station last declared.** Diesel and E10 are fresh; SP95, E85 and above all LPG are
  often old (LPG p90: 102 days). The date is shown with every price, and the energy thread must not rank on a stale
  price as if it were current (§4).
- **Positions:** 5,915 of 9,850 stations have only 3 decimals (about 100 m). Enough to place a station on a route,
  not to tell which side of a motorway it is on: the side and access come from Maps' graph
  (ROUTE_ALERTS_DATA.md §2 bis).
- **No brand, no name** in the flow. The places packs carry them: every station of the flow is linked to its place
  by `ref(ns='fuel', id=<id of the flow>)`. Checked on q3g FR-80: 111/111 stations of today's flow are linked, none
  new, none gone.
- **Outliers are real or wrong, we cannot tell:** 17 prices are more than 40 % above or 30 % below the national
  median of their fuel (islands, central Paris, a few E85 at 1.99-2.25 €/l). They are kept as declared; the UI
  may say « prix inhabituel ».
- Price timestamps are published with a « +00:00 » suffix but carry the station's clock time (same digits as
  the `@maj` field). The file keeps them without a zone rather than claim one; the difference (one hour at most)
  does not change the age shown in days.
- Services (toilets, shop, food, EV charging, car wash…) are declared by the operator and not verified.

## 3. Automated chain (Guillaume, 22/12 19:10 Paris)

Guillaume asked for an automated infrastructure rather than a static file: official French prices, refreshed on
the server every hour if the source allows it, shared by Android and iOS, cached for offline use, with the date of
the last refresh, old or missing prices flagged, stations filtered by fuel, the detour cost counted, a missing price
never taken as zero, and room for other European countries. The source refreshes every 10 minutes, so hourly is
allowed and stays light (4.6 MB compressed per download).

| Step | Where | Who |
|---|---|---|
| Hourly download, checks, immutable versioned file, index | `tools/volt/places/fuel/fuel_prices.py update --country=FR --out=DIR` (Python 3.9+ standard library and the system time zones, self-contained folder, cron on the server) | Places wrote it; the Application thread runs it on the VPS |
| Monitoring of freshness, failures and availability | `tools/volt/places/fuel/check_fuel.py` (§3.5) | Places wrote it; Application installs it |
| Hosting | `/packs/` of the private VPS, beside the other packs | Application |
| Reading, price age, rupture, fuel filter, stations near a point, offline cache | `android/libs/ev` package `fr.hexoria.volt.ev.fuel` (`FuelPrices`, `PriceAge`, `FuelPricesCache`), pure Kotlin, compiled for iOS with the rest of libs/ev | Places (gm7j0x patch 0004) |
| When the app downloads, display | app | Application |
| Choice of the station, detour cost, low-tank alert | `fr.hexoria.volt.ev.refuel` | energy thread |

### 3.1 Server job

`update` sends `If-None-Match` with the source's last ETag, then publishes nothing when the download fails, is
unreadable, has fewer than 8 000 stations or less than 90 % of the previous file, has a newest price older than
48 h (the source stopped), or is older than the published file. Otherwise it writes
`fuel-prices-FR-<YYYYMMDDHHMM>.tsv.gz` (never rewritten) and then, last, the index `fuel-prices-FR.json`
(`file`, `size`, `sha256`, `fetched`, `latest_price`, `stations`, licence and attribution). It keeps the last
48 versions. Exit codes: 0 published or unchanged, 2 download, 3 unreadable, 4 refused. Tests:
`voltplaces/tests/test_fuel_prices.py`.

Proposed cron (Application thread, after Guillaume's go for the VPS): `17 * * * * fuel_prices.py update
--country=FR --out=/srv/voltnav/packs/fuel/ --brands=places-brands-FR.sqlite && check_fuel.py --dir=…` (minute 17 to avoid the top of the hour).

**Signature.** The data key never goes on the VPS, so an hourly file built there cannot carry the data key's
signature. The file is protected by HTTPS, the testers' login, its SHA-256 in the index and the app's checks
(§3.3). Whether that is enough, or whether a separate key limited to prices should live on the server, is
left for later: on 22/12 the file ships unsigned (reversible, no key on the VPS). Room is kept for a signature:
the index may gain a `signature` field (detached signature of the file's bytes, with the id of its key) and a
reader that knows no such field ignores it, so adding one later changes neither the file nor the older apps.

### 3.2 File format, schema 2 (`fuel-prices-<CC>-<version>.tsv.gz`)

Tab-separated like the other Volt data files, so the Kotlin and native readers need no JSON library.

```
# kind=fuel-prices	schema=2	country=FR	currency=EUR	version=202612221755	fetched=1797962128	latest_price=1797959883	stations=9847	license=etalab-2.0
# attribution=Ministère de l'Économie, prix des carburants (prix-carburants.gouv.fr), Licence Ouverte 2.0
# source=https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree
# id	lat	lon	pos_m	flags	prices	ruptures	opening_hours	services	postcode	city
fr:80100001	50.105	1.835	100	A24	B7:1.899:1797930497;E10:1.889:1797670497	E5_95:P:1669451422;E85:T:		atm,toilets	80100	Abbeville
```

- `id`: country prefix and the official id. The places packs link the same official id (`ref` ns `fuel`), which
  gives the station's name and brand where the user installed the zone. Elsewhere the flow has no name: the app
  shows the city ("Station, Abbeville").
- Times are UTC epoch seconds. The French flow writes the Paris clock with a « +00:00 » suffix (on 22/12 at
  17:55 UTC its newest price was stamped 18:18): the server converts it with the Europe/Paris zone.
- `flags`: `A` motorway, `24` card payment at the pump around the clock.
- `prices`: `CODE:price:time`; `ruptures`: `CODE:T|P:time` (temporary or permanent, time empty when not given).
  Codes from the EN 16942 pump labels: `B7` (gazole), `E5_95` (SP95), `E5_98` (SP98), `E10`, `E85`, `LPG` (GPLc);
  `CNG`, `H2`, `B10`, `XTL` will be added with the countries that sell them. `FuelCode.of(FuelType)` maps the garage.
- A fuel absent from both lists is unknown. A price of 0 or unreadable is dropped by the reader, never kept as free.
- National file: 9,847 stations, 558 KB compressed with the brands.
- Column 12 `brand` (§3.6) is optional: a reader of 11 columns still works.

### 3.3 App side (libs/ev, `fr.hexoria.volt.ev.fuel`)

- `FuelPrices.parse` refuses another kind or schema and skips a line it cannot read.
- `PriceAge.of(price, now)`: `FRESH` ≤ 2 days, `RECENT` ≤ 7, `OLD` ≤ 30, `TOO_OLD` beyond.
- `FuelStation.sells(code)` (a price, or a temporary rupture), `isOutOf(code)`, `prices` (all fuels of the
  station: the energy thread applies the vehicle's compatibility, for instance E10 cars accepting SP95 and SP98).
- `FuelPrices.stationsNear(lat, lon, radiusKm, fuels)`, nearest first, on a 0.1° grid.
- `FuelPricesCache(dir)`: `load(country)` gives the last good file offline; `install(country, stream, sha256)`
  replaces it only when complete, matching the index, of the right country and not older. The time to show is
  `fetchedEpochS` (« prix actualisés le 22/12 à 18 h 55 »), and `latestPriceEpochS` reveals a stalled source.
- Proposed download policy (Application thread): the index (about 400 bytes) at most once an hour while a route is
  planned or driven, the file only when its `sha256` changed; never in the background otherwise.

### 3.5 Monitoring (Guillaume, 22/12 19:24 Paris)

Each run of `update` writes `fuel-prices-<CC>.status.json` (last attempt, last success, last code and message,
failures in a row). `tools/volt/places/fuel/check_fuel.py` reads the published files, either on the server
(`--dir`) or from outside over HTTPS as an app would (`--url`, testers' login from `VOLT_CHECK_USER` and
`VOLT_CHECK_PASSWORD`). It prints one JSON line and exits 0, 1 (warning) or 2 (failure):

| Check | Warning | Failure |
|---|---|---|
| Age of the published file (the job runs hourly) | > 3 h | > 12 h |
| Newest declared price behind the download (source alive: 16-37 min on 22/12) | > 6 h | > 48 h |
| Collections failed in a row | ≥ 2 | ≥ 6 |
| Index readable, its file reachable with the right size and SHA-256 | | any failure |

Proposed (Application thread): `--dir` every hour after the collection, `--url` from the existing endpoint checks
(`vps/check_endpoints.sh`), and an alert on exit code 2 through the channel the server already uses. Nothing is
installed yet.

### 3.6 Brand and its confidence (Guillaume, 22/12 21:23 Paris)

The official flow has no brand or name. Two sources, in this order:

1. **OpenStreetMap tags of the station** (`fuel/osm_stations.py` then `fuel/fuel_brands.py`): the `brand` tag,
   else `operator`, else a known brand at the start of `name`. The OSM station is tied to the official one by its
   `ref:FR:prix-carburants` tag when it has one, else by position (100 m, or 300 m for coordinates given to 2
   decimals, with a single station in reach). Two OSM stations of different brands in reach: no brand.
   This is ODbL data: it goes in a separate file, `fuel-brands-osm-<CC>-<date>.tsv.gz` (§3.8), never in the
   Licence Ouverte prices file. The app joins both by station id.
2. **Neighbouring shops** (`fuel/brands.py`, national pack `places-brands-FR`, SIRENE and Overture): an oil brand
   within 100 m, else a supermarket brand within 150 m when no other supermarket group is within 300 m. Columns
   12-14 of the prices file: `brand`, `brand_conf`, `supermarket`.

Confidence levels, given before measuring (Kotlin `BrandConfidence`):

| Level | Rule |
|---|---|
| HIGH | OSM `brand` tag, station tied by its official id or within 50 m |
| MEDIUM | OSM `brand` tag at 50-100 m; OSM `operator` or `name`; oil brand of a neighbouring shop |
| LOW | supermarket brand of a neighbouring shop; OSM `brand` tag outside the brand table |

`supermarket` (1, 0, empty = unknown) comes from the brand table `fuel/brand_names.py` (one table for both sources,
same display names and groups). The app takes the source of higher confidence, and the OSM one on a tie.
The energy thread applies a preference only at HIGH or MEDIUM.

**Independent national check, set before measuring (22/12):** reference = the brand published by the brands
themselves, i.e. the AllThePlaces stations of Overture (CC0, store locators, independent of OSM tags), only where
one reference group lies within 100 m. Sample: 400 official stations drawn with seed 20261222 among those with a
reference, departments 80 and 62 excluded (the rule above was set on them). For the check, the neighbour rule
uses an index rebuilt from Overture **without** AllThePlaces, so it is not judged on its own source. A brand counts
as right when its group matches (TotalEnergies = Total Access = Elan). Targets: HIGH ≥ 97 %, MEDIUM ≥ 90 %, LOW ≥
70 % right. A level that misses its target is moved down one step in the shipped table; no threshold is retuned
on this sample. Script `bench/fuel_brands_eval.py`, results in §3.6.1.

#### 3.6.1 Result of the check (22/12, OSM extract of 19/12, prices of 22/12 17:55 UTC)

2,412 official stations outside 80/62 have one reference group within 100 m; 400 drawn, 90 departments.

| Rule (level given before measuring) | Right | Target | Shipped as |
|---|---|---|---|
| OSM `brand` tag, tied by id or ≤ 50 m (HIGH) | 375/390 = 96.2 % (95 % CI 93.8-97.7) | 97 % | **MEDIUM** |
| OSM `operator` or `name` (MEDIUM) | 1/1 | 90 % | MEDIUM (too few to judge) |
| OSM `brand` outside the table (LOW) | 0/4 | 70 % | **dropped**: no brand |
| Oil brand of a neighbouring shop (MEDIUM) | 100/115 = 87.0 % (79.6-91.9) | 90 % | **LOW** |
| Supermarket brand of a neighbouring shop (LOW) | 134/146 = 91.8 % (86.2-95.2) | 70 % | LOW |

One correction was made after reading the disagreements, and only this one: 9 of the first 26 were Cora stations
that the OSM tags call Carrefour. Carrefour rebranded every Cora in France from 1 October 2024 (and bought Match),
so the brand table now puts Cora and Match in the Carrefour group; the reference was out of date, not OSM. Before
it, the first rule scored 358/384 = 93.2 %. The other disagreements are spread over 15 pairs of brands (a neighbouring
station of another brand within 100 m, or a change of brand), without a pattern to fix.

So no rule earns HIGH. 9,018 of the 9,847 stations (92 %) get a brand from the first rule, MEDIUM once shipped.

#### 3.6.2 Second rule for HIGH, set before measuring (22/12)

HIGH = the OSM `brand` tag rule above **and** the neighbouring shops (§3.6, rule 2) give the same group. Measured on
the next 400 stations of the same draw (ranks 401-800, none of the first sample), neighbours rebuilt without
AllThePlaces as before. Target 97 %; if it misses, HIGH stays empty. Results in §3.6.3.

#### 3.6.3 Result and levels shipped (22/12)

Ranks 401-800, 87 departments: tag and neighbours agree 227/234 = **97.0 %** (95 % CI 94.0-98.5), target met by
the smallest margin; the other tagged stations (tag alone) 142/152 = 93.4 %. On the same 400, the tag rule alone
scores 369/386 = 95.6 %, which confirms the first sample. Levels now shipped:

| Level | Rule | Measured | France (prices 22/12 20:45 UTC) |
|---|---|---|---|
| HIGH | OSM `brand` tag (id or ≤ 50 m) and neighbouring shops agree | 97.0 % | 5,575 stations |
| MEDIUM | OSM `brand` tag alone, or `operator`/`name` | 93.4 % | 3,608 |
| LOW | neighbouring shop only (oil 87 %, supermarket 92 %) | 87-92 % | 184 |
| none | OSM brand outside the table, two brands in reach, nothing near | | 480 of 9,847 |

On the server the neighbours come from `places-brands-FR`, which also holds AllThePlaces rows (CC0 via Overture):
more neighbours can agree than in the check, which excluded them. The reference covers chains only, so the share of
independent stations wrongly given a chain brand is not measured; an independent station rarely carries a table
brand in OSM. A HIGH brand is still not a certainty: about 3 in 100 are wrong.

### 3.8 OpenStreetMap brands file, schema 1 (`fuel-brands-osm-<CC>-<YYYYMMDD>.tsv.gz`, ODbL)

Built weekly (OSM changes slowly), never mixed into the prices file:

```
osmium tags-filter -R -O -o fuel.osm.pbf france-latest.osm.pbf nwr/amenity=fuel   # about 40 MB of memory
python3 osm_stations.py fuel.osm.pbf osm-fuel-FR.tsv
python3 fuel_brands.py --country=FR --source-date=<extract date> --neighbours=places-brands-FR.sqlite \
    <current prices file> osm-fuel-FR.tsv <dir>/fuel-brands-osm-FR-<date>.tsv.gz
```

`-R` matters: without it osmium keeps a node id set of over 1 GB (killed at 512 MB on the VPS, 23/12). With it,
stations mapped as areas lose their nodes and are matched by `ref:FR:prix-carburants` only; on Île-de-France both
ways give the same 823 brands. The France extract (`download.openstreetmap.fr/extracts/europe/france-latest.osm.pbf`,
5.9 GB on 19/12) is deleted after filtering; the filtered file is 1.2 MB, 12,541 stations, 10,147 of them with
`ref:FR:prix-carburants`. The index `fuel-brands-osm-<CC>.json` (file, size, sha256, source_date, licence,
attribution) is written last. Header `# kind=fuel-brands schema=1 country= source_date= stations= license=ODbL-1.0`,
then `# attribution=`, columns `id brand group conf src supermarket osm match`. 96 KB for France.

App side: `FuelPricesCache.installBrands(country, stream, sha256)` (at most daily, older extract ignored) and
`load()` returns the prices with `withBrands` applied. Station fields: `brand`, `brandConfidence`, `brandSource`,
`supermarket` (null = unknown). Without the brands file the app keeps the LOW neighbour brands.

### 3.7 Opening hours declared closed

1,148 stations declare every day closed while their prices are current (895 with a 24/7 card pump). The server
keeps their hours as unknown rather than "closed every day".

### 3.4 Other European countries

One module per country in `tools/volt/places/fuel/countries/` (`fr.py` today) gives the source URL, licence,
attribution, the station floor and a parser to the common rows; the file format and the app do not change. Nothing
is fetched from these countries today; their terms as read on 22/12 are in §5.

## 4. Display rules proposed to the energy thread

| Age of the price | Use |
|---|---|
| ≤ 2 days | Shown with its date (« 1,899 € le 18/12 »), used for the trip cost and to compare stations |
| 2-7 days | Shown with its date, used, marked « prix du 15/12 » |
| 7-30 days | Shown as « prix ancien (date) », not used to rank stations against fresher ones |
| > 30 days | Not shown as a price; the station stays as « carburant vendu, prix inconnu » |
| Temporary rupture | The station is not suggested for that fuel; « rupture déclarée le … » |

Availability on arrival is never certain: the rupture field is what the station declared, not a live stock.
The trip cost may use the national median of the fuel when the user gave no price, labelled as such
(« estimation, prix moyen national du 22/12 »). The energy thread keeps these rules in `ev.refuel`: FRESH and
RECENT prices are compared with each other, OLD is shown with its date but never as a saving, TOO_OLD or missing is
an unknown price, and a station out of the fuel is not suggested. For a low-tank alert, a station with an unknown
price can still be suggested, saying the price is unknown.

Two ages, never merged (Guillaume, 22/12 21:23 Paris):

- **Age of the national file** (`FuelPricesInfo.fileAge`, from `fetched`): one line for the whole list,
  « Prix officiels actualisés il y a 2 h » or, offline, « Hors ligne : prix actualisés il y a 3 jours ». Above 7
  days (OLDER), every price is shown as old, whatever its own date.
- **Age of each price** (`PriceAge`, from the date the station declared): next to the price, « 1,899 € le 18/12 ».
  A file refreshed an hour ago can hold a price declared 20 days ago; the file's freshness never makes it fresh.

Opening hours: only `OpeningHours.isOpen` (ev.refuel) decides, and an unknown or unreadable text gives null, shown
« horaires inconnus », never « ouvert ». A 24/24 card pump (`payAtPump24h`) is « automate 24 h/24 », not an open
shop. Hours are local time of the station.

Brand: the name is followed by nothing at HIGH, « probablement » at MEDIUM or LOW (« probablement Intermarché »),
and the attribution of its source in the credits. A brand or supermarket preference applies at HIGH or MEDIUM only.

## 5. Reuse conditions and attributions (checked 22/12)

What each source allows, as its publisher states it. "Shipped" means the data reaches the app.

| Source | Use | Licence and conditions | Attribution shown | Shipped |
|---|---|---|---|---|
| Prix des carburants, flux instantané v2 ([data.gouv.fr](https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree)) | prices, ruptures, hours, services | Licence Ouverte 2.0 (Etalab): commercial reuse allowed, source and date to be cited | « Ministère de l'Économie, prix des carburants (prix-carburants.gouv.fr), Licence Ouverte 2.0 » and the download time | yes, prices file |
| OpenStreetMap (extract [download.openstreetmap.fr](https://download.openstreetmap.fr/extracts/europe/)) | brand, operator, name of stations | ODbL 1.0: attribution, and a derived database made public must stay ODbL (share-alike). Kept in its own file so the prices file stays Licence Ouverte | « © les contributeurs d'OpenStreetMap (ODbL 1.0) », link openstreetmap.org/copyright | yes, file `fuel-brands-osm` |
| Overture Maps, places (via `places-brands-FR`) | neighbouring shops' brands | CDLA Permissive 2.0 (some rows also Apache 2.0 or CC0): reuse allowed, the licence text goes with redistributed data | « Overture Maps Foundation (CDLA Permissive 2.0) » | yes, column `brand` of the prices file |
| INSEE SIRENE (via `places-brands-FR`) | neighbouring shops' brands | Licence Ouverte 2.0 | « INSEE SIRENE (Licence Ouverte 2.0) » | yes, same column |
| AllThePlaces rows of Overture | reference of the brand check only | CC0 in Overture. Direct AllThePlaces import stays suspended (decision of 20/12) | none needed | no |
| Référentiel des noms et enseignes de stations-service, Chiffrex ([data.gouv.fr](https://www.data.gouv.fr/datasets/6a0f63071a36d728807f9026/)) | not used | ODbL 1.0, built from OpenStreetMap plus user corrections; neither independent of OSM nor needed | — | no |

The licence text of the ODbL and of the CDLA must be reachable from the app's credits; the prices file and the
brands file each carry their attribution line (`# attribution=`), and `FuelPrices.withBrands` joins both. The
display rule of §4 (source and date next to a price) is unchanged.

Other European countries, for later (nothing fetched):

| Country | Source | Terms read | Fits an hourly national file? |
|---|---|---|---|
| Italy | MIMIT, [prezzi praticati e anagrafica](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti) | IODL 2.0; daily CSV (prices at 8:00 the day before), marked experimental | yes, daily only |
| Spain | Ministerio, REST service listed on [datos.gob.es](https://datos.gob.es/en/catalogo/e05068001-precio-de-carburantes-en-las-gasolineras-espanolas) | the catalogue page states no licence: to check on the service's own legal notice before any use | unknown |
| Germany | MTS-K (Bundeskartellamt) direct, or [Tankerkönig](https://creativecommons.tankerkoenig.de) | MTS-K data is given to authorised consumer information services only. Tankerkönig's API is CC BY 4.0 but forbids bulk queries and periodic polling, and its historical files are NC | no, without an MTS-K authorisation (Guillaume's decision) |
| Austria | E-Control Spritpreisrechner | by regulation, the five cheapest stations per query, no bulk export | no |

A community survey on data.europa.eu (October 2026, unofficial) reaches the same verdicts for these four countries.
