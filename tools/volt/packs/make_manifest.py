#!/usr/bin/env python3
"""Writes the data pack manifest (docs/volt/DATA_PACKS.md) for compressed packs (*.sqlite.gz).

Usage: make_manifest.py --base-url https://volt.hexoria.fr/packs/ --out manifest.json pack.sqlite.gz [...]
Reads kind, region, schema, source_date and generated from the meta table of each decompressed pack.
"""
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
        meta = {k: json.loads(v) for k, v in db.execute("SELECT key, value FROM meta")}
        db.close()
    return meta


def entry(path, base_url):
    meta = meta_of(path)
    kind = meta.get("kind", "places")
    source_date = meta.get("source_date") or str(meta.get("generated", ""))[:10]
    if not source_date:
        sys.exit(f"{path}: no source_date nor generated in meta")
    sha, size = sha256_of(path)
    installed_sha, installed_size = sha256_of(path, gzip.open)
    return {
        "kind": kind, "region": meta["region"], "schema": int(meta["schema"]),
        "source_date": source_date, "generated": meta.get("generated", ""),
        "url": base_url.rstrip("/") + "/" + os.path.basename(path),
        "size": size, "sha256": sha, "installed_size": installed_size, "installed_sha256": installed_sha,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("packs", nargs="+")
    a = ap.parse_args()
    if not a.base_url.startswith("https://"):
        sys.exit("base url must be https")
    manifest = {
        "schema": 1,
        "issued_at": datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat(),
        "packs": [entry(p, a.base_url) for p in a.packs],
    }
    tmp = a.out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=1)
    os.replace(tmp, a.out)
    print(json.dumps(manifest, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
