#!/usr/bin/env bash
# VoltNav search benchmark. Usage: tools/volt/search_bench/run.sh <build dir> [maps dir]
# Downloads the 261110 maps (Somme, Pas-de-Calais, World, WorldCoasts) into the maps dir if missing.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
BUILD="${1:?build dir, e.g. build-claude}"
MAPS="${2:-$ROOT/build-search-maps}"
VERSION=261110
MWMS="France_Picardy_Somme France_Nord-Pas-de-Calais_Pas-de-Calais World WorldCoasts"

mkdir -p "$MAPS"
for m in $MWMS; do
  [ -s "$MAPS/$m.mwm" ] || curl -sSf -o "$MAPS/$m.mwm" "https://cdn-nl1.organicmaps.app/maps/$VERSION/$m.mwm"
done
printf '%s\n' $MWMS > "$MAPS/mwm_list.txt"

cmake --build "$BUILD" --target volt_search_bench > /dev/null
"$BUILD/volt_search_bench" --data_path="$ROOT/data" --mwm_path="$MAPS" --mwm_list_path="$MAPS/mwm_list.txt" \
  --scenarios="$ROOT/tools/volt/search_bench/scenarios.tsv" --locale=fr 2>/dev/null
