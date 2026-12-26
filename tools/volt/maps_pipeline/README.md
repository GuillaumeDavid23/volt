# VoltNav map production (`voltmaps`)

Autonomous, containerised chain that builds VoltNav's own regional maps (`.mwm`) from OpenStreetMap
with the Organic Maps generator, validates them and publishes them while keeping the last good
release. It runs from cron or a systemd timer, without a Claude session. **Nothing is deployed by
this directory**: installing it on a machine is a separate decision (see "Installation").

Measures, scenarios and costs: `docs/volt/reviews/MAPS_PILOT_FRANCE.md`.

## What it does

| Step | Command | Resumable | Notes |
|---|---|---|---|
| Plan zones | `voltmaps plan` | — | Splits the regions (`regions_france.txt`) into compact zones whose weight fits the memory budget (`zone_max_weight`). Weight = size of the region in the last release, else bbox area. |
| Fetch OSM | `voltmaps fetch` | yes | First time: Geofabrik France `.osm.pbf` + md5 check, converted to `.o5m`. Afterwards: `osmupdate` applies the daily regional diffs (`osmupdate_base_url`), a few minutes instead of a 6 GB download. Falls back to a full download if diffs fail. |
| Generate | `voltmaps generate [--zone 2,3 \| --regions A,B]` | yes | Per zone: `osmconvert -b=<bbox + 0.25°> --complete-ways --complete-multipolygons` (reused while the source and the bbox are unchanged), then `maps_generator` for the zone's regions only. An interrupted zone restarts with `--continue` from the last finished stage of each region (status files of `maps_generator`). Finished zones are skipped. |
| Validate | `voltmaps validate --version YYMMDD` | — | Required sections present and non-empty (`altitudes`, `cross_mwm`, `routing`, `addr`, …), `cross_mwm` not suspiciously small (sign of an extract cut at the border), size within ±15 % of the last release, `countries.json` present, routing smoke bench (Auxi-le-Château routes + mountain + rural) ≥ 95 % found. |
| Publish | `voltmaps publish --version YYMMDD` | yes | Refused unless validation passed. Copies to `releases/<version>.partial`, writes `manifest.json` (size + sha256 per file) signed with Ed25519 (`signing_key`, refused unsigned for a remote), then either switches the local `current` symlink atomically or uploads with `rsync --partial --delay-updates` and asks the VPS to activate (`vps/voltmaps_vps.py`: re-checks signature, sizes and hashes, switches `current` and `data_version.json` atomically, rolls back on failure). Optional `archive_target` (NAS). A failed run never touches `current`. |
| All | `voltmaps run` | yes | fetch → generate → validate → publish; one lock per work dir, so an overlapping run exits. The version is pinned in `state/run_version`: a resumed run continues the same version without fetching again. |
| Due? | `voltmaps due` | — | Exit 0 when this month is not published yet (or a run is pending): the daily scheduler check runs `run` only then, so a PC that was off catches up. |
| Rollback | `voltmaps rollback` | — | Previous valid release becomes `current` (local or on the VPS). |
| Resources | `voltmaps resources` | — | CPUs and memory the chain will use: `VOLTMAPS_CPUS` / `VOLTMAPS_MEM_GB`, capped by the host and the container's cgroup. |
| Status | `voltmaps status` | — | `state/status.json` (state, version, zone, regions, workers, problems) and `state/events.jsonl` (one line per step with seconds and peak RSS) for the dashboard. |

Resource control:

- `VOLTMAPS_CPUS` and `VOLTMAPS_MEM_GB` (compose `.env`) set the container limits and the chain's
  budget; the chain also reads the cgroup (v1 or v2), so it never plans more than the container
  gets. Regions in parallel = `min(cpus, memory / memory_per_region_gb)`, leftover CPUs go to the
  per-region leaps threads (`VOLT_LEAPS_THREADS`).
- Every heavy process runs under `nice -n 15` and `ionice -c 3` (idle I/O class).

## Generator changes made for this chain

