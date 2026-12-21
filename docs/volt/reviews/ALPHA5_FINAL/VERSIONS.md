# Versions, commits et données

## Branche et base

| | |
|---|---|
| Branche | `claude/project-thread-gm7j0x` (PR 69, brouillon) ; rien dans `main` |
| Base | Alpha 4.5.3 `f13b164d` (APK de référence actuelle : `VoltNav-ALPHA453-f13b164d-arm64.apk`, versionCode 30508868) |
| APK Alpha 5 | **pas encore construite** (après la génération des cartes : [DEMAIN.md](DEMAIN.md)) ; nom prévu `VoltNav-ALPHA5-<commit>-arm64.apk`, versionCode calculé au build (`release_guard.py code`) |
| Signature | clé debug publique héritée (inchangée) ; bascule vers K1 = décision de Guillaume |

## Données embarquées ou livrées avec l'Alpha 5

| Données | Version | Où | Licence |
|---|---|---|---|
| Cartes | 261110 dans l'APK actuelle ; 261220 en génération | téléchargées | ODbL (OpenStreetMap) |
| Index national des communes | 2026-12-20 | **dans l'APK** (`assets/volt/places-index-FR.sqlite.gz`, 4,5 Mo) | Etalab 2.0 (IGN, La Poste) + Apache 2.0 |
| Adresses BAN Somme + Pas-de-Calais | lot BAN du 18/12, 966 328 adresses | `/mnt/project-files/alpha5/packs/` (import) | Etalab 2.0 |
| Lieux Places (cœur + couche OSM) | **q3g** du 21/12 (validée par Guillaume ; mêmes identifiants et pertinence que q3f, alias OSM déplacés dans la couche ODbL) ; q3f gelée = retour arrière | `/mnt/project-files/places/2026-12-21-q3g/alpha/` + `registre/` (SHA-256 : `alpha/SHA256SUMS.txt`) | Overture (CDLA/Apache/CC0), SIRENE (Etalab), couche OSM ODbL, La Poste ODbL |
| Bornes IRVE | paquet du 18/12 | dans l'APK | Etalab 2.0 |

## Commits de l'Alpha 5 (du plus récent au plus ancien)

69 commits depuis la 4.5.3 `f13b164d` avant la mise à jour de ce dossier du 20/12 au soir. Liste : `git log f13b164d..HEAD`.

Contre-expertise du 20/12 au soir ([CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md)) :

- `531a4fe1` [search] Départements are not communes; town reading needs a real name match
- `c90aca9e` [search] Near Montreuil-sur-Mer, "carrefour montreuil" is not Montreuil (93)
- `1dde54be` [tools] Final validation corpus of the unified search (seed 20261221)
- `8645255f` [android] Import several packs at once; national index without Places
- `fbbd4e98` [drape] Describe the refused camera animation in the guard warning
- `511bfc56` [search] Instant first results, typed communes, "what + commune" queries
- `d4634e6c` [search] Bench: progressive batches, load times, category judged as Places
- `e76eb9ea` [routing] Keep maxspeeds readable when a conditional time can't be saved (repris de la PR 70)
- `f98ec97e` [platform] Optional VoltNav map server and data_version check (repris de la PR 70)

Avant :

