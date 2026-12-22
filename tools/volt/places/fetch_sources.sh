#!/usr/bin/env bash
# Downloads the raw sources of VoltNav Places into RAW (layout read by `python3 -m voltplaces.prepare`).
# Usage: fetch_sources.sh RAW OVERTURE_RELEASE "XMIN YMIN XMAX YMAX" OSM_EXTRACT...
#   OSM_EXTRACT: paths under download.openstreetmap.fr/extracts/europe/france/, e.g.
#                picardie/somme nord_pas_de_calais/pas_de_calais
# Env: DEPS  département codes for the directory export (default "80 62")
#      ADMIN_EXPRESS_URL  IGN ADMIN EXPRESS COG CARTO GPKG .7z on data.geopf.fr (yearly; copy the link of the
#                         current edition from geoservices.ign.fr/adminexpress, Licence Ouverte 2.0).
# data.gouv.fr hosts drop long connections: every download is resumable and retried (--http1.1 -C -).
set -euo pipefail
RAW=$1; RELEASE=$2; BBOX=$3; shift 3
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$RAW"/{admin,overture,sirene,fuel,annuaire,irve,osm}

get() { # out url
  for _ in $(seq 1 60); do
    curl -sSfL --http1.1 -m 3600 -C - -o "$1" "$2" && return 0 || sleep 20
  done
  echo "FAILED $2" >&2; return 1
}

datagouv() { # dataset-slug title-regex -> url of the newest matching resource
  for _ in $(seq 1 10); do
    curl -sSf --http1.1 -m 60 "https://www.data.gouv.fr/api/1/datasets/$1/" | python3 -c "
import json, re, sys
d = json.load(sys.stdin)
rs = [r for r in d['resources'] if re.search(sys.argv[1], r['title'], re.I)]
print(max(rs, key=lambda r: r['last_modified'])['url'])" "$2" && return 0 || sleep 10
  done
  return 1
}

# SIRENE (monthly stock) and its geolocation (Licence Ouverte 2.0)
get "$RAW/sirene/etab.parquet" "$(datagouv base-sirene-des-entreprises-et-de-leurs-etablissements-siren-siret 'stocketablissement.*parquet|StockEtablissement.*parquet')"
get "$RAW/sirene/ul.parquet" "$(datagouv base-sirene-des-entreprises-et-de-leurs-etablissements-siren-siret 'stockunitelegale.*parquet|StockUniteLegale.*parquet')"
get "$RAW/sirene/geoloc.parquet" "$(datagouv geolocalisation-des-etablissements-du-repertoire-sirene-pour-les-etudes-statistiques 'parquet')"

# IRVE consolidated (daily) through transport.data.gouv.fr, which stays reachable when data.gouv.fr does not
IRVE=$(curl -sSf -m 60 https://transport.data.gouv.fr/api/datasets/5448d3e0c751df01f85d0572 | python3 -c "
import json, sys
d = json.load(sys.stdin)
print([r for r in d['resources'] if r.get('format') == 'csv'
       and 'consolidation de la derni' in (r.get('title') or '').lower()][0]['url'])")
get "$RAW/irve/irve_statique.csv" "$IRVE"

# Fuel prices instant flow v2 (every 10 min; positions, services, opening hours)
get "$RAW/fuel/flux.json" "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/exports/json"

# Annuaire de l'administration (service-public.fr, Licence Ouverte 2.0): public services of the départements, without
# the people attached to them. DEPS: space-separated département codes (default: 80 62).
W=$(for d in ${DEPS:-80 62}; do printf 'startswith(code_insee_commune,"%s") or ' "$d"; done | sed 's/ or $//')
get "$RAW/annuaire/annuaire.json" "https://api-lannuaire.service-public.fr/api/explore/v2.1/catalog/datasets/api-lannuaire-administration/exports/json?$(python3 -c "
import sys, urllib.parse
print(urllib.parse.urlencode({'where': sys.argv[1], 'select': 'id,nom,pivot,type_organisme,categorie,adresse,plage_ouverture,telephone,site_internet,code_insee_commune,date_modification_datetime,siret'}))" "$W")"

# IGN communes
[ -n "${ADMIN_EXPRESS_URL:-}" ] && get "$RAW/admin/ae.7z" "$ADMIN_EXPRESS_URL" && (cd "$RAW/admin" && python3 -c "
import py7zr; z = py7zr.SevenZipFile('ae.7z'); z.extract(path='.', targets=[n for n in z.getnames() if n.endswith('.gpkg')])")

# Overture places of the bbox (HTTPS range reads on the public bucket, no account)
# shellcheck disable=SC2086
python3 "$HERE/extract_overture.py" "$RELEASE" $BBOX "$RAW/overture/places.parquet"

# OpenStreetMap (ODbL), only for the separate places-osm layer
for x in "$@"; do
  get "$RAW/osm/$(basename "$x").osm.pbf" "https://download.openstreetmap.fr/extracts/europe/france/$x-latest.osm.pbf"
done
date -u +%FT%TZ > "$RAW/FETCHED_AT"
