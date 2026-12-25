#!/usr/bin/env bash
# Level 3, full audit before a release: level 2 (e2e.sh), then measures and material for a visual and
# ergonomic review: startup times over several cold starts, UI frame stats and memory while the map is
# moved, and every flow's screenshots again in dark mode.
#   audit.sh <apk> [--from <older apk>]
# The review of the screenshots (visual, ergonomics) is done by a person or by Claude from $VOLT_OUT.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
adb() { timeout "${VOLT_ADB_TIMEOUT_S:-120}" adb "$@"; }
COLD_RUNS="${VOLT_COLD_RUNS:-5}"

"$DIR/e2e.sh" "$@" || { echo "E2E failed: audit stopped"; exit 1; }

echo "== Startup: $COLD_RUNS cold starts"
printf 'run\tTotalTime_ms\n' > "$VOLT_OUT/startup.tsv"
for i in $(seq 1 "$COLD_RUNS"); do
  adb shell am force-stop "$VOLT_PKG"; sleep 2
  t=$(adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" | tr -d '\r' | sed -n 's/^TotalTime: //p')
  printf '%s\t%s\n' "$i" "$t" >> "$VOLT_OUT/startup.tsv"
  sleep 8
done
column -t "$VOLT_OUT/startup.tsv"

echo "== Map interaction: frame stats and memory"
adb shell dumpsys gfxinfo "$VOLT_PKG" reset > /dev/null
for _ in 1 2 3 4 5; do
  adb shell input swipe 300 900 800 1300 300
  adb shell input swipe 800 1300 300 900 300
done
adb shell input tap 990 1350; adb shell input tap 990 1350; adb shell input tap 990 1490   # zoom in, in, out
sleep 2
adb shell dumpsys gfxinfo "$VOLT_PKG" > "$VOLT_OUT/gfxinfo.txt"
adb shell dumpsys meminfo "$VOLT_PKG" > "$VOLT_OUT/meminfo.txt"
grep -E 'Total frames|Janky frames|percentile' "$VOLT_OUT/gfxinfo.txt" | head -6
grep -E 'TOTAL PSS|TOTAL RSS|Native Heap' "$VOLT_OUT/meminfo.txt" | head -3
adb exec-out screencap -p > "$VOLT_OUT/map-after-interaction.png"

echo "== Dark mode screenshots"
adb shell cmd uimode night yes
timeout --kill-after=15 "${VOLT_FLOWS_MAX_S:-1200}" maestro ${ANDROID_SERIAL:+--device "$ANDROID_SERIAL"} test --exclude-tags voice,reroute --test-output-dir "$VOLT_OUT/maestro-dark" "$DIR/flows" > "$VOLT_OUT/maestro-dark.log" 2>&1
dark=$?
adb shell cmd uimode night no
[ "$dark" = 0 ] || echo "WARN flows failed in dark mode (see maestro-dark.log)" | tee -a "$VOLT_OUT/summary.txt"

if adb logcat -d -b crash | grep -q "$VOLT_PKG"; then
  echo "AUDIT RESULT FAIL: crash during the audit" | tee -a "$VOLT_OUT/summary.txt"; exit 1
fi
echo "AUDIT RESULT PASS (screenshots to review: $VOLT_OUT)" | tee -a "$VOLT_OUT/summary.txt"
