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
| Validate | `voltmaps validate --version YYMMDD` | — | Required sections present and non-empty (`altitudes`, `cross_mwm`, `routing`, `addr`, …), `cross_mwm` not suspiciously small (sign of an extract cut at the border), size within ±15 % of the last release, `countries.json` present, routing smoke bench (Boufflers routes + mountain + rural) ≥ 95 % found. |
| Publish | `voltmaps publish --version YYMMDD` | yes | Refused unless validation passed. Copies to `releases/<version>.partial`, writes `manifest.json` (size + sha1 per file), renames, then switches the `current` symlink atomically. Keeps the last `keep_releases`. Local directory or `rsync` + `ssh` to the VPS. A failed run never touches `current`. |
| All | `voltmaps run` | yes | fetch → generate → validate → publish; one lock per work dir, so an overlapping cron run exits. |
| Status | `voltmaps status` | — | `state/status.json` (state, version, zone, regions, workers, problems) and `state/events.jsonl` (one line per step with seconds and peak RSS) for the dashboard. |

Resource control:

- `cpus`, `memory_gb`, `memory_per_region_gb` decide how many regions run at once
  (`min(cpus, memory / per-region)`), and the leftover CPUs go to the per-region leaps threads
  (`VOLT_LEAPS_THREADS`, see below).
- Every heavy process runs under `nice -n 15` and `ionice -c 3` (idle I/O class).
- `compose.yaml` adds hard container limits (`cpus`, `mem_limit`, no extra swap).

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
| Altitude tiles `N49E002.SRTMGL1.hgt.zip` | `srtm_dir` | Once. IGN BD ALTI 25 m over France (Licence Ouverte 2.0), Copernicus GLO-30 elsewhere; scripts in the report's annex. 148 tiles, 974 MB. |
| `regions_france.txt` | here | When the region list changes. |

## Installation (procedure, not executed)

On the machine that generates (PC with Docker Desktop/WSL2, or any Linux host):

```bash
git clone https://github.com/GuillaumeDavid23/volt && cd volt
git submodule update --init --depth 1
docker build -f tools/volt/maps_pipeline/Dockerfile -t voltmaps:$(git rev-parse --short HEAD) .
docker tag voltmaps:$(git rev-parse --short HEAD) voltmaps:latest
sudo mkdir -p /srv/voltmaps/{work,publish} && sudo chown 990 /srv/voltmaps/*
cp tools/volt/maps_pipeline/voltmaps.example.json /srv/voltmaps/work/voltmaps.json   # edit cpus/memory/publish
# copy coasts and altitude tiles into /srv/voltmaps/work/{coasts,srtm}
docker compose -f tools/volt/maps_pipeline/compose.yaml run --rm voltmaps plan
docker compose -f tools/volt/maps_pipeline/compose.yaml run --rm voltmaps run
```

Monthly run with a systemd timer (or the Windows Task Scheduler calling `wsl docker compose …`):

```ini
# /etc/systemd/system/voltmaps.service
[Service]
Type=oneshot
WorkingDirectory=/opt/volt
ExecStart=/usr/bin/docker compose -f tools/volt/maps_pipeline/compose.yaml run --rm voltmaps run
# /etc/systemd/system/voltmaps.timer
[Timer]
OnCalendar=*-*-01 01:00
Persistent=true
[Install]
WantedBy=timers.target
```

Publication to the VPS: a dedicated SSH key (`~/.ssh/voltmaps_publish`, mounted read-only) allowed
only for `rsync` into `/srv/voltmaps/publish` (forced command or `rrsync`), and
`"publish_remote": {"host": "voltmaps@vps", "dir": "/srv/voltmaps/publish", "bwlimit_kbps": 20000}`.
Caddy serves `/srv/voltmaps/publish/current` as static files; the app's `METASERVER_URL` and
`DEFAULT_URLS_JSON` in `private.h` would point there (app change not done).

## Tests

`python3 -m unittest tools/volt/maps_pipeline/voltmaps_test.py` (mwm section table parsing, zone
planning, validation rules, atomic publication and retention, status file, adaptive workers).

Bench files: `bench_routes_108.tsv` (108 routes incl. the 8 Boufflers routes) and
`bench_addresses_387.tsv` (addresses sampled from OpenStreetMap, © OpenStreetMap contributors,
ODbL), used with `volt_routing_bench` / `volt_search_bench`.
