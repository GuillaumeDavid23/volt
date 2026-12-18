#!/usr/bin/env bash
# Regenerates website/src/data/demo/{demo.json,basemap-*.json} from the real VoltNav engine.
# See website/docs/DEMO_PIPELINE.md for the prerequisites (engine worktree, maps, Natural Earth) and the versions.
#
# Usage: run.sh <engine worktree> <work dir> [out dir]
#   <engine worktree>: checkout of the engine commit with bench.patch applied and volt_routing_bench built in
#                      <engine>/build-demo (see the doc);
#   <work dir>:        holds maps/261110/*.mwm and ne/<layer>/ (Natural Earth); routes and results are written there;
#   [out dir]:         default: website/src/data/demo of this checkout.
set -euo pipefail
ENGINE=$(cd "$1" && pwd)
WORK=$(mkdir -p "$2" && cd "$2" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=${3:-$HERE/../../src/data/demo}
BENCH=$ENGINE/build-demo/volt_routing_bench
COMMIT=$(git -C "$ENGINE" rev-parse --short=8 HEAD)
BRANCH=claude/project-thread-gm7j0x

# Resources: the repository's data/ without its World*.mwm test stubs (they break cross-map routing).
mkdir -p "$WORK/res" "$WORK/run/routes" "$WORK/basemap-raw"
for f in "$ENGINE"/data/*; do
  case $(basename "$f") in World.mwm|WorldCoasts.mwm) ;; *) ln -sfn "$f" "$WORK/res/$(basename "$f")" ;; esac
done

# 1. Energy and charging: the Kotlin driver asks the router for every route it needs (with and without stops).
(cd "$HERE" && gradle -q --project-cache-dir "$WORK/gradle-project-cache" run -PengineDir="$ENGINE" \
  --args="$BENCH $WORK/maps/ $WORK/res/ $WORK/run $ENGINE/android/app/src/main/assets/volt $WORK/run/results.json")

# 2. Basemaps: OpenStreetMap features of the same maps, then simplified.
TYPES_LOCAL=highway-motorway,highway-trunk,highway-primary,highway-secondary,highway-tertiary,place-city,place-town,place-village,place-hamlet,waterway-river,railway-rail
"$BENCH" --data_path="$WORK/maps/" --resources_path="$WORK/res/" --basemap_rect=50.20,1.85,50.43,2.20 \
  --basemap_scale=14 --basemap_types=$TYPES_LOCAL --basemap_out="$WORK/basemap-raw/hesdin.geojson" 2>/dev/null
"$BENCH" --data_path="$WORK/maps/" --resources_path="$WORK/res/" --basemap_rect=49.82,1.80,50.32,2.50 \
  --basemap_scale=12 --basemap_types=$TYPES_LOCAL --basemap_out="$WORK/basemap-raw/amiens.geojson" 2>/dev/null
"$BENCH" --data_path="$WORK/maps/" --resources_path="$WORK/res/" --basemap_rect=45.30,-1.60,50.45,2.50 \
  --basemap_scale=10 --basemap_types=highway-motorway,highway-trunk,place-city,place-town,waterway-river \
  --basemap_out="$WORK/basemap-raw/royan.geojson" 2>/dev/null
python3 -I "$HERE/basemap.py" "$WORK/run" "$WORK/basemap-raw" "$WORK/ne" "$OUT"

# 3. demo.json, then the consistency checks.
python3 -I "$HERE/assemble.py" "$WORK/run" "$WORK/run/results.json" "$OUT/demo.json" "$COMMIT" "$BRANCH"
python3 -I "$HERE/check.py" "$OUT/demo.json" "$ENGINE/android/app/src/main/assets/volt/irve_stations.pack"
