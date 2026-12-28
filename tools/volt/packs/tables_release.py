#!/usr/bin/env python3
"""Builds a release of VoltNav's national tables (docs/volt/REMOTE_UPDATES.md), ready to be signed and published.

Usage: tables_release.py --out DIR [--previous manifest.json]

Reads tools/volt/packs/tables/release.json (what to publish, for which share of the phones), tools/volt/packs/tables/settings.json
and the tables of android/app/src/main/assets/volt. Writes DIR/manifest.json and DIR/tables/<file>, the layout that
`publish.sh packs XV DIR` signs, sends and activates from the PC. Never touches a key nor the network.
--previous is the manifest in service: a release that is not newer, or that changes a file under the same version, is
refused. The app's own parsers then read the result: PublishedTablesTest (VOLT_TABLES_RELEASE=DIR).
"""
import argparse
import gzip
import hashlib
import json
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
COUNTRY = "XV"  # ISO 3166 private use: TableManifest.COUNTRY
BASE_URL = f"https://volt.hexoria.fr/packs/{COUNTRY}/"
ASSETS = "android/app/src/main/assets/volt"
SOURCE = "tools/volt/packs/tables"
MAX_BYTES = 16 * 1024 * 1024  # TableManifest.MAX_BYTES
ISSUED = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")
VERSION = re.compile(r"^\d{4}-\d{2}-\d{2}(\.\d)?$")
DATE = re.compile(r'(?:"generated":\s*"|Généré le )(\d{4}-\d{2}-\d{2})')

# id: (file, format_schema, licence, attribution). The ids and formats are those of DataTable.kt.
TABLES = {
    "vehicles": ("vehicle_catalog.json", 1, "CDLA-Permissive-2.0 AND etalab-2.0 AND MIT", "OpenEV Data, ADEME"),
    "chargers": ("irve_stations.pack", 1, "etalab-2.0", "Base nationale des IRVE (data.gouv.fr)"),
    "charge-tariffs": ("charge_tariffs.tsv.gz", 1, "etalab-2.0", "QualiCharge (DGEC)"),
    "charge-points": ("charge_points.tsv.gz", 1, "etalab-2.0", "QualiCharge (DGEC)"),
    "charger-food": ("charger_food.tsv.gz", 1, "odbl-1.0",
                     "© Overture Maps Foundation, INSEE (base Sirene), contributeurs OpenStreetMap"),
    "tolls": ("toll_tariffs.json", 2, "etalab-2.0 AND odc-by-1.0 AND odbl-1.0",
              "Prix : Sanef et SAPN, ASF, Escota et Cofiroute (tarifs publics 2026, source et date dans le fichier), "
              "APRR et AREA (data.gouv.fr), Journal officiel. Gares : data.gouv.fr, contributeurs OpenStreetMap"),
    "settings": (None, 1, "Apache-2.0", "VoltNav"),
}


class Refused(Exception):
    pass


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def content_of(repo, table):
    """The file as the phone keeps it. The station pack is its own gzip format and stays as it is."""
    name = TABLES[table][0]
    path = repo / SOURCE / "settings.json" if name is None else repo / ASSETS / name
    data = path.read_bytes()
    return gzip.decompress(data) if path.suffix == ".gz" else data


def date_of(table, content):
    if table == "chargers":  # IrvePack.sourceDate
        found = re.search(rb"Source last modified: (\d{4}-\d{2}-\d{2})", gzip.decompress(content)[:1024])
        found = found and found.group(1).decode()
    else:
        found = DATE.search(content[:512].decode("utf-8", "replace"))
        found = found and found.group(1)
    if not found:
        raise Refused(f"{table}: no date near the start of the file")
    return found


def entry(repo, table, release, out):
    content = content_of(repo, table)
    version = release.get("versions", {}).get(table) or date_of(table, content)
    if not VERSION.match(version):
        raise Refused(f"{table}: bad version {version}")
    compressed = table != "chargers"
    # mtime=0: the same content always gives the same file.
    data = gzip.compress(content, 9, mtime=0) if compressed else content
    if max(len(data), len(content)) > MAX_BYTES:
        raise Refused(f"{table}: larger than {MAX_BYTES} bytes")
    _, schema, licence, attribution = TABLES[table]
    # A published name is never written again, whatever the version says: the content is in it.
    name = f"tables/{table}-{version}-{sha256(content)[:8]}{'.gz' if compressed else '.pack'}"
    (out / name).write_bytes(data)
    e = {
        "id": f"tables/{table}", "kind": "tables", "format_schema": schema, "version": version, "url": BASE_URL + name,
        "compression": "gzip" if compressed else "none", "size": len(data), "sha256": sha256(data),
        "installed_size": len(content), "installed_sha256": sha256(content),
        "license": licence, "attribution": attribution,
    }
    for key in ("min_app", "replaces"):
        if table in release.get(key, {}):
            e[key] = release[key][table]
    return e


def compare(manifest, previous):
    """What the phones would ignore, or could not tell from what they have."""
    if manifest["issued_at"] <= previous["issued_at"]:
        raise Refused(f"issued_at {manifest['issued_at']} is not after {previous['issued_at']}, in service")
    before = {f["id"]: f for f in previous["files"]}
    for f in manifest["files"]:
        old = before.get(f["id"])
        if old and old["version"] == f["version"] and old["installed_sha256"] != f["installed_sha256"]:
            raise Refused(f"{f['id']}: another file is published as {f['version']}, name it {f['version'][:10]}.N")


def build(repo, out, previous=None):
    release = json.loads((repo / SOURCE / "release.json").read_text(encoding="utf-8"))
    unknown = set(release) - {"issued_at", "rollout", "tables", "versions", "min_app", "replaces"}
    tables = release["tables"]
    unknown |= {t for t in tables if t not in TABLES}
    unknown |= {t for k in ("versions", "min_app", "replaces") for t in release.get(k, {}) if t not in tables}
    if unknown or len(set(tables)) != len(tables):
        raise Refused(f"release.json: unknown or repeated {sorted(unknown) or tables}")
    if not ISSUED.match(release["issued_at"]):
        raise Refused(f"bad issued_at {release['issued_at']}")
    rollout = release["rollout"]
    if not isinstance(rollout, int) or isinstance(rollout, bool) or not 0 <= rollout <= 100:
        raise Refused(f"bad rollout {rollout}")
    (out / "tables").mkdir(parents=True)
    manifest = {
        "schema": 2, "country": COUNTRY, "issued_at": release["issued_at"], "rollout": rollout,
        "files": [entry(repo, t, release, out) for t in tables],
    }
    if previous:
        compare(manifest, previous)
    text = json.dumps(manifest, ensure_ascii=False, indent=1) + "\n"
    (out / "manifest.json").write_text(text, encoding="utf-8")
    return manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--previous", type=Path)
    args = parser.parse_args()
    if args.out.exists() and any(args.out.iterdir()):
        sys.exit(f"{args.out} is not empty")
    previous = json.loads(args.previous.read_text(encoding="utf-8")) if args.previous else None
    try:
        manifest = build(REPO, args.out, previous)
    except (Refused, KeyError, OSError, ValueError) as e:
        sys.exit(f"refused: {e!r}")
    print(f"Release of {manifest['issued_at']}, for {manifest['rollout']} % of the phones")
    for f in manifest["files"]:
        print(f"  {f['id']:24} {f['version']:12} {f['size'] / 1024:8.0f} KB")


if __name__ == "__main__":
    main()
