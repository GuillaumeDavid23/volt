#!/usr/bin/env bash
# Level 2, functional E2E: smoke --lifecycle, then the Maestro flows of tools/volt-e2e/flows.
#   e2e.sh <apk> [--from <older apk>] [flow.yaml ...]
# Not run on every commit: integration merges, release candidates and manual runs (docs/volt/E2E_TESTS.md).
# Reports in $VOLT_OUT: the smoke files, maestro-junit.xml, maestro/ (screenshots, logs of failed flows).
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)

APK=""; FROM=(); FLOWS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --from) FROM=(--from "$2"); shift 2 ;;
    *.yaml) FLOWS+=("$1"); shift ;;
    *) APK="$1"; shift ;;
  esac
done
[ -n "$APK" ] || { echo "usage: e2e.sh <apk> [--from <older apk>] [flow.yaml ...]"; exit 2; }
[ ${#FLOWS[@]} -gt 0 ] || FLOWS=("$DIR/flows")
mkdir -p "$VOLT_OUT"

# smoke.sh installs the APK: the flows then run on that install (launchApp keeps its data).
"$DIR/smoke.sh" "$APK" "${FROM[@]}" --lifecycle
smoke=$?
[ "$smoke" = 0 ] || { echo "Smoke failed: flows skipped"; exit "$smoke"; }

t0=$(date +%s)
timeout "${VOLT_FLOWS_MAX_S:-1200}" maestro test --format junit --output "$VOLT_OUT/maestro-junit.xml" \
  --test-output-dir "$VOLT_OUT/maestro" "${FLOWS[@]}"
flows=$?
printf 'maestro-flows\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$([ $flows = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"
# A crash during the flows counts even if Maestro saw nothing.
if adb logcat -d -b crash | grep -qE "$VOLT_PKG|Abort message"; then
  echo "FAIL crash during the flows" | tee -a "$VOLT_OUT/summary.txt"; flows=1
  adb logcat -d -b crash > "$VOLT_OUT/crash-flows.txt"
fi
adb logcat -d -b all -v threadtime > "$VOLT_OUT/logcat-flows.txt"
echo "E2E RESULT $([ $flows = 0 ] && echo PASS || echo FAIL)" | tee -a "$VOLT_OUT/summary.txt"
exit "$flows"
