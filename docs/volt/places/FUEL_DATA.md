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

## 3. File `fuel-prices-FR.json.gz` (schema 1)

Built by `tools/volt/places/fuel/fuel_prices.py FLUX.json OUT.json.gz [--fetched=ISO]`, tests
`voltplaces/tests/test_fuel_prices.py`. National, 9,847 stations, 810 KB gzip (5.7 MB JSON). It is separate from
the places packs on purpose: prices change daily, places monthly, and refuelling on a long route needs stations
outside the zones the user installed.

```json
{"kind": "fuel-prices", "schema": 1, "zone": "FR", "fetched": "2026-12-22T17:55:28Z",
 "source": "https://www.data.gouv.fr/…", "license": "etalab-2.0", "attribution": "Ministère de l'Économie, …",
 "national_median": {"diesel": {"eur_l": 1.907, "stations": 9606}, "…": {}},
 "stations": [{"id": 89100001, "lat": 48.18763, "lon": 3.304, "pos_m": 100, "motorway": false,
   "postcode": "89100", "city": "Sens", "address": "84 ROUTE DE MAILLOT",
   "prices": {"diesel": {"eur_l": 1.899, "updated": "2026-12-18T10:08:17"}},
   "ruptures": {"sp95": {"type": "permanent", "since": "2022-11-26T09:30:22"}},
   "opening_hours": "Mo-Su 06:00-22:00", "pay_at_pump_24_7": true, "services": ["atm", "toilets"]}]}
```

Rules of the file: a fuel absent from `prices` and `ruptures` is unknown (never 0, never an average); `pos_m` is the
grid step of the published coordinates; a station without coordinates, or with neither price nor rupture, is left
out (3 today). Codes are neutral (`diesel`, `e10`, `sp95`, `sp98`, `e85`, `lpg`) so that other countries can follow;
which fuels a vehicle accepts (E10 for most petrol cars since 2000, E85 only for flex-fuel or a kit) belongs to the
vehicle profile of the energy thread.

It fits DATA_CONTRACT as a pack kind `fuel-prices`, zone `FR`, with size and SHA-256 in the manifest like the other
packs. Hosting and refresh frequency (daily is enough for the median ages above) are the Application thread's
decision; nothing is published.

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
(« estimation, prix moyen national du 22/12 »).
