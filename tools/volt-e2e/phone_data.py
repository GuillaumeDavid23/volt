#!/usr/bin/env python3
"""Maps and search packs already on the phone before the app is opened, for the trials that do not judge the download.

phone_data.py key <apk> <map>...         name of the cache: other maps, packs or versions in service, another name
phone_data.py fetch <dir> <apk> <map>... keeps what is whole in dir, downloads the rest, checks all
phone_data.py push <dir>                 on the emulator, as root, the app installed and not opened yet

The maps are those of the list inside the APK, checked against its hashes. The packs are those of the catalog in service,
checked against its manifests. Nothing unchecked reaches the phone.
"""

import base64
import gzip
import hashlib
import json
import os
import shlex
import subprocess
import sys
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

SERVER = "https://volt.hexoria.fr/"
TRIES = 3


class Damaged(Exception):
    pass


def get(url):
    with urllib.request.urlopen(url, timeout=60) as answer:
        return answer.read()


def leaves(node):
    if "g" not in node:
        yield node
    for child in node.get("g", []):
        yield from leaves(child)


def listed_maps(countries, names):
    """What to fetch for [names], from the countries.json of the app."""
    known = {n["id"]: n for n in leaves(countries)}
    missing = [n for n in names if n not in known]
    if missing:
        raise SystemExit(f"Not in the map list of the app: {', '.join(missing)}")
    version = countries["v"]
    return [{"file": f"maps/{version}/{n}.mwm", "size": known[n]["s"], "hash": known[n]["h"],
             "url": f"{SERVER}maps/{version}/{urllib.parse.quote(n)}.mwm"} for n in names]


def listed_packs(catalog, names, read=get):
    """The search packs in service that go with the maps [names]."""
    packs = []
    for country in catalog["packs"]:
        raw = read(country["url"])
        if hashlib.sha256(raw).hexdigest() != country["sha256"]:
            raise Damaged(f"{country['url']} is not the manifest of the catalog")
        packs += [{"file": f"places/{e['id'].replace('/', '-')}.sqlite", "size": e["installed_size"],
                   "sha256": e["installed_sha256"], "url": e["url"]}
                  for e in json.loads(raw)["files"] if set(e["mwm"]) & set(names)]
    return packs


def wanted(apk, names):
    with zipfile.ZipFile(apk) as z:
        countries = json.loads(z.read("assets/countries.json"))
    return listed_maps(countries, names) + listed_packs(json.loads(get(SERVER + "catalog.json")), names)


def key(files):
    said = json.dumps([[f["file"], f.get("hash") or f["sha256"]] for f in sorted(files, key=lambda f: f["file"])])
    return "volt-phone-data-" + hashlib.sha256(said.encode()).hexdigest()[:20]


def map_hash(path):
    """As coding::Blake3::CalculateMwmBase64, which the app checks its downloads with."""
    from blake3 import blake3  # tools/python/post_generation/requirements.txt; the tests go without it
    return base64.b64encode(blake3(path.read_bytes()).digest()[:9]).decode()


def whole(path, entry):
    if not path.is_file() or path.stat().st_size != entry["size"]:
        return False
    if "sha256" in entry:
        return hashlib.sha256(path.read_bytes()).hexdigest() == entry["sha256"]
    return map_hash(path) == entry["hash"]


def fetch(root, files, read=get):
    """Returns (kept, downloaded). What is not wanted any more is removed: an older version never stays."""
    root = Path(root)
    names = {root / f["file"] for f in files}
    for old in [p for p in root.rglob("*") if p.is_file() and p not in names]:
        old.unlink()
    kept = done = 0
    for f in files:
        path = root / f["file"]
        if whole(path, f):
            kept += 1
            continue
        path.parent.mkdir(parents=True, exist_ok=True)
        for left in reversed(range(TRIES)):
            try:
                raw = read(f["url"])
                path.write_bytes(gzip.decompress(raw) if f["url"].endswith(".gz") else raw)
                if whole(path, f):
                    break
                raise Damaged(f"{f['url']} is not the file announced")
            except (OSError, EOFError, Damaged):
                path.unlink(missing_ok=True)
                if not left:
                    raise
        done += 1
    return kept, done


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True, text=True).stdout.replace("\r", "")


def push(root):
    package = os.environ.get("VOLT_PKG", "fr.hexoria.volt.debug")
    installed = adb("shell", "pm", "list", "packages", "-U", package).splitlines()
    uid = next(line.rsplit("uid:", 1)[1].strip() for line in installed if line.startswith(f"package:{package} "))
    inside, outside = f"/data/data/{package}", f"/sdcard/Android/data/{package}"
    for local in sorted(p for p in Path(root).rglob("*") if p.is_file()):
        part = local.relative_to(root)
        maps = part.parts[0] == "maps"
        folder = f"{outside}/files/{part.parts[1]}" if maps else f"{inside}/files/places"
        there = f"{folder}/{part.name}"
        adb("shell", "mkdir", "-p", shlex.quote(folder))
        adb("push", str(local), there)
        if adb("shell", "stat", "-c", "%s", shlex.quote(there)).strip() != str(local.stat().st_size):
            raise SystemExit(f"{part.name} did not reach the phone whole")
    # adb is root here: what it made belongs to the app, or the app cannot read it.
    adb("shell", "chown", "-R", f"{uid}:ext_data_rw", outside)
    adb("shell", "chown", "-R", f"{uid}:{uid}", f"{inside}/files")
    adb("shell", "restorecon", "-RDF", inside)


def main(args):
    if args[:1] == ["key"] and len(args) > 2:
        print(key(wanted(args[1], args[2:])))
    elif args[:1] == ["fetch"] and len(args) > 3:
        files = wanted(args[2], args[3:])
        kept, done = fetch(args[1], files)
        print(f"{len(files)} files whole, {kept} from the cache, {done} from {SERVER}")
    elif args[:1] == ["push"] and len(args) == 2:
        push(args[1])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
