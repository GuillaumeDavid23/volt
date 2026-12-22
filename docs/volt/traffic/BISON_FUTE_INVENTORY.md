# Bison Futé restricted feeds Action B and Action C: what they really contain (22/12/2026)

Read-only survey from Guillaume's PC, 18:20-18:40 UTC. Credentials stayed DPAPI-encrypted and reached curl through a
pipe only. One copy of each file type was read for its structure, then deleted (the licence forbids keeping events
beyond their life). No event content is reproduced here.

## Access and layout
- `…/publications-restreintes/grt/ACTION-B/` and `…/ACTION-C/`: HTTP 200, same login. Flat folders.
- `content.xml`: full snapshot (`updateMethod snapshot`), rebuilt every 5 min; `feedType` carries the last increment
  it includes. B 2.5-2.6 MB, C 1.1-1.2 MB.
- `<n>.xml`: one situation per file (`allElementUpdate`), continuous numbering, ~24 h sliding window. B ~2 300 a day
  (~19 MB), C ~6 400 a day (~37 MB).
- `index.txt` (7 bytes): number of the next increment; that file is 404 until published.
- `ETag` and `Last-Modified` on `content.xml` and `index.txt`; `If-None-Match` gives 304; gzip on request.
  No `Cache-Control`. The allowed polling rate is not in the headers: it comes from the access agreement.

## Content
- SOAP 1.2 envelope, DATEX II v2 (`http://datex2.eu/schema/2/2_0`), one `SituationPublication`.
- **No speeds, no travel times, no flows**: no Measured/Elaborated data, no measurement site table. Traffic is only
  known through `AbnormalTraffic` events (queuing, slow traffic).
- Snapshot: B 258 situations / 455 records, C 161 / 223.
- B = network management: works (163), lane/road management incl. `roadClosed`, `laneClosures`, weight limits (98),
  queues (44), speed limits (40), diversions (27), accidents (12).
- C = incidents: obstructing vehicles (85), accidents (21), obstructions (22), weather (17), winter (10), animals (5).

## Location
Each record is located three ways at once: TPEG point or linear with WGS84 coordinates, ALERT-C (table 32 v11.0)
with direction, and road reference marker + distance. `roadNumber` mostly present. Graph matching can use the
coordinates directly; ALERT-C is only a cross-check.

## Validity
- `id` + `version` on every situation and record: deduplicate on ids, keep the highest version.
- `validityStatus` definedByValidityTimeSpec or suspended; `overallStartTime` always, `overallEndTime` often missing
  (B 267/455, C 28/223).
- `probabilityOfOccurrence` certain / probable / riskOf; creation, observation and version times always present.
- Severity, impact (`numberOfLanesRestricted`), source type. `internalNote` comments exist: never shown to drivers.

## Open points
- How an event's end is published (end time reached, new version, or removal from the snapshot) is not yet seen:
  until it is, the relay resynchronises on `content.xml` every 5 min and drops what disappeared.
- Planned events: `overallStartTime` in the future + `probable`; not counted yet.
- Traffic-aware routing can only use events (queues, closures, restrictions), not measured speeds.
