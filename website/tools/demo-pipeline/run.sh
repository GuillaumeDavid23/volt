#!/usr/bin/env bash
# Regenerates website/src/data/demo/{demo.json,basemap-*.json} from the real VoltNav engine.
# See website/docs/DEMO_PIPELINE.md for the prerequisites (engine worktree, maps, Natural Earth) and the versions.
#
# Usage: run.sh <engine worktree> <work dir> [public|internal] [out dir]
#   <engine worktree>: checkout of the engine commit with bench.patch applied and volt_routing_bench built in
#                      <engine>/build-demo (see the doc);
#   <work dir>:        holds maps/261110/*.mwm and ne/<layer>/ (Natural Earth); routes and results are written in
#                      <work dir>/run-<set>;
#   set:               public (default): trips.public.json, written to website/src/data/demo;
#                      internal: trips.internal.json (rural-start regression cases), written to <work dir>/out-internal,
#                      never to the website;
#   [out dir]:         overrides the output directory (refused for the internal set inside the website).
set -euo pipefail
ENGINE=$(cd "$1" && pwd)
WORK=$(mkdir -p "$2" && cd "$2" && pwd)
SET=${3:-public}
HERE=$(cd "$(dirname "$0")" && pwd)
SITE_DATA=$(cd "$HERE/../../src/data/demo" && pwd)
case $SET in
  public) OUT=${4:-$SITE_DATA} ;;
  internal) OUT=${4:-$WORK/out-internal} ;;
  *) echo "unknown set: $SET" >&2; exit 2 ;;
esac
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
if [ "$SET" = internal ] && [ "$OUT" = "$SITE_DATA" ]; then
  echo "the internal set is never written to the website data" >&2; exit 2
fi
TRIPS=$HERE/trips.$SET.json
RUN=$WORK/run-$SET
BENCH=$ENGINE/build-demo/volt_routing_bench
COMMIT=$(git -C "$ENGINE" rev-parse --short=8 HEAD)
BRANCH=claude/project-thread-gm7j0x

# Resources: the repository's data/ without its World*.mwm test stubs (they break cross-map routing).
mkdir -p "$WORK/res" "$RUN/routes" "$RUN/basemap-raw"
for f in "$ENGINE"/data/*; do
  case $(basename "$f") in World.mwm|WorldCoasts.mwm) ;; *) ln -sfn "$f" "$WORK/res/$(basename "$f")" ;; esac
done

# 1. Energy and charging: the Kotlin driver asks the router for every route it needs (with and without stops).
(cd "$HERE" && gradle -q --project-cache-dir "$WORK/gradle-project-cache" run -PengineDir="$ENGINE" \
  --args="$BENCH $WORK/maps/ $WORK/res/ $RUN $ENGINE/android/app/src/main/assets/volt $RUN/results.json $TRIPS")

# 2. Basemaps: OpenStreetMap features of the same maps, then simplified.
python3 -I -c 'import json,sys
for k, b in json.load(open(sys.argv[1]))["basemaps"].items():
    print(k, ",".join(str(v) for v in b["rect"]), b["scale"], b["types"])' "$TRIPS" |
while read -r id rect scale types; do
  "$BENCH" --data_path="$WORK/maps/" --resources_path="$WORK/res/" --basemap_rect="$rect" \
    --basemap_scale="$scale" --basemap_types="$types" --basemap_out="$RUN/basemap-raw/$id.geojson" 2>/dev/null
done
python3 -I "$HERE/basemap.py" "$TRIPS" "$RUN" "$RUN/basemap-raw" "$WORK/ne" "$OUT"

# 3. Commune of each charging stop (official boundaries, from the IRVE coordinates; cached in the work dir).
python3 -I "$HERE/stop_towns.py" "$RUN/results.json" "$ENGINE/android/app/src/main/assets/volt/irve_stations.pack" \
  "$WORK/stop-towns-cache.json" "$RUN/towns.json"

# 4. demo.json, then the consistency checks.
python3 -I "$HERE/assemble.py" "$TRIPS" "$RUN" "$RUN/results.json" "$OUT/demo.json" "$COMMIT" "$BRANCH" "$RUN/towns.json"
python3 -I "$HERE/check.py" "$OUT/demo.json" "$ENGINE/android/app/src/main/assets/volt/irve_stations.pack"
