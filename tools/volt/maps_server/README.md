# Public VoltNav map server (Alpha 6)

**In service since 27/12 for a closed list of paths**, with Guillaume's agreement: the maps, the catalogue, `/packs/FR/`
and, since 29/12, `/packs/XV/` ([REMOTE_UPDATES.md](../../../docs/volt/REMOTE_UPDATES.md)). `voltnav-data-open.inc` is the
Caddy rule that opens them; every other data path still asks for a tester account. The `nginx.conf` on the server is
narrower than the one here: it names `FR` and `XV` where this one takes any country. Keep both countries when
reinstalling either file. The full opening below is not done.

Guillaume's option A (22/12): maps and data packs downloadable without account, invitation or telemetry, for
Android and iOS alike (same C++ downloader, same `VOLT_MAPS_BASE_URL`). **Opening waits for the licence and
provenance validation of the distributed files** (Cartes thread).

| Need | How |
|---|---|
| Same layout as today | `nginx.conf` reproduces the URL rewrites of the private `voltnav-data` container |
| No fallback, no redirect | a region we do not host is 404 (the private container redirected 1 072 of them to the Organic Maps CDN); the server never redirects a file to another host name, even one of ours: iOS background downloads always follow redirects and the iPhone app then refuses the file |
| Resume | Range requests, 206 with `Content-Range`, stable `ETag` and `Last-Modified` (iOS background resume) |
| Integrity | unchanged: the app checks size + hash from the signed catalogue; files are immutable per version |
| Abuse, rate | per address: 30 req/s (burst 200), 8 connections, 1 MB/s per connection (~64 Mbit/s); over the limit = **429**, never a cut connection |
| Other sites protected | the shared Caddy only proxies (no plugin, reload only); the VPS link keeps most of its capacity |
| Bandwidth tracking | access lines hold time, status, bytes and a class (maps / packs / meta), **no address, path or user agent**; `bandwidth.py` sums them per day (`docker logs --since 1h voltnav-maps \| python3 bandwidth.py stats.json` hourly) |
| Logs bounded | `json-file` 10 MB x 3 |

Tested in a container (22/12, fake tree): 200 for meta/catalogue/packs, 206 with ETag/Last-Modified on a range,
404 for an unhosted region, `/state/`, hidden and unknown paths; 300 parallel ranges from one address →
215 × 206 and 85 × 429; `bandwidth.py` totals per day and class (unit test).

To put in service (with Guillaume's agreement only): `docker compose up -d` here with `CADDY_NETWORK` set,
then replace `import …/voltnav-data.inc` by `voltnav-maps-public.inc` in the volt.hexoria.fr block and reload
Caddy; `meta.json` must then list only `https://volt.hexoria.fr/` (no Organic Maps terrain server).
