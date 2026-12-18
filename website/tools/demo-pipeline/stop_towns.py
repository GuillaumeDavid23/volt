#!/usr/bin/env python3
"""Commune of every charging stop of the results: the commune whose territory holds the station's IRVE coordinates.

The embedded IRVE pack (irve_stations.pack, 10 columns) has no town column, and the operators' own
code_insee_commune is often missing or wrong (postal codes, neighbouring towns). So the commune is looked up from the
station's coordinates in the pack, with the official API of the French administrative boundaries
(geo.api.gouv.fr, Découpage administratif, COG): one point-in-polygon request per station, cached.
A station for which the API gives no single commune gets none: the site then shows no commune (never guessed).

Usage: python3 -I stop_towns.py <results.json> <irve_stations.pack> <cache.json> <out towns.json>
Output: {"<irveId>": {"town": "Ingré", "insee": "45169"}, …}; stations without a commune are left out.
"""
import gzip
import json
import os
import subprocess
import sys
import time

API = "https://geo.api.gouv.fr/communes?lat={lat}&lon={lon}&fields=nom,code&format=json"


def lookup(lat, lon):
    # curl rather than urllib: it follows the environment's proxy and CA settings the same way as the rest of run.sh.
    for attempt in range(12):
        p = subprocess.run(["curl", "-sS", "-f", "-m", "30", API.format(lat=lat, lon=lon)], capture_output=True, text=True)
        if p.returncode == 0:
            try:
                return json.loads(p.stdout)
            except ValueError:
                pass
        time.sleep(min(2 + attempt, 8))
    raise RuntimeError(f"geo.api.gouv.fr unreachable for {lat},{lon}")


def save(path, cache):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(cache, f, ensure_ascii=False, indent=0, sort_keys=True)


def main():
    results_path, pack_path, cache_path, out_path = sys.argv[1:5]
    pack = {}
    with gzip.open(pack_path, "rt", encoding="utf-8") as f:
        for line in f:
            if not line.startswith("#"):
                c = line.split("\t")
                pack[c[0]] = (c[1], c[2])
    ids = sorted({s["id"] for r in json.load(open(results_path))["results"] for s in r.get("stops") or []})
    cache = json.load(open(cache_path)) if os.path.exists(cache_path) else {}
    out = {}
    try:
        for sid in ids:
            lat, lon = pack[sid]
            key = f"{sid}@{lat},{lon}"
            if key not in cache:
                cache[key] = lookup(lat, lon)
                save(cache_path, cache)  # the API can be slow to reach: keep every answer
                time.sleep(0.1)
            hits = cache[key]
            if len(hits) == 1:
                out[sid] = {"town": hits[0]["nom"], "insee": hits[0]["code"]}
    finally:
        save(cache_path, cache)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1, sort_keys=True)
    print(f"stop towns: {len(out)}/{len(ids)} stations with a commune")


if __name__ == "__main__":
    main()
