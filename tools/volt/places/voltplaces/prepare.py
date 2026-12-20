"""Turn downloaded sources (fetch_sources.sh) into the work directory read by voltplaces.build.

python3 -m voltplaces.prepare --raw RAW --work WORK --deps 80,62 [--bbox 1.30,49.50,3.25,51.15] [--steps all]

RAW layout (as written by fetch_sources.sh):
  admin/ADE-COG-CARTO*.gpkg   IGN ADMIN EXPRESS COG CARTO (Licence Ouverte 2.0)
  overture/places.parquet     Overture places of the bbox (extract_overture.py)
  sirene/{etab,geoloc,ul}.parquet
  fuel/flux.json              prix-carburants instant flow
  annuaire/annuaire.json      service-public.fr directory export of the départements
  irve/irve_statique.csv      consolidated IRVE
  osm/*.osm.pbf               départements of the zone and their neighbours (border places)
WORK gets: communes.parquet, commune_names.parquet, obs_{overture,sirene,fuel}.parquet, irve_stations.parquet,
osm.pkl.
"""
from __future__ import annotations

import argparse
import glob
import json
import os
import time

import duckdb

from . import osm, sources

STEPS = ("admin", "overture", "sirene", "fuel", "annuaire", "irve", "osm")


def admin(gpkg: str, work: str) -> dict:
    """All French communes (polygons, for zone assignment) and commune + delegated commune names with a point
    inside them (for the search pivot: 'Hesdin' is a delegated commune of Hesdin-la-Forêt)."""
    con = duckdb.connect()
    con.execute("INSTALL spatial; LOAD spatial")
    con.execute(f"""COPY (SELECT code_insee, nom_officiel AS nom, code_insee_du_departement AS dep,
                                 population::INTEGER AS population, code_postal, ST_AsWKB(geometrie) AS wkb
                          FROM ST_Read('{gpkg}', layer='commune'))
                    TO '{work}/communes.parquet' (FORMAT parquet)""")
    con.execute(f"""COPY (
        SELECT code_insee, nom_officiel AS nom, code_insee_du_departement AS dep, population::INTEGER AS population,
               'commune' AS kind, ST_Y(p) AS lat, ST_X(p) AS lon
        FROM (SELECT *, ST_PointOnSurface(geometrie) p FROM ST_Read('{gpkg}', layer='commune'))
        UNION ALL
        SELECT d.code_insee_de_la_commune_de_rattach, d.nom_officiel, c.code_insee_du_departement,
               d.population::INTEGER, 'deleguee', ST_Y(d.p), ST_X(d.p)
        FROM (SELECT *, ST_PointOnSurface(geometrie) p FROM ST_Read('{gpkg}', layer='commune_associee_ou_deleguee')) d
        JOIN ST_Read('{gpkg}', layer='commune') c ON c.code_insee = d.code_insee_de_la_commune_de_rattach
        WHERE d.nom_officiel <> c.nom_officiel)
        TO '{work}/commune_names.parquet' (FORMAT parquet)""")
    n = con.execute(f"SELECT count(*) FROM '{work}/communes.parquet'").fetchone()[0]
    m = con.execute(f"SELECT count(*) FROM '{work}/commune_names.parquet'").fetchone()[0]
    return {"communes": n, "names": m}


def main(argv=None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", required=True)
    ap.add_argument("--work", required=True)
    ap.add_argument("--deps", required=True, help="80,62")
    ap.add_argument("--bbox", default="1.30,49.50,3.25,51.15", help="IRVE extent: xmin,ymin,xmax,ymax")
    ap.add_argument("--steps", default="all")
    a = ap.parse_args(argv)
    os.makedirs(a.work, exist_ok=True)
    deps = a.deps.split(",")
    steps = STEPS if a.steps == "all" else a.steps.split(",")
    raw, work = a.raw, a.work
    stats = {}
    for s in steps:
        t = time.time()
        if s == "admin":
            stats[s] = admin(glob.glob(f"{raw}/admin/**/*.gpkg", recursive=True)[0], work)
        elif s == "overture":
            stats[s] = sources.overture(f"{raw}/overture/places.parquet", f"{work}/obs_overture.parquet")
        elif s == "sirene":
            stats[s] = sources.sirene(f"{raw}/sirene/etab.parquet", f"{raw}/sirene/geoloc.parquet",
                                      f"{raw}/sirene/ul.parquet", deps, f"{work}/obs_sirene.parquet")
        elif s == "fuel":
            stats[s] = sources.fuel(f"{raw}/fuel/flux.json", deps, f"{work}/obs_fuel.parquet")
        elif s == "annuaire":
            stats[s] = sources.annuaire(f"{raw}/annuaire/annuaire.json", deps, f"{work}/obs_annuaire.parquet")
        elif s == "irve":
            stats[s] = sources.irve_stations(f"{raw}/irve/irve_statique.csv",
                                             tuple(map(float, a.bbox.split(","))), f"{work}/irve_stations.parquet")
        elif s == "osm":
            stats[s] = osm.extract(sorted(glob.glob(f"{raw}/osm/*.osm.pbf")), f"{work}/osm.pkl")
        if isinstance(stats.get(s), dict):
            stats[s]["seconds"] = round(time.time() - t, 1)
        print(s, json.dumps(stats.get(s), default=str), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
