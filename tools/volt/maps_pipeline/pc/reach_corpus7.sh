#!/bin/bash
# Single decision measurement of access corpus 7 on the validated France maps (PC, WSL2 + Docker).
#   reach_corpus7.sh [VERSION]
# Runs only after night.sh has generated AND validated VERSION (default 261220), outside any generation, emulator
# campaign or APK build. Reads the frozen bench input validation/access_corpus7/bench/cand.tsv (committed before
# the run, SHA-256 checked against bench/cand.sha256) and runs volt_routing_bench --reach from 4 directions at
# 2 km, in the voltmaps image (which must contain --reach_compass_m: image rebuilt at or after 936ecd15), 4 CPUs.
# Writes validation/access_corpus7/bench/results/: cand.jsonl, cand.err, maps.sha256 (the mwm used), run.txt.
# The PC session commits that directory on a claude/ branch; the analysis runs in the cloud. Publishes nothing.
set -uo pipefail
HERE=$(cd "$(dirname "$0")/.." && pwd)          # tools/volt/maps_pipeline
BASE=${VOLTMAPS_HOME:-$HOME/voltmaps}
N=$BASE/night
VERSION=${1:-${VOLTMAPS_VERSION:-261220}}
IMAGE=${VOLTMAPS_IMAGE:-voltmaps:latest}
C7=$HERE/validation/access_corpus7/bench
OUT=$C7/results

[ -f "$N/validate.done" ] || { echo "validate.done absent: generation or validation not finished"; exit 1; }
if [ -f "$N/run.pid" ] && kill -0 "$(cat "$N/run.pid")" 2> /dev/null; then echo "night.sh still running"; exit 1; fi
docker ps --format '{{.Names}}' | grep -qE '^voltmaps-(night|alt|checks)$' && { echo "another voltmaps container runs"; exit 1; }
problems=$(python3 -c "import json;print(len(json.load(open('$BASE/work/staging/validation-$VERSION.json'))['problems']))" 2> /dev/null)
[ "$problems" = 0 ] || { echo "validation-$VERSION.json: ${problems:-absent} problem(s)"; exit 1; }
[ -f "$C7/cand.tsv" ] || { echo "bench input $C7/cand.tsv absent (frozen input not committed yet)"; exit 1; }
(cd "$C7" && sha256sum -c cand.sha256) || { echo "cand.tsv does not match its frozen SHA-256"; exit 1; }
missing=0
while read -r m; do
  case $m in \#*|"") continue ;; esac
  [ -f "$BASE/work/staging/$VERSION/$m" ] || { echo "missing $m"; missing=1; }
done < "$HERE/validation/access_corpus7/MWM_NEEDED.txt"
[ $missing = 0 ] || exit 1

mkdir -p "$OUT"
# Map names contain spaces ("Pays de la Loire"): read them line by line.
(cd "$BASE/work/staging/$VERSION" && grep -v '^#' "$HERE/validation/access_corpus7/MWM_NEEDED.txt" | while IFS= read -r m; do
  sha256sum "$m"; done) > "$OUT/maps.sha256"
chmod 777 "$OUT"
t0=$(date +%s)
# No faketime in the image: real clock. Every variant is measured in the same run, so the paired comparison holds;
# time-conditional restrictions may differ from the dev corpora measured at a fixed Friday-night clock.
docker run --rm --name voltmaps-checks --cpus 4 --entrypoint bash \
  -v "$BASE/work/staging/$VERSION":/maps/$VERSION:ro -v "$C7":/c7 -v "$HERE":/p:ro "$IMAGE" -c '
B=/opt/voltmaps/bin/volt_routing_bench
$B --help 2>&1 | grep -q reach_compass_m || { echo "image without --reach_compass_m: rebuild it (night.sh image step)"; exit 3; }
python3 /p/regression/peak_rss.py /c7/results/memory.txt \
  $B --data_path=/maps/ --resources_path=/opt/omim/data --reach=/c7/cand.tsv --reach_compass_m=2000 \
  > /c7/results/cand.jsonl 2> /c7/results/cand.err'
rc=$?
{ echo "version $VERSION image $IMAGE $(docker image inspect -f '{{.Id}}' "$IMAGE")"; echo "rc=$rc in $(( $(date +%s) - t0 )) s";
  echo "lines $(wc -l < "$OUT/cand.jsonl") for $(($(wc -l < "$C7/cand.tsv") - 1)) inputs"; cat "$OUT/memory.txt" 2> /dev/null; date -u +%FT%TZ; } > "$OUT/run.txt"
cat "$OUT/run.txt"
exit $rc