- `e9590a88` [docs] Alpha 5 benches: typing on 3 departments with the national index
- `6175a86f` [docs] Alpha 5 final dossier and six-level status of the three workstreams
- `56e0be3a` [tools] Alpha 5 scripts: planner replay before/after and APK build
- `f87557b0` [android] Plus menu: two columns from 400 dp, captures show the real items
- `2537ec38` [android] Offline search page: say that hours come from the OSM layer
- `c0d14e08` [android] Search screen: the missing-map bar no longer breaks inflation
- `3ff869f2` [search] A commune typed whole comes first; BK and McDo name the brands
- `1f10c620` [android] Android Auto: Stop asks before ending the guidance
- `220da194` [search] Rank short queries without rebuilding the same typo automata
- `afccf496` [android] Ship the national index, update it apart, offer a town's missing map
- `b421bf37` [search] National light index selects the maps to search
- `f6f28586` [android] Instant search: list first, local narrowing, no 1-letter search
- `322e0c59` [search] Search the OSM layer, its opening hours, generic category queries
- `9bb66a62` [android] Keep the search list position, long press to add a stop
- `b9ee5cfe` [search] Favour the town typed, show the place category
- `1ab6f82d` [ev] places-osm companion packs in the manifest and the plan
- `5389efa6` [search] Read Places schema 2 packs and fix the map/pack merge
- `70b75a04` [ev] Planner D1: measured access replaces the far side guess
- `a6d520ca` [map] Charging station access requests on a router of their own
- `a3878e9f` [routing] Add volt::ComputeAccess: real access to a charging station from the route
- `7f238cd4` [android] Stop button asks the three guidance choices, clearer route search
- `341c7a70` [docs] Status: planner fixes developed and tested, final validation list
- `93cd59b2` [search] Town after the comma, house number suffix in the address merge
- `455200bb` [docs] Split the energy error of the 20/12 trips by cause
- `ca4239b1` [ev] D5: keep a last top-up further than 5 km from arrival
- `fc12b449` [ev] D3: raise only the margin that fell short, under a ceiling
- `a631033c` [ev] D1: suspect chargers across a fast road and plan around them
- `49ee7ed8` [ev] D7: plan again on the route built before raising the margins
- `6997a51d` [ev] D4: leave out a charger the route cannot reach and plan again
- `5743cd60` [docs] Global board: catalog, data key, VPS approval and Maps tooling
- `915ffc60` [docs] Data key kept under DPAPI, publication chain of the Maps tools
- `c6f1ff52` [docs] VPS survey, sizing and deployment plan for maps and packs
- `704413e4` [android] Check the data catalog and manifests against the data key
- `fcaeaf3b` [android] Idle home bar: where to, menu, vehicle and set places only
- `cc8c3608` [android] Date of each offline data type in Cartes et affichage
- `797bbdf1` [android] Telemetry screen: short text, details on demand, server under Avancé
- `b9025b10` [android] Settings hub in six entries
- `eab8fd1e` [android] Drop online results a local engine already shows
- `7283b882` [tools] Catalog writer and a local catalog for the emulator campaign
- `d00b4add` [android] One download manager for the data packs of the map regions
- `3a2b3822` [ev] Catalog and country pack manifests of the common data contract
- `730fda94` [docs] Global tracking board of the Application, Maps and Places work
- `74a116e0` [docs] Common offline data contract for maps, addresses, places, chargers
- `22134a1b` [android] Quick menu in two compact columns with Settings across
- `05d40e14` [android] Say what the server acknowledged for crash reports
- `60624f87` [android] Show a battery level with the time of its source reading
- `8c067461` [android] Optional online search complement, off by default
- `ec14432f` [ev] Data pack manifest, update plan and resumable installer
- `7261e538` [search] Merge only the address asked for and lift the map's own copy
- `a14d29cf` [android] Load the address packs with the Places packs
- `2dc24a9f` [search] Address packs in the native search
- `81dbd44c` [tools] BAN address packs for search, with a reference search and bench
- `a23370d1` [android] Stop planning the variants of a replaced route request
- `4c36e1cf` [android] Time each route request: route, EV plan, variants
- `c4a0d308` [docs] Native crash of 20/12: symbolized trace, cause and guard
- `e35d24b4` [ev] App exit telemetry names its crash report and the trace state
- `882af5cf` [drape] Drop a camera screen that ScaleInto cannot bring back
- `b25e01e4` [docs] Field report of the 20/12 trips and the native crash
- `7b328b73` [ev] Trip telemetry: levels, parked short of the destination, crash link
- `be215f36` [docs] 4.5.3 candidate f13b164d with the heating choice
