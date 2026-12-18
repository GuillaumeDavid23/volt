#!/usr/bin/env python3
"""Daily charging-station packs, independent of the map releases (runs on the VPS, cron once a day).

Downloads the open IRVE data (Licence Ouverte 2.0), rebuilds the packs the app already reads, checks
them against yesterday's, signs a manifest and publishes them with the same verified, atomic switch as
the maps (voltmaps_vps.Server), under <root>/irve/:

  irve_stations.pack     tools/volt/irve_pack.py         consolidated IRVE file (transport.data.gouv.fr)
  charge_tariffs.tsv.gz  tools/volt/charge_tariffs.py    QualiCharge static + OCPI tariffs (data.gouv.fr)
  charge_points.tsv.gz   same script                     charge point -> station, to read live availability

Live availability is NOT packed: it changes every few minutes and the app reads QualiCharge's dynamic
file directly (a VPS cache can be added later without changing the app's parser).

The VPS signs with its own key (/etc/voltmaps/irve_ed25519.key): the map key never leaves the PC.

  irve_daily.py --root /srv/voltmaps/publish --tools /opt/volt/tools/volt [--version YYMMDD]
"""

import argparse
import datetime as dt
import gzip
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.dirname(HERE))
import voltmaps  # noqa: E402
import voltmaps_vps  # noqa: E402

# The consolidated IRVE file is the URL the app already uses. The two QualiCharge files are resources of
# the data.gouv.fr dataset "infrastructures-de-recharge-pour-vehicules-electriques-donnees-ouvertes";
# their stable URLs are set in --sources (JSON) at installation. Without them only the station pack is
# rebuilt and the tariff packs of the previous day are carried over.
SOURCES = {
    "irve.csv": "https://transport.data.gouv.fr/resources/84013/download",
}
# A pack losing more than this share of its rows since the last published one is held back: a broken
# upstream file must not empty the stations on every phone.
MAX_DROP = 0.10


def rows(path):
    opener = gzip.open if path.endswith((".gz", ".pack")) else open
    with opener(path, "rt", encoding="utf-8") as f:
        return sum(1 for line in f if line.strip() and not line.startswith("#"))


def download(urls, dest):
    for name, url in urls.items():
        rc = subprocess.call(["curl", "-sSfL", "--retry", "5", "--max-time", "900", "-o", os.path.join(dest, name), url])
        if rc != 0:
            return f"download {name} failed (curl {rc})"
    return None


def build(tools, src, out, previous_dir=None):
    py = [sys.executable, "-I"]
    rc = subprocess.call(py + [os.path.join(tools, "irve_pack.py"), os.path.join(src, "irve.csv"),
                               os.path.join(out, "irve_stations.pack")])
    if rc != 0:
        return f"irve_pack.py rc={rc}"
    if not os.path.exists(os.path.join(src, "tarifs.csv")):
        for name in ("charge_tariffs.tsv.gz", "charge_points.tsv.gz"):
            if previous_dir and os.path.exists(os.path.join(previous_dir, name)):
                shutil.copy2(os.path.join(previous_dir, name), out)
        return None
    rc = subprocess.call(py + [os.path.join(tools, "charge_tariffs.py"), os.path.join(src, "statique.csv"),
                               os.path.join(src, "tarifs.csv"), os.path.join(out, "charge_tariffs.tsv.gz"),
                               os.path.join(out, "charge_points.tsv.gz")])
    return None if rc == 0 else f"charge_tariffs.py rc={rc}"


def check_against(previous_dir, out):
    problems = []
    for name in sorted(os.listdir(out)):
        new = rows(os.path.join(out, name))
        if new == 0:
            problems.append(f"{name}: empty")
        prev = os.path.join(previous_dir, name) if previous_dir else ""
        if prev and os.path.exists(prev):
            old = rows(prev)
            if old and new < (1 - MAX_DROP) * old:
                problems.append(f"{name}: {new} rows vs {old} yesterday")
    return problems


def run(root, tools, key, pubkey, version, sources=SOURCES, keep=7):
    irve_root = os.path.join(root, "irve")
    srv = voltmaps_vps.Server(irve_root, pubkey, keep)
    work = tempfile.mkdtemp(prefix="irve-")
    try:
        src, out = os.path.join(work, "src"), os.path.join(work, version)
        os.makedirs(src)
        os.makedirs(out)
        current = os.path.join(irve_root, "current")
        err = download(sources, src) or build(tools, src, out, current if os.path.exists(current) else None)
        if err:
            srv.event("irve_failed", version=version, error=err)
            return 2
        problems = check_against(current if os.path.exists(current) else None, out)
        if problems:
            srv.event("irve_held_back", version=version, problems=problems)
            return 3
        counts = {f: rows(os.path.join(out, f)) for f in sorted(os.listdir(out))}
        if not voltmaps.write_signed_manifest(out, version, key, {"rows": counts, "licence": "Licence Ouverte 2.0"}):
            srv.event("irve_failed", version=version, error="signature")
            return 4
        dest = os.path.join(irve_root, "releases", version + ".partial")
        shutil.rmtree(dest, ignore_errors=True)
        shutil.copytree(out, dest)
        return srv.activate(version)
    finally:
        shutil.rmtree(work, ignore_errors=True)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", default="/srv/voltmaps/publish")
    ap.add_argument("--tools", default="/opt/volt/tools/volt", help="directory of irve_pack.py and charge_tariffs.py")
    ap.add_argument("--key", default="/etc/voltmaps/irve_ed25519.key")
    ap.add_argument("--pubkey", default="/etc/voltmaps/irve_ed25519.pub")
    ap.add_argument("--version", default=dt.date.today().strftime("%y%m%d"))
    ap.add_argument("--sources", help="JSON {file name: URL}, overrides/extends the defaults")
    a = ap.parse_args(argv)
    sources = dict(SOURCES)
    if a.sources:
        with open(a.sources) as f:
            sources.update(json.load(f))
    return run(a.root, a.tools, a.key, a.pubkey, a.version, sources)


if __name__ == "__main__":
    sys.exit(main())
