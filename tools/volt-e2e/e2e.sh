#!/usr/bin/env bash
# Level 2, functional E2E: smoke --lifecycle, then the Maestro flows of tools/volt-e2e/flows.
#   e2e.sh <apk> [--from <older apk>] [--part PART] [--keep] [flow.yaml ...]
# --part runs a share of it, so that several emulators do the whole in parallel: flows-1/2, flows-2/2 (every other flow
# in alphabetical order: a new one always has a place), routing, scenarios or scenarios-1/2 and scenarios-2/2 (shared
# the same way), interruptions (with online.sh), online, voice. No part: all of these.
# --part builtin: a trip said by the built-in voice, then slowed down on purpose (voice.sh).
# --keep: while writing. No smoke test, the app keeps its data, and is installed only if the APK changed.
# Not run on every commit: integration merges, release candidates and manual runs (docs/volt/E2E_TESTS.md).
# Reports in $VOLT_OUT: the smoke files, maestro-junit.xml, maestro/ (screenshots, logs of failed flows).
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)

APK=""; FROM=(); FLOWS=(); PART=""; KEEP=0
while [ $# -gt 0 ]; do
  case "$1" in
    --from) FROM=(--from "$2"); shift 2 ;;
    --part) PART="$2"; shift 2 ;;
    --keep) KEEP=1; shift ;;
    *.yaml) FLOWS+=("$1"); shift ;;
    *) APK="$1"; shift ;;
  esac
