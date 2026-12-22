# Traffic relay (Bison Futé Action B, Action C and the open DIR feed)

`traffic_relay.py` reads the DATEX II v2 feeds described in `docs/volt/traffic/BISON_FUTE_INVENTORY.md` and publishes
one national file the apps read the same way on Android and iOS. Standard library only.

## What the app downloads
- `traffic-FR.json` (index, ETag): `format` = `volt-traffic-1`, `file`, `size`, `sha256`, `produced_s`,
  `valid_until_s` (produced + 20 min), `events`, `sources` (`id`, `ok`, `last_success_s`, `records`, `error`),
  `attribution`.
- `traffic-FR-<produced_s>.tsv.gz`, immutable: line 1 `#volt-traffic-1<TAB>produced_s=…`, line 2 the column names,
  then one event per line: `id version source producer category kind closed certainty status start_s end_s
  severity road direction lanes_restricted points observed_s location`. `points` = `lat,lon|lat,lon…` (5 decimals);
  `status` = active / planned / suspended; `certainty` = certain / probable / risk / unknown; `category` = lanes,
  works, queue, accident, obstruction, weather, conditions, winter, speed, diversion, network, message, service,
  other; `closed` = 1 for a confirmed road or carriageway closure.
- The app asks for the index at most once every 5 minutes while driving (`If-None-Match`), the file only when its
  hash changes. It sends no position, destination or identifier. Without a fresh file it keeps navigating offline
  and shows the last events as stale after `valid_until_s`.

## Rules kept by the relay
- No archive: state lives in memory; only the last 3 files, an hour at most, stay on disk. Ended events are never
  published; events missing from a feed's 5-minute snapshot are dropped.
- `internalNote` comments are never published; only the `locationDescriptor` comment is kept.
- One record per DATEX id: the highest version wins, then the restricted feed over the open one.
- A failing feed keeps its events only while they are valid (20 min), then they go; the other feeds carry on.
- Polling: `index.txt` (7 bytes) every 60 s and the new increments, `content.xml` every 5 min with `If-None-Match`.
  Bandwidth about 56 MB a day for B and C uncompressed, less with gzip. To check against the access agreement.

## Run
    python3 traffic_relay_test.py                                   # unit tests, hand-written DATEX
    python3 traffic_relay.py once --open --out /tmp/traffic          # open feed only, no credentials
    python3 traffic_relay.py check --out /tmp/traffic                # 0 OK, 1 warning, 2 failure

Server (only with Guillaume's agreement, which also covers putting the credentials there): `compose.yaml`, with
`TRAFFIC_OUT` = the folder served under `/traffic/` by the data container and `BISON_FUTE_CREDENTIALS` = the
credentials file. Add `traffic_relay.py check` to `vps/check_endpoints.sh`.
