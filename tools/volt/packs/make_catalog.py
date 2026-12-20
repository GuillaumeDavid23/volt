#!/usr/bin/env python3
"""Writes catalog.json (docs/volt/DATA_CONTRACT.md §3): the map release and the pack manifest of each country.

Usage: make_catalog.py --base-url https://volt.hexoria.fr/ --maps-manifest releases/current/manifest.json \
         --pack-manifest FR:France=packs/FR/manifest.json [...] --out catalog.json

--maps-manifest is the manifest.json written by voltmaps publish (version, osm_timestamp, sha256 of countries.json and
zones.json). Each --pack-manifest is COUNTRY:MWM_ROOT[,MWM_ROOT...]=PATH, PATH being served at
<base-url>packs/<COUNTRY>/manifest.json. The catalog is signed afterwards with the data key (openssl pkeyutl -sign
-rawin), as the maps manifest is; this script never touches a key.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import sys


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest(), os.path.getsize(path)


def maps_entry(path, base):
    with open(path, encoding="utf-8") as f:
        m = json.load(f)
    version = str(m["version"])
    if not re.fullmatch(r"\d{6}", version):
        sys.exit(f"{path}: map version {version} is not YYMMDD")
    files = m["files"]
    if "countries.json" not in files:
        sys.exit(f"{path}: no countries.json in the map release")
    source_date = str(m.get("osm_timestamp") or "")[:10]
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", source_date):
        sys.exit(f"{path}: osm_timestamp missing, the date shown to the user would be unknown")
    entry = {
        "version": int(version), "source_date": source_date,
        "countries": {"url": f"{base}maps/{version}/countries.json", "sha256": files["countries.json"]["sha256"]},
    }
    zones = files.get("zones.json")
    return entry, ({"url": f"{base}zones.json", "sha256": zones["sha256"]} if zones else None)


def pack_entry(spec, base):
    m = re.fullmatch(r"([A-Z]{2}):([^=]+)=(.+)", spec)
    if not m:
        sys.exit(f"bad --pack-manifest {spec}")
    country, roots, path = m.group(1), m.group(2).split(","), m.group(3)
    with open(path, encoding="utf-8") as f:
        man = json.load(f)
    if man.get("schema") != 2 or man.get("country") != country:
        sys.exit(f"{path}: not a schema 2 manifest of {country}")
    sha, size = sha256_of(path)
    return {"country": country, "mwm_roots": roots, "issued_at": man["issued_at"],
            "url": f"{base}packs/{country}/manifest.json", "sha256": sha, "size": size}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--maps-manifest")
    ap.add_argument("--pack-manifest", action="append", default=[])
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    # http://10.0.2.2:<port>/ = the host seen from the Android emulator, for the local test campaign only.
    if not (a.base_url.startswith("https://") or a.base_url.startswith("http://10.0.2.2:")):
        sys.exit("base url must be https")
    base = a.base_url.rstrip("/") + "/"
    catalog = {"schema": 2,
               "issued_at": datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()}
    if a.maps_manifest:
        catalog["maps"], zones = maps_entry(a.maps_manifest, base)
        if zones:
            catalog["zones"] = zones
    catalog["packs"] = [pack_entry(s, base) for s in a.pack_manifest]
    countries = [p["country"] for p in catalog["packs"]]
    if len(countries) != len(set(countries)):
        sys.exit("two manifests for one country")
    tmp = a.out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=1)
    os.replace(tmp, a.out)
    print(json.dumps(catalog, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