done
[ -n "$APK" ] || { echo "usage: e2e.sh <apk> [--from <older apk>] [flow.yaml ...]"; exit 2; }
if [ ${#FLOWS[@]} -gt 0 ]; then WANT=flows
else
  # Those tagged reroute are steps of routing.sh and interruptions.sh.
  mapfile -t FLOWS < <(grep -LE '^tags: .*\b(voice|reroute)\b' "$DIR"/flows/*.yaml | LC_ALL=C sort)
  WANT="${PART:-flows routing scenarios interruptions voice}"
  STORIES=("$DIR"/scenarios/*.sh)
  case "$PART" in
    flows-*/*)
      n=${PART#flows-}; of=${n#*/}; n=${n%/*}; share=()
      for i in "${!FLOWS[@]}"; do [ $((i % of + 1)) = "$n" ] && share+=("${FLOWS[$i]}"); done
      FLOWS=("${share[@]}"); WANT=flows ;;
    scenarios-*/*)
      n=${PART#scenarios-}; of=${n#*/}; n=${n%/*}; share=()
      for i in "${!STORIES[@]}"; do [ $((i % of + 1)) = "$n" ] && share+=("${STORIES[$i]}"); done
      STORIES=("${share[@]}"); WANT=scenarios ;;
    "" | routing | scenarios | interruptions | online | voice | builtin) ;;
    *) echo "Unknown part $PART"; exit 2 ;;
  esac
fi
want() { grep -qw -- "$1" <<< "$WANT"; }
mkdir -p "$VOLT_OUT"

if [ "$KEEP" = 1 ]; then
  sha=$(sha256sum "$APK" | cut -d' ' -f1)
  if [ "$(adb shell cat /data/local/tmp/volt-apk.sha 2> /dev/null | tr -d '\r')" != "$sha" ] || ! adb shell pm path "$VOLT_PKG" > /dev/null; then
    timeout 300 adb install -r -g "$APK" > /dev/null || { echo "FAIL install (another signature or a newer version there? adb uninstall $VOLT_PKG)"; exit 1; }
    adb shell "echo $sha > /data/local/tmp/volt-apk.sha"
  else
    echo "APK already installed"
  fi
  printf 'step\tseconds\tresult\n' > "$VOLT_OUT/timings.tsv"
  # The first run and the folders of the app must exist before the maps.
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null
else
  # smoke.sh installs the APK: the flows then run on that install (launchApp keeps its data). In parts, the rotation and
  # the background are checked once, by the first one.
  lifecycle=(--lifecycle); case "$PART" in "" | flows-1/*) ;; *) lifecycle=() ;; esac
  "$DIR/smoke.sh" "$APK" "${FROM[@]}" "${lifecycle[@]}"
  smoke=$?
  [ "$smoke" = 0 ] || { echo "Smoke failed: flows skipped"; exit "$smoke"; }
fi

# Country maps for the flows (route, local search): downloaded once from the Organic Maps CDN, cached
# in ~/voltnav-test/maps/<data version>, pushed to the app storage. Default: the Somme (Places pack FR-80).
MAPS_VERSION=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["v"])' "$DIR/../../data/countries.json")
NEW_MAPS=0
for m in ${VOLT_MAPS-France_Picardy_Somme}; do
  f="$HOME/voltnav-test/maps/$MAPS_VERSION/$m.mwm"
  if [ ! -s "$f" ]; then
    mkdir -p "$(dirname "$f")"
    curl -fsS --max-time 600 -o "$f.part" "https://cdn.organicmaps.app/maps/$MAPS_VERSION/$m.mwm" && mv "$f.part" "$f" \
      || { echo "FAIL map download $m"; exit 1; }
  fi
  d="/sdcard/Android/data/$VOLT_PKG/files/$MAPS_VERSION"
  [ "$(adb shell stat -c %s "$d/$m.mwm" 2> /dev/null | tr -d '\r')" = "$(stat -c %s "$f")" ] && continue
  adb shell mkdir -p "$d" && timeout 300 adb push "$f" "$d/" > /dev/null || { echo "FAIL map push $m"; exit 1; }
  NEW_MAPS=1
done
# adb (root on the emulator) creates the folder as root: hand it to the app, or the core cannot list it.
APP_UID=$(adb shell pm list packages -U "$VOLT_PKG" | tr -d '\r' | sed -n "s/^package:$VOLT_PKG uid://p")
adb shell chown -R "$APP_UID:ext_data_rw" "/sdcard/Android/data/$VOLT_PKG/files/$MAPS_VERSION"
# The core lists its maps when it starts: an app already open would not know the new ones.
# Started again from its icon, as a driver would: Android ignores a link equal to the one that opened the app.
if [ "$NEW_MAPS" = 1 ]; then
  adb shell am force-stop "$VOLT_PKG"
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null
  for _ in $(seq 1 90); do
    adb shell dumpsys activity activities | grep -E 'ResumedActivity' | grep -q MwmActivity && break
    sleep 0.5
  done
fi

# Places pack for flows/places.yaml, imported through the file picker from Download. Not in the repo:
# project library (places/places-FR-80.sqlite.gz) or tools/volt/places/build_pack.py.
PACK="${VOLT_PLACES_PACK:-$HOME/voltnav-test/places/places-FR-80.sqlite.gz}"
if [ -s "$PACK" ]; then
  adb push "$PACK" /sdcard/Download/ > /dev/null
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Download/$(basename "$PACK")" > /dev/null
else
  echo "WARN no Places pack at $PACK: places flow skipped" | tee -a "$VOLT_OUT/summary.txt"
  for i in "${!FLOWS[@]}"; do [ "$(basename "${FLOWS[$i]}")" = places.yaml ] && unset "FLOWS[$i]"; done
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

flows=0
# Offline first: airplane mode for every flow that needs no network (all but the voice download).
adb shell cmd connectivity airplane-mode enable
if want flows; then
t0=$(date +%s)
timeout --kill-after=15 "${VOLT_FLOWS_MAX_S:-1200}" "${MAESTRO[@]}" test --format junit --output "$VOLT_OUT/maestro-junit.xml" \
  --test-output-dir "$VOLT_OUT/maestro" "${FLOWS[@]}"
flows=$?
printf 'maestro-flows-offline\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$([ $flows = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"
fi

# Route calculation times and the reroute after a detour, still offline.
if want routing; then
  t0=$(date +%s); routing=pass
  "$DIR/routing.sh" || { flows=1; routing=fail; }
  printf 'routing\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$routing" >> "$VOLT_OUT/timings.tsv"
fi
# Whole stories, one script each, still offline.
if want scenarios; then
  for s in "${STORIES[@]}"; do
    t0=$(date +%s); told=pass
    "$s" || { flows=1; told=fail; }
    printf 'scenario-%s\t%s\t%s\n' "$(basename "$s" .sh)" "$(( $(date +%s) - t0 ))" "$told" >> "$VOLT_OUT/timings.tsv"
  done
fi
adb shell cmd connectivity airplane-mode disable

# GPS and network cut, background and process killed in the middle of the guidance.
if want interruptions; then
  t0=$(date +%s); interrupted=pass
  "$DIR/interruptions.sh" || { flows=1; interrupted=fail; }
  printf 'interruptions\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$interrupted" >> "$VOLT_OUT/timings.tsv"
  "$DIR/gps.sh" start 49.8941 2.2957
fi

# The online search when its service fails: local rows unchanged and in place (online.sh), with the interruptions.
if want interruptions || want online; then
  t0=$(date +%s); online=pass
  "$DIR/online.sh" || { flows=1; online=fail; }
  printf 'online-search\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$online" >> "$VOLT_OUT/timings.tsv"
  "$DIR/gps.sh" start 49.8941 2.2957
fi

# Online: the voice flow downloads 120 MB from the project release. VOLT_SKIP_VOICE=1 skips it.
if [ "${VOLT_SKIP_VOICE:-0}" != 1 ] && want voice; then
  t0=$(date +%s)
  timeout --kill-after=15 900 "${MAESTRO[@]}" test --format junit --output "$VOLT_OUT/maestro-junit-voice.xml" \
    --test-output-dir "$VOLT_OUT/maestro-voice" "$DIR/flows/voice.yaml" || flows=1
  printf 'maestro-voice\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$([ $flows = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"
fi

if want builtin; then
  t0=$(date +%s); builtin=pass
  "$DIR/voice.sh" || { flows=1; builtin=fail; }
  printf 'builtin-voice\t%s\t%s\n' "$(( $(date +%s) - t0 ))" "$builtin" >> "$VOLT_OUT/timings.tsv"
fi

# A crash during the flows counts even if Maestro saw nothing.
if adb logcat -d -b crash | grep -q "$VOLT_PKG"; then
  echo "FAIL crash during the flows" | tee -a "$VOLT_OUT/summary.txt"; flows=1
  adb logcat -d -b crash > "$VOLT_OUT/crash-flows.txt"
fi
echo "E2E RESULT $([ $flows = 0 ] && echo PASS || echo FAIL)" | tee -a "$VOLT_OUT/summary.txt"
exit "$flows"
