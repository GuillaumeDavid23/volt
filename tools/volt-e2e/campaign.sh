#!/usr/bin/env bash
# campaign.sh: builds the app of this very checkout for the emulator, starts the emulator if needed, plays the trips.
#   campaign.sh                    everything, on a fresh install (release: tools/volt/check.py)
#   campaign.sh route.yaml ...     these flows only, on the app already there: data, maps and emulator are kept
# The emulator stays on at the end, the next run finds it ready. Times: $VOLT_OUT/timings.tsv.
set -euo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
export VOLT_OUT
mkdir -p "$VOLT_OUT"
if command -v ccache > /dev/null; then
  export CMAKE_C_COMPILER_LAUNCHER=ccache CMAKE_CXX_COMPILER_LAUNCHER=ccache
fi

t0=$(date +%s)
(cd "$DIR/../../android" && ./gradlew -q -Px86_64 assembleGoogleDebug)
APK=$(ls -t "$DIR"/../../android/app/build/outputs/apk/google/debug/*.apk | head -1)
build=$(( $(date +%s) - t0 ))
t0=$(date +%s)
"$DIR/emulator.sh" start
boot=$(( $(date +%s) - t0 ))

status=0
if [ $# -gt 0 ]; then
  flows=(); for f in "$@"; do [ -f "$f" ] && flows+=("$f") || flows+=("$DIR/flows/$f"); done
  "$DIR/e2e.sh" "$APK" --keep "${flows[@]}" || status=$?
else
  "$DIR/e2e.sh" "$APK" || status=$?
fi
printf 'build\t%s\tpass\nemulator\t%s\tpass\n' "$build" "$boot" >> "$VOLT_OUT/timings.tsv"
column -t "$VOLT_OUT/timings.tsv" 2> /dev/null || cat "$VOLT_OUT/timings.tsv"
exit $status
