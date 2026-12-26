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

# Country maps for the flows (route, local search): downloaded once from the Organic Maps CDN, cached
# in ~/voltnav-test/maps/<data version>, pushed to the app storage. Default: the Somme (Places pack FR-80).
MAPS_VERSION=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["v"])' "$DIR/../../data/countries.json")
for m in ${VOLT_MAPS-France_Picardy_Somme}; do
  f="$HOME/voltnav-test/maps/$MAPS_VERSION/$m.mwm"
  if [ ! -s "$f" ]; then
    mkdir -p "$(dirname "$f")"
    curl -fsS --max-time 600 -o "$f.part" "https://cdn.organicmaps.app/maps/$MAPS_VERSION/$m.mwm" && mv "$f.part" "$f" \
      || { echo "FAIL map download $m"; exit 1; }
  fi
  d="/sdcard/Android/data/$VOLT_PKG/files/$MAPS_VERSION"
  adb shell mkdir -p "$d" && timeout 300 adb push "$f" "$d/" > /dev/null || { echo "FAIL map push $m"; exit 1; }
done
# adb (root on the emulator) creates the folder as root: hand it to the app, or the core cannot list it.
APP_UID=$(adb shell pm list packages -U "$VOLT_PKG" | tr -d '\r' | sed -n "s/^package:$VOLT_PKG uid://p")
adb shell chown -R "$APP_UID:ext_data_rw" "/sdcard/Android/data/$VOLT_PKG/files/$MAPS_VERSION"

# Places pack for flows/places.yaml, imported through the file picker from Download. Not in the repo:
# project library (places/places-FR-80.sqlite.gz) or tools/volt/places/build_pack.py.
PACK="${VOLT_PLACES_PACK:-$HOME/voltnav-test/places/places-FR-80.sqlite.gz}"
SKIP=()
if [ -s "$PACK" ]; then
  adb push "$PACK" /sdcard/Download/ > /dev/null
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Download/$(basename "$PACK")" > /dev/null
else
  echo "WARN no Places pack at $PACK: places flow skipped" | tee -a "$VOLT_OUT/summary.txt"
  SKIP+=(places)
fi
MAESTRO=(maestro)
[ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
# The buffers of the phone keep a few minutes only, the flows last forty.
adb logcat -c
adb logcat -b main,system,crash -v threadtime > "$VOLT_OUT/logcat-flows.txt" 2> /dev/null &
LOGCAT=$!
# All flows start from Amiens: the emulator's GPS is fed by gps.sh (Maestro's setLocation is not used).
"$DIR/gps.sh" start 49.8941 2.2957
trap 'kill $LOGCAT 2> /dev/null; "$DIR/gps.sh" stop; adb shell cmd connectivity airplane-mode disable > /dev/null 2>&1' EXIT

# Offline first: airplane mode for every flow that needs no network (all but the voice download).
adb shell cmd connectivity airplane-mode enable
t0=$(date +%s)
timeout --kill-after=15 "${VOLT_FLOWS_MAX_S:-1200}" "${MAESTRO[@]}" test --format junit --output "$VOLT_OUT/maestro-junit.xml" \
  --test-output-dir "$VOLT_OUT/maestro" --exclude-tags "$(IFS=,; echo "${SKIP[*]:-}${SKIP[*]:+,}voice,reroute")" "${FLOWS[@]}"
flows=$?
printf 'maestro-flows-offline\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$([ $flows = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"

# Route calculation times and the reroute after a detour, still offline.
if [ "${FLOWS[0]}" = "$DIR/flows" ]; then
  t0=$(date +%s); routing=pass
  "$DIR/routing.sh" || { flows=1; routing=fail; }
  printf 'routing\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$routing" >> "$VOLT_OUT/timings.tsv"
fi
adb shell cmd connectivity airplane-mode disable

# GPS and network cut, background and process killed in the middle of the guidance.
if [ "${FLOWS[0]}" = "$DIR/flows" ]; then
  t0=$(date +%s); interrupted=pass
  "$DIR/interruptions.sh" || { flows=1; interrupted=fail; }
  printf 'interruptions\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$interrupted" >> "$VOLT_OUT/timings.tsv"
  "$DIR/gps.sh" start 49.8941 2.2957
fi

# Online: the voice flow downloads 120 MB from the project release. VOLT_SKIP_VOICE=1 skips it.
if [ "${VOLT_SKIP_VOICE:-0}" != 1 ] && [ "${FLOWS[0]}" = "$DIR/flows" ]; then
  t0=$(date +%s)
  timeout --kill-after=15 900 "${MAESTRO[@]}" test --format junit --output "$VOLT_OUT/maestro-junit-voice.xml" \
    --test-output-dir "$VOLT_OUT/maestro-voice" "$DIR/flows/voice.yaml" || flows=1
  printf 'maestro-voice\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$([ $flows = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"
fi

# A crash during the flows counts even if Maestro saw nothing.
if adb logcat -d -b crash | grep -q "$VOLT_PKG"; then
  echo "FAIL crash during the flows" | tee -a "$VOLT_OUT/summary.txt"; flows=1
  adb logcat -d -b crash > "$VOLT_OUT/crash-flows.txt"
fi
echo "E2E RESULT $([ $flows = 0 ] && echo PASS || echo FAIL)" | tee -a "$VOLT_OUT/summary.txt"
exit "$flows"
