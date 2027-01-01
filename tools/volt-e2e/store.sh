#!/usr/bin/env bash
# store.sh <apk> deletion|shots: what Google Play asks before a review (docs/volt/EXAMEN_GOOGLE.md), on a phone that never
# had the app. Nothing is published.
#   deletion: a profile made without an invitation on the REAL server, one level shared, then « Supprimer mes données »:
#     once with a network, once without (app killed, network back). The server is asked from here too: the name is taken,
#     then free again. The profiles are ours, made for this trial, and gone at its end.
#   shots: the eight screenshots of PLAY_STORE_LISTING.md, French, between two public places without any toll.
# Reports in $VOLT_OUT: summary.txt, screenshots, logcat.txt. Exit 0 when everything passed.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
APK="${1:?usage: store.sh <apk> deletion|shots}" WHAT="${2:?deletion or shots}"
API=https://volt.hexoria.fr/testeurs/api/v1 PREFS="/data/data/$VOLT_PKG/shared_prefs"
FROM="${VOLT_FROM:-49.8941 2.2957}"
mkdir -p "$VOLT_OUT/shots"; : > "$VOLT_OUT/summary.txt"; export VOLT_OUT VOLT_PKG
fail=0
say() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; case "$*" in FAIL*) fail=1 ;; esac; }
flow() { # flow <what> <file> [KEY=value ...]
  local what=$1 file=$2 kv args=(); shift 2
  for kv in "$@"; do args+=(-e "$kv"); done
  if timeout --kill-after=15 900 maestro test --test-output-dir "$VOLT_OUT/maestro" "${args[@]}" "$DIR/flows/$file" \
      >> "$VOLT_OUT/maestro.log" 2>&1; then say "PASS $what"; return; fi
  say "FAIL $what"
  # The recovery code of a profile is a secret, void once the profile is gone: its page is not kept.
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  if ! adb exec-out cat /sdcard/ui.xml | grep -q 'volt_profile_code"'; then shot "failed-$(basename "$file" .yaml)"; fi
  return 1
}
shot() { adb exec-out screencap -p > "$VOLT_OUT/shots/$1.png"; }
open_app() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null; }
airplane() { adb shell cmd connectivity airplane-mode "$1"; sleep 8; }
pref() { adb exec-out cat "$PREFS/$1.xml" 2> /dev/null | grep -qE "name=\"$2\"[^>]*(value=\"[^0\"]|>[^<])"; }
waits() { adb exec-out cat "$PREFS/volt_testers.xml" 2> /dev/null | grep -A3 withdrawals_waiting | grep -q ALL; }
# The demonstration mode of Android: a clean status bar with the real time, which the arrivals shown must agree with.
# Nothing of the app is touched.
bar() {
  local demo="am broadcast -a com.android.systemui.demo -e command"
  adb shell settings put global sysui_demo_allowed 1
  adb shell "$demo enter; $demo clock -e hhmm \$(date +%H%M); $demo notifications -e visible false; $demo battery -e level 100 -e plugged false; $demo network -e wifi show -e level 4 -e fully true; $demo network -e mobile hide" > /dev/null
}
plain_bar() { adb shell am broadcast -a com.android.systemui.demo -e command exit > /dev/null; }
finish() {
  "$DIR/gps.sh" stop; adb shell cmd connectivity airplane-mode disable
  # Maestro keeps the screen of a failure by itself: not that of the recovery code.
  find "$VOLT_OUT/maestro" -name '*❌*' -delete 2> /dev/null
  adb logcat -d -b crash > "$VOLT_OUT/crash.txt"
  if grep -aq "$VOLT_PKG" "$VOLT_OUT/crash.txt" || grep -aqE "Fatal signal .*\($VOLT_PKG\)" "$VOLT_OUT/logcat.txt"; then say "FAIL crash"; else say "PASS no crash"; fi
  kill "$LOGCAT"; find "$VOLT_OUT/maestro" -name '*.png' -exec cp {} "$VOLT_OUT/shots/" \; 2> /dev/null
  say "STORE $WHAT RESULT $([ "$fail" = 0 ] && echo PASS || echo FAIL)"
  exit "$fail"
}

adb uninstall "$VOLT_PKG" > /dev/null 2>&1
adb root > /dev/null 2>&1; sleep 2; adb wait-for-device
adb logcat -b all -c; adb logcat -v threadtime > "$VOLT_OUT/logcat.txt" 2> /dev/null & LOGCAT=$!
trap finish EXIT
timeout 300 adb install "$APK" > /dev/null || { say "FAIL install"; exit; }
adb shell cmd locale set-app-locales "$VOLT_PKG" --locales fr-FR
# The permissions of Android are on two of the screens: French too.
adb shell settings put system system_locales fr-FR > /dev/null
adb shell settings put system time_12_24 24
adb shell cmd alarm set-timezone Europe/Paris > /dev/null
"$DIR/gps.sh" start $FROM
bar; open_app
flow "first run" trip/first-run.yaml QUERY="$([ "$WHAT" = shots ] && echo "${VOLT_CAR:-kona electric}")" || exit
for _ in $(seq 1 100); do grep -aq "DownloaderService: .*onDestroy" "$VOLT_OUT/logcat.txt" && break; sleep 3; done

