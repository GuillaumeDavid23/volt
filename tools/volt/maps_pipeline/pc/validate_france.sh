#!/bin/bash
# Routing checks on the France maps once night.sh has generated AND validated them (PC, WSL2 + Docker).
#   validate_france.sh [VERSION] [REF_DIR]
# VERSION defaults to $VOLTMAPS_VERSION or 261220. REF_DIR (optional) is a directory holding <ref version>/*.mwm
# (e.g. the previous release) for the before/after comparison of distances and build times.
# Runs in the voltmaps image with this checkout's scripts (no rebuild), 4 CPUs at most (the bench only reads the maps).
# Refuses to run while the generation runs or before validate.done. Writes $VOLTMAPS_HOME/night/checks-<VERSION>/.
# Steps: permanent routing cases (check_regression), charger access (check_access), destination access
# (check_reach: Quick Abbeville, Lidl Hesdin), real and inter-department trips (validation/france_trips.tsv),
# the 108-route benchmark, the Abbeville validation set; a summary in SUMMARY.txt. Never publishes anything.
set -uo pipefail
HERE=$(cd "$(dirname "$0")/.." && pwd)          # tools/volt/maps_pipeline
BASE=${VOLTMAPS_HOME:-$HOME/voltmaps}
N=$BASE/night
VERSION=${1:-${VOLTMAPS_VERSION:-261220}}
REF=${2:-}
OUT=$N/checks-$VERSION
IMAGE=${VOLTMAPS_IMAGE:-voltmaps:latest}

[ -f "$N/validate.done" ] || { echo "validate.done absent: generation or validation not finished"; exit 1; }
if [ -f "$N/run.pid" ] && kill -0 "$(cat "$N/run.pid")" 2> /dev/null; then echo "night.sh still running"; exit 1; fi
docker ps --format '{{.Names}}' | grep -qE '^voltmaps-(night|alt)$' && { echo "generation container running"; exit 1; }
problems=$(python3 -c "import json;print(len(json.load(open('$BASE/work/staging/validation-$VERSION.json'))['problems']))" 2> /dev/null)
[ "$problems" = 0 ] || { echo "validation-$VERSION.json: ${problems:-absent} problem(s), see that file"; exit 1; }
n=$(ls "$BASE/work/staging/$VERSION"/*.mwm 2> /dev/null | wc -l)
echo "$n mwm in staging/$VERSION"

mkdir -p "$OUT"
docker run --rm -v "$N":/n mirror.gcr.io/library/busybox:latest chown -R 990:990 "/n/checks-$VERSION"
refmount=(); [ -n "$REF" ] && refmount=(-v "$REF":/ref:ro)
# The image has no faketime: the checks run at the real clock (--clock ""); the conditional-access
# cases (market days) may then differ from the expected values measured at a fixed Friday-night clock.
# ONLY="regression bench108" reruns a subset (names: regression access reach france_trips bench108 abbeville).
docker run --rm --name voltmaps-checks --cpus 4 --entrypoint bash -e ONLY="${ONLY:-}" \
  -v "$BASE/work/staging":/maps -v "$HERE":/p:ro -v "$OUT":/out "${refmount[@]}" "$IMAGE" -c '
B=/opt/voltmaps/bin/volt_routing_bench; R=/opt/omim/data; cd /out; : > rc.txt
want() { [ -z "$ONLY" ] || [[ " $ONLY " == *" $1 "* ]]; }
check() { name=$1; shift; want $name || return 0; "$@" > $name.txt 2>&1; echo "$name rc=$?" >> rc.txt; }
check regression python3 /p/regression/check_regression.py --bench $B --data /maps/ --resources $R --clock "" --out /out/regression
check access python3 /p/regression/check_access.py --bench $B --data /maps/ --resources $R --clock ""
check reach python3 /p/regression/check_reach.py --bench $B --data /maps/ --resources $R --clock ""
for s in france_trips:/p/validation/france_trips.tsv bench108:/p/bench_routes_108.tsv abbeville:/p/validation/val_abbeville.tsv; do
  name=${s%%:*}; f=${s#*:}
  want $name || continue
  python3 /p/regression/peak_rss.py $name.new.mem.txt \
    $B --data_path=/maps/ --resources_path=$R --scenarios=$f --launches=3 --label=new > $name.new.jsonl 2> $name.new.err
  if [ -d /ref ]; then
    $B --data_path=/ref/ --resources_path=$R --scenarios=$f --launches=3 --label=ref > $name.ref.jsonl 2> $name.ref.err
    python3 /p/regression/compare_bench.py $name.new.jsonl $name.ref.jsonl > $name.txt 2>&1
  else
    python3 /p/regression/compare_bench.py $name.new.jsonl > $name.txt 2>&1
  fi
  echo "$name rc=$?" >> rc.txt
done
'
# Hand the folder back to the host user (the container wrote it as uid 990), so SUMMARY.txt can be written.
docker run --rm -v "$N":/n mirror.gcr.io/library/busybox:latest chown -R "$(id -u):$(id -g)" "/n/checks-$VERSION"
{
  echo "Cartes $VERSION ($n mwm), contrôles du $(date -u +%FT%TZ), référence : ${REF:-aucune}"
  cat "$OUT/rc.txt"
  for f in regression access reach; do [ -f "$OUT/$f.txt" ] && { echo "== $f"; tail -4 "$OUT/$f.txt"; }; done
  for f in france_trips bench108 abbeville; do [ -f "$OUT/$f.txt" ] && { echo "== $f"; tail -3 "$OUT/$f.txt";
    cat "$OUT/$f.new.mem.txt" 2> /dev/null; }; done
} > "$OUT/SUMMARY.txt"
cat "$OUT/SUMMARY.txt"
grep -q "rc=[1-9]" "$OUT/rc.txt" && exit 3 || exit 0
