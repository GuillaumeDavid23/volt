#!/usr/bin/env python3
"""Writes the pack manifest of one country (docs/volt/DATA_CONTRACT.md §3) for compressed packs (*.sqlite.gz).

Usage: make_manifest.py --country FR --zones zones.json --base-url https://volt.hexoria.fr/packs/FR/ \
         --out manifest.json pack.sqlite.gz [...]
Reads kind, zones (or region), schema, source_date, generated, license and attribution from the meta table of each
decompressed pack. zones.json (made by the Maps work) gives the map regions of each ISO zone:
{"zones": {"FR-80": {"name": "Somme", "mwm": ["France_Picardy_Somme"]}, ...}}.
"""
import re
import argparse
import datetime
import gzip
import hashlib
import json
import os
import sqlite3
import sys
import tempfile


def sha256_of(path, opener=open):
    h = hashlib.sha256()
    size = 0
    with opener(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
            size += len(chunk)
    return h.hexdigest(), size


def meta_of(gz_path):
    with tempfile.NamedTemporaryFile(suffix=".sqlite") as tmp:
        with gzip.open(gz_path, "rb") as src:
            for chunk in iter(lambda: src.read(1 << 20), b""):
                tmp.write(chunk)
        tmp.flush()
        db = sqlite3.connect(f"file:{tmp.name}?mode=ro", uri=True)
        meta = {k: json_or_text(v) for k, v in db.execute("SELECT key, value FROM meta")}
        db.close()
    return meta


def json_or_text(value):
    """Places packs store JSON values in meta, the national index and address packs plain text."""
    try:
        return json.loads(value)
    except (TypeError, ValueError):
        return value


DEFAULT_LICENSES = {
    "addresses": ("etalab-2.0", "Base Adresse Nationale (IGN, DGFiP, collectivités)"),
    "chargers": ("etalab-2.0", "Base nationale des IRVE (data.gouv.fr)"),
    "places-osm": ("odbl-1.0", "© les contributeurs d'OpenStreetMap"),
    # National index (communes, postcodes, brands): its attribution comes from its meta.
    "places-index": ("etalab-2.0 AND apache-2.0", None),
}
# A companion file is useless without its core pack: installed and removed with it.
REQUIRES = {"places-osm": "places"}
ZONE = re.compile(r"^[A-Z]{2}(-[A-Z0-9]{1,3})?$")


def zones_of(meta, path):
    """ISO zones of a pack: meta "zones" (comma list), else its region; the Alpha 5 BAN pack says FR-80-62."""
    raw = meta.get("zones") or meta.get("region") or meta["country"]
    if isinstance(raw, list):  # Places packs write a JSON list.
        raw = ",".join(raw)
    zones = raw.split(",") if "," in raw else raw.split("+")
    legacy = re.fullmatch(r"([A-Z]{2})((?:-[0-9]{2})+)", raw)
    if legacy and len(zones) == 1 and raw.count("-") > 1:
        zones = [legacy.group(1) + "-" + d for d in raw.split("-")[1:]]
    for z in zones:
        if not ZONE.match(z):
            sys.exit(f"{path}: zone {z} is not an ISO 3166-2 code")
    return zones


def entry(path, base_url, mwm_of):
    meta = meta_of(path)
    kind = meta.get("kind", "places")
    source_date = meta.get("source_date") or str(meta.get("generated", ""))[:10]
    if not source_date:
        sys.exit(f"{path}: no source_date nor generated in meta")
    zones = zones_of(meta, path)
    # A country-wide file (the national index, zone "FR") covers every map region of the country's zones.
    mwm = sorted({m for z in zones for k, ms in mwm_of.items() if k == z or k.startswith(z + "-") for m in ms})
    if not mwm:
        sys.exit(f"{path}: zones {zones} have no map region in the zones table")
    license_id, attribution = DEFAULT_LICENSES.get(kind, (None, None))
    # meta may hold a display name ("Licence Ouverte 2.0"): only a SPDX-like id replaces the default.
    # An SPDX expression of several ids is kept as is ("cdla-permissive-2.0 AND apache-2.0 AND etalab-2.0").
    if re.fullmatch(r"[a-z0-9.+-]+(?: (?:AND|OR) [a-z0-9.+-]+)*", str(meta.get("license", ""))):
        license_id = meta["license"]
    attribution = attribution or meta.get("attribution")
    if not license_id or not attribution:
        sys.exit(f"{path}: license and attribution must be in meta")
    sha, size = sha256_of(path)
    installed_sha, installed_size = sha256_of(path, gzip.open)
    out = {
        "id": kind + "/" + "+".join(zones), "kind": kind, "zones": zones, "mwm": mwm,
        "format": "sqlite", "format_schema": int(meta["schema"]),
        "version": meta.get("version", source_date), "source_date": source_date,
        "generated": meta.get("generated", ""),
        "url": base_url.rstrip("/") + "/" + kind + "/" + os.path.basename(path), "compression": "gzip",
        "size": size, "sha256": sha, "installed_size": installed_size, "installed_sha256": installed_sha,
        "license": license_id, "attribution": attribution,
    }
    if kind in REQUIRES:
        out["requires"] = [REQUIRES[kind] + "/" + "+".join(zones)]
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--country", required=True)
    ap.add_argument("--zones", required=True, help="zones.json: ISO zone to map regions")
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("packs", nargs="+")
    a = ap.parse_args()
    # http://10.0.2.2:<port>/ = the host seen from the Android emulator, for the local test campaign only.
    if not (a.base_url.startswith("https://") or a.base_url.startswith("http://10.0.2.2:")):
        sys.exit("base url must be https")
    with open(a.zones, encoding="utf-8") as f:
        zones = json.load(f)["zones"]
    # zones.json of the Maps work: {"zones": {"FR-80": {"mwm": [...], ...}}}; a list of {"id", "mwm"} also works.
    mwm_of = {k: v["mwm"] for k, v in zones.items()} if isinstance(zones, dict) else {z["id"]: z["mwm"] for z in zones}
    files = [entry(p, a.base_url, mwm_of) for p in a.packs]
    ids = [f["id"] for f in files]
    if len(ids) != len(set(ids)):
        sys.exit("two packs with the same id")
    manifest = {
        "schema": 2, "country": a.country,
        "issued_at": datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat(),
        "files": files,
    }
    tmp = a.out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=1)
    os.replace(tmp, a.out)
    print(json.dumps(manifest, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