named() { # named <name>: free, taken or unknown, according to the server
  local said; said=$(curl -sS -m 20 -H 'Content-Type: application/json' -d "{\"username\":\"$1\"}" "$API/username")
  case "$said" in *'"available": true'*) echo free ;; *'"taken"'*) echo taken ;; *) echo "unknown ($said)" ;; esac
}
expect() { # expect <name> <free|taken> <when>
  local got; got=$(named "$1")
  if [ "$got" = "$2" ]; then say "PASS $3: the server says the name is $2"; else say "FAIL $3: the server says $got, not $2"; fi
}
gone() { # gone <name> <seconds>: the app heard the server confirm, and only then forgets its access
  for _ in $(seq 1 "$2"); do pref volt_testers device || break; sleep 1; done
  if pref volt_testers device || waits; then say "FAIL the server has not confirmed the deletion after $2 s"; return 1; fi
  say "PASS the deletion confirmed by the server: the access is forgotten on the phone"
  if pref volt_test_telemetry device_token; then say "FAIL a right to send measurements is left"; else say "PASS no right to send measurements left"; fi
  expect "$1" free "after the deletion"
  flow "the app says nothing is left" store/deleted.yaml NAME="$1"
}
deletion() {
  local one two; one="essai-$(openssl rand -hex 4)" two="essai-$(openssl rand -hex 4)"
  expect "$one" free "before"
  flow "a profile made without an invitation" store/profile.yaml NAME="$one" || return
  expect "$one" taken "profile made"
  if flow "one level shared" store/share.yaml; then
    # The app again: a start and a stop are told at this level.
    for _ in $(seq 1 60); do pref volt_test_telemetry device_token && break; sleep 1; done
    adb shell input keyevent KEYCODE_HOME; sleep 5; adb shell am force-stop "$VOLT_PKG"; open_app
    for _ in $(seq 1 180); do pref volt_test_telemetry last_ok_ms && break; sleep 1; done
    if pref volt_test_telemetry last_ok_ms; then say "PASS measurements received by the server"
    else say "FAIL no measurement received in 3 min: their deletion is not proven"; fi
  fi
  flow "deletion asked in the app" store/delete.yaml NAME="$one" || return
  for i in 1 2 3 4; do shot "deletion-answer-$i"; sleep 1; done
  gone "$one" 90

  flow "a second profile" store/profile.yaml NAME="$two" || return
  expect "$two" taken "second profile made"
  airplane enable
  flow "deletion asked without a network" store/delete.yaml NAME="$two" || { airplane disable; return; }
  sleep 15; shot deletion-waiting
  if waits; then say "PASS the request waits on the phone"; else say "FAIL the request is not kept"; fi
  expect "$two" taken "no network"
  adb shell am force-stop "$VOLT_PKG"; open_app; sleep 10; airplane disable
  # By itself: nothing is touched on the phone.
  gone "$two" 600
}
start() { adb shell am start -n "$VOLT_PKG/$1" > /dev/null; }
guided() { # guided <name> <pictures>: one picture every 8 s while the car drives
  local n
  VOLT_REAL=yes python3 "$DIR/drive.py" cruise "${3:-5}" >> "$VOLT_OUT/drive.log" 2>&1 & local car=$!
  for n in $(seq -w 1 "$2"); do sleep 7; bar; sleep 1; shot "$1-$n"; done
  wait "$car" || say "FAIL drive ($1)"
}
shots() {
  # The real status bar: the demonstration mode does not draw the airplane.
  airplane enable; plain_bar
  flow "search without a network" store/offline.yaml QUERY="Parc du Thabor" SHOT=park
  flow "a street without a network" store/offline.yaml QUERY="Place des Lices" SHOT=street
  flow "a monument without a network" store/offline.yaml QUERY="Parlement de Bretagne" SHOT=monument
  airplane disable; bar
  start fr.hexoria.volt.app.VoltGarageActivity; flow "choice of the car" store/cars.yaml QUERY="peugeot 208"
  bar; start fr.hexoria.volt.app.maps.VoltNearbyMapsActivity; flow "maps around" store/maps.yaml
  adb shell am force-stop "$VOLT_PKG"; open_app
  flow "the trip towards $VOLT_DEST" trip/routes.yaml DEST="$VOLT_DEST" START="${VOLT_START:-}" || return
  bar; flow "the trip and its stops" store/trip.yaml
  flow "the guidance" store/guide.yaml || return
  "$DIR/guidance_look.sh" || fail=1
  guided 3-day 30
  adb shell cmd uimode night yes > /dev/null; sleep 20
  guided 4-night 24 4
}
"$WHAT"