- `generator/search_index_builder.cpp`: address → street matching is ×14 faster with identical
  output (`addr`, `ft2place`, `sdx` byte-identical on the Somme).
- `generator/routing_index_generator.cpp`: the cross-mwm "leaps" (one Dijkstra wave per border
  entry, the dominant cost of a region) can run on several threads, each with its own graph:
  `VOLT_LEAPS_THREADS=N`. Unset or 1 keeps the upstream single-thread code path. Weights are stored
  in an ordered map, so the result does not depend on the thread count (checked byte by byte, see the
  report).
- `libs/routing/maxspeeds_serialization.hpp`: upstream bug fix. A conditional speed whose time the
  routing serializer refuses (`Mo-Fr 19:00-07:00,Sa,Su` in Ille-et-Vilaine) corrupted the `maxspeeds`
  section, and the routing stage then crashed with `Reader::SizeException`. Such a conditional speed
  is now dropped instead.
- `generator/coastlines_generator.cpp` (pilot only): `VOLT_COAST_RECT` limits the coastline cells
  to an area, and progress is logged. The full planet coastline did not finish in 2 h on 4 cores.

## Inputs that are prepared once

| Input | Where | Refresh |
|---|---|---|
| Coastline `latest_coasts.geom/.rawgeom` | `coasts_dir` | Yearly. Built from the planet coastline (`natural=coastline` ways + their nodes, ≈ 0.6 GB pbf) with `generator_tool --make_coasts`. |
| Altitude tiles `N49E002.SRTMGL1.hgt.zip` | `srtm_dir` | Once. IGN BD ALTI 25 m over France (Licence Ouverte 2.0), Copernicus GLO-30 elsewhere; scripts in the report's annex. 165 tiles on a fresh run (the pilot had 148: the lon -6 and 10 edge columns were added later; they only cover borders and sea), about 1 GB. |
| `regions_france.txt` | here | When the region list changes (89 regions of metropolitan France; regions added after a plan get new zones). |
| `zones.json` | here, built by `zones_table.py` from OSM département polygons ∩ region borders | When regions or départements change. Copied into each release and served at `/zones.json`. |

## Installation (procedure, not executed)

Step by step, in French, for Windows 11 + WSL2 and for the VPS: `docs/volt/MAPS_PIPELINE_INSTALL.md`.

- `schedule/`: daily check (`voltmaps-daily-check.sh`), systemd `voltmaps.service`/`.timer`
  (`Persistent=true`) and the Windows Task Scheduler task `VoltMaps-Daily.xml` (daily 02:30 and
  15 min after logon, "run as soon as possible after a missed start").
- `vps/`: `voltmaps_vps.py` (activate / rollback / verify / list / prune), `voltmaps-ssh-gate`
  (forced command: `rrsync` into the publish dir and those commands only), `voltnav-data.Caddyfile`
  (static files, immutable cache for versioned maps), `irve_daily.py` (daily signed charging
  station packs, independent of the maps).
- `assets/`: altitude tiles (IGN BD ALTI + Copernicus) and coastline, prepared once.

The app reads a VoltNav server when built with `-Pvolt.mapsBaseUrl=https://…/` (CMake
`VOLT_MAPS_BASE_URL`): maps from there, and `data_version.json` checked at startup.

## Tests

`cd tools/volt/maps_pipeline && python3 -m unittest voltmaps_test.py vps/voltmaps_vps_test.py vps/irve_daily_test.py` (voltmaps 13, VPS side 6
with real Ed25519 keys, IRVE 1).

Bench files: `bench_routes_108.tsv` (108 routes incl. the 8 Auxi-le-Château routes) and
`bench_addresses_387.tsv` (addresses sampled from OpenStreetMap, © OpenStreetMap contributors,
ODbL), used with `volt_routing_bench` / `volt_search_bench`. `border_routes.py` writes routes that
cross every border between two regions (two per border), to check the connections between maps,
especially between zones generated separately. `energy_vs_obd.py` compares the predicted energy of
two map sets with OBD2-measured trips.
