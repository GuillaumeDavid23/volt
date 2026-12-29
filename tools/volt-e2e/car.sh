#!/usr/bin/env bash
# The car screens in an Android Automotive emulator, drawn by Google's own template host, without a phone or an account:
#   car.sh setup         system image and AVD (once)
#   car.sh run <apk>     the trip: home, search, route, guidance by day and night, battery levels, a charge, end
# The APK is built with -Pvolt.carEmulator -Px86_64. VOLT_SCREEN="1920x720x160" chooses the screen.
# It is the same host library as Android Auto, not Android Auto: sizes and some layouts differ, and there is no
# projection, no car audio and no dictation. What that proves and what it does not: docs/volt/CAR_TESTS.md.
# Writes captures, the texts of each screen, logcat, timings.tsv and summary.txt in $VOLT_OUT.
set -uo pipefail
export VOLT_IMAGE="${VOLT_IMAGE:-system-images;android-35-ext15;android-automotive;x86_64}"
export VOLT_AVD="${VOLT_AVD:-voltnav-car}" VOLT_DEVICE="${VOLT_DEVICE:-automotive_1024p_landscape}"
export VOLT_SCREEN="${VOLT_SCREEN:-1408x792x160}" VOLT_MEMORY="${VOLT_MEMORY:-4096}"
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
MAP=France_Picardy_Somme

case "${1:-}" in
  setup)
    yes | sdkmanager --licenses > /dev/null 2>&1 || true
    sdkmanager --install platform-tools emulator "$VOLT_IMAGE" | grep -v '^\[' || true
    exec "$DIR/emulator.sh" create ;;
  run) APK="${2:?car.sh run <apk>}" ;;
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac

mkdir -p "$VOLT_OUT"; : > "$VOLT_OUT/summary.txt"
printf 'step\tseconds\tresult\n' > "$VOLT_OUT/timings.tsv"
FAILED=0
# Vehicles of the catalogue in the app (vehicle_catalog.json).
ELECTRIC='openev:peugeot/e_208/2024/e_208' PETROL='ademe:renault|clio|clio (91ch)|petrol|sp95_e10'
adb() { timeout "${VOLT_ADB_TIMEOUT_S:-120}" adb "$@"; }
log() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }
dump() { adb exec-out uiautomator dump /dev/tty 2> /dev/null; }
shot() { # capture, and what is written on it
  adb exec-out screencap -p -d "$DISPLAY_ID" > "$VOLT_OUT/$1.png" 2> /dev/null
  dump > "$VOLT_OUT/$1.xml"
  python3 "$DIR/car_ui.py" texts < "$VOLT_OUT/$1.xml" > "$VOLT_OUT/$1.txt" 2> /dev/null
}
# at <seconds> <regex> [result]: waits for a text, prints where it is. "result" leaves out what was typed.
at() {
  local end=$(( $(date +%s) + $1 )) p
  while :; do
    p=$(dump | python3 "$DIR/car_ui.py" "${3:-find}" "$2" 2> /dev/null) && { echo "$p"; return 0; }
    [ "$(date +%s)" -ge "$end" ] && return 1
    sleep 0.5
  done
}
tap() { local p; p=$(at "$@") || return 1; adb shell input tap $p; }
alive() { [ -n "$(adb shell pidof "$VOLT_PKG" | tr -d '\r')" ] && ! adb logcat -d -b crash | grep -q "$VOLT_PKG"; }
# step <name> <command...>: result, duration and capture of one step; the next ones still run.
step() {
  local name=$1 t0 r; shift; t0=$(date +%s)
  "$@"; r=$?
  shot "$name"
  [ $r = 0 ] && ! alive && r=1 && log "crash or process gone in $name"
  [ $r = 0 ] && r=pass || { r=fail; FAILED=1; }
  printf '%s\t%s\t%s\n' "$name" "$(( $(date +%s) - t0 ))" "$r" >> "$VOLT_OUT/timings.tsv"
  log "$(tr '[:lower:]' '[:upper:]' <<< $r) $name"
}

adb root > /dev/null; adb wait-for-device
LOGCAT=
trap 'kill $LOGCAT 2> /dev/null; "$DIR/gps.sh" stop' EXIT
# Amiens, a public place. Before the restart: the emulator is born in California, and VoltNav asks for its map.
"$DIR/gps.sh" start 49.8941 2.2957
# The host gives its own language to the app, whatever the language of the app is: the whole car speaks French.
for u in 0 $(adb shell am get-current-user | tr -d '\r'); do adb shell settings put --user "$u" system system_locales fr-FR; done
adb shell "setprop persist.sys.locale fr-FR; setprop sys.boot_completed 0; stop; sleep 2; start"
CAR_USER=0
for _ in $(seq 90); do
  sleep 2
  [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || continue
  # User 0 has no screen: the driver comes after it.
  CAR_USER=$(adb shell am get-current-user 2> /dev/null | tr -d '\r')
  [ "${CAR_USER:-0}" -gt 0 ] 2> /dev/null && break
done
sleep 10
# The emulator's own way, for the images that have it.
adb shell am broadcast --user "$CAR_USER" -a com.android.intent.action.SET_LOCALE --es com.android.intent.extra.LOCALE fr_FR -p com.android.customlocale2 > /dev/null 2>&1
sleep 5
log "language: $(adb shell am get-config --user "$CAR_USER" 2>&1 | tr -d '\r' | head -1), driver: $(adb shell settings get --user "$CAR_USER" system system_locales | tr -d '\r'), car: $(adb shell getprop persist.sys.locale | tr -d '\r')"
# The emulator has several screens, the first one is the driver's.
DISPLAY_ID=$(adb shell dumpsys SurfaceFlinger --display-id | sed -n 's/^Display \([0-9]*\) .*/\1/p' | head -1)
timeout 300 adb install -r -g --user "$CAR_USER" "$APK" || { log "FAIL install"; exit 1; }
log "screen $VOLT_SCREEN, user $CAR_USER, host $(adb shell dumpsys package com.google.android.apps.automotive.templates.host | tr -d '\r' | sed -n 's/^ *versionName=//p' | head -1)"
for p in "$VOLT_PKG" com.google.android.apps.automotive.templates.host; do
  adb shell cmd locale set-app-locales "$p" --user "$CAR_USER" --locales fr-FR
done
adb shell settings put secure location_mode 3 --user "$CAR_USER"

# The map of the trip, as e2e.sh does, for the user of the car.
VERSION=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["v"])' "$DIR/../../data/countries.json")
f="$HOME/voltnav-test/maps/$VERSION/$MAP.mwm"
if [ ! -s "$f" ]; then
  mkdir -p "$(dirname "$f")"
  curl -fsS --max-time 600 -o "$f.part" "https://cdn.organicmaps.app/maps/$VERSION/$MAP.mwm" && mv "$f.part" "$f" || { log "FAIL map download"; exit 1; }
fi
APP_UID=$(adb shell pm list packages -U --user "$CAR_USER" "$VOLT_PKG" | tr -d '\r' | sed -n "s/^package:$VOLT_PKG uid:\([0-9]*\).*/\1/p")
d="/data/media/$CAR_USER/Android/data/$VOLT_PKG/files"
adb shell mkdir -p "$d/$VERSION" && adb push "$f" "$d/$VERSION/" > /dev/null || { log "FAIL map push"; exit 1; }
adb shell chown -R "$APP_UID:ext_data_rw" "/data/media/$CAR_USER/Android/data/$VOLT_PKG"

adb logcat -c
timeout 1500 adb logcat -b main,system,crash -v threadtime > "$VOLT_OUT/logcat.txt" 2> /dev/null &
LOGCAT=$!

# Both languages: a later image may refuse French, the captures would show it.
SEARCH='^(Recherche|Search)$'
START='^(Démarrer|Start)'
# On a small screen, one of the two looks of the host leaves the search under the fold.
home() { at "$1" "$SEARCH" > /dev/null && return; local w h; IFS=x read -r w h _ <<< "$VOLT_SCREEN"
  adb shell input swipe $((w / 4)) $((h * 7 / 10)) $((w / 4)) $((h * 4 / 10)) 400; at 5 "$SEARCH" > /dev/null; }
car() { adb shell dumpsys activity --user "$CAR_USER" service "$VOLT_PKG/app.organicmaps.car.AndroidAutoService" "$@" < /dev/null; }
open_car() { adb shell am start --user "$CAR_USER" -n "$VOLT_PKG/androidx.car.app.activity.CarAppActivity" > /dev/null; at 90 "^(Domicile|Home)$" > /dev/null; sleep 8; tap 1 "^(Annuler|Cancel)$"; home 20; }
search() { home 10 && tap 10 "$SEARCH" && sleep 3 && tap 10 "$SEARCH"; sleep 2; shot 02-search-open; adb shell input text Abbeville; adb shell input keyevent KEYCODE_ENTER; at 30 '^Abbeville' result > /dev/null; }
route() { tap 20 '^Abbeville' result && at 60 "$START" > /dev/null; }
# Neither the home screen nor the trip before its start.
guided() { ! at 1 "$SEARCH|$START|^(Domicile|Home)$" > /dev/null; }
start_guidance() { tap 5 "$START" && sleep 5 && guided; }
light() { adb shell cmd car_service day-night-mode "$1" > /dev/null; sleep 5; guided; }
# The car leaves the route: it goes south, away from it. A jump would not count, the engine waits for a car that
# moves away.
routes() { adb logcat -d -s OMcore:I | grep -c "Route found"; }
recalculate() { local n; n=$(routes)
  for i in $(seq 20); do "$DIR/gps.sh" set "$(awk "BEGIN { print 49.8941 - $i * 0.0003 }")" 2.2957 60; sleep 1.5; done
  sleep 10; [ "$(routes)" -gt "$n" ] && guided; }
drive() { car AUTO_DRIVE > /dev/null; sleep 20; guided; }

# The vehicle and the level of its battery, as the driver gives them (VoltScenarioReceiver, debug build).
scenario() { adb shell "am broadcast --user $CAR_USER -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver $*" < /dev/null | tee -a "$VOLT_OUT/scenario.txt" | grep 'result=.*data=' > /dev/null; }
electric() { scenario "--es car '$ELECTRIC' --ei level $1" && grep -q ELECTRIC "$VOLT_OUT/scenario.txt"; }
# The badge follows the guidance, which counts again within a few seconds. It is drawn on the map: only the captures
# show it, `uiautomator` does not.
level() { scenario "--ei level $1" && sleep 12 && guided; }
petrol() { scenario "--es car '$PETROL'" && sleep 12 && guided; }
# A touch on the free part of the map brings the buttons of the host back.
touch_map() { local w h; IFS=x read -r w h _ <<< "$VOLT_SCREEN"; adb shell input tap $((w * 6 / 10)) $((h / 2)); }
# They stay 10 s, which a slow emulator may need to read them, and a touch may also hide those that a new screen has
# just shown: touched again then.
battery_button() { local i; for i in 1 2 3; do touch_map; sleep 1; at 4 '62.?.?%$' && return 0; done; return 1; }
touched() { battery_button > /dev/null || { touch_map; sleep 1; guided; }; }
# Where the captures show it when they are gone before a slow emulator has read them.
battery_page() {
  local p; p=$(battery_button) || { touch_map; sleep 1; p="$((${VOLT_SCREEN%%x*} - 286)) 124"; }
  adb shell input tap $p && at 10 '^Batter(ie|y)' > /dev/null
}
corrected() { tap 5 '^\+5' && sleep 5 && guided; }
# By VoltNav's settings, the last button of the host: its own cross has no text, and one of its two looks has none.
end_guidance() {
  local w; w=${VOLT_SCREEN%%x*}
  touch_map; sleep 1; at 3 '%$' > /dev/null || { touch_map; sleep 1; }
  adb shell input tap $((w - 50)) 124
  tap 10 '^(Arrêter le guidage|Stop guidance)$' && tap 10 '^(Terminer|End|Finish|Stop)$' && home 20
}
# The time left of an alert is a moving bar in one of the two looks of the host: `uiautomator` waits for a still screen
# and reads nothing until it is gone. The first button is then pressed where the captures show it.
add_stop() {
  local y=260
  sleep 40; adb exec-out screencap -p -d "$DISPLAY_ID" > "$VOLT_OUT/08-charge-offered.png" 2> /dev/null
  tap 1 '^Ajouter' && return 0
  [ "${VOLT_SCREEN%%x*}" -gt 1100 ] || y=276
  adb shell input tap 172 $y
}
# Offered once per trip, and the levels above have used it up: a new trip has its own. The car is parked, so only a
# level that may not reach the destination is said (ChargeWatch: 30 s, against 2 min and 2 km under the reserve).
charge_added() { end_guidance && search && route && start_guidance && scenario "--ei level 27" && add_stop && sleep 30 && adb logcat -d | grep "Stop added while driving" > /dev/null && guided; }
# A finger on the map while a trip is prepared: the destination stays.
prepared_touched() { touch_map; sleep 5; at 5 '^Abbeville' > /dev/null && at 5 "$START" > /dev/null; }
# The host dies during the guidance, as when the link with the car is lost: opened again, the car guides at once.
host_back() {
  adb shell am force-stop --user "$CAR_USER" com.google.android.apps.automotive.templates.host; sleep 5
  adb shell am start --user "$CAR_USER" -n "$VOLT_PKG/androidx.car.app.activity.CarAppActivity" > /dev/null
  at 90 'min.[•·].' > /dev/null && guided
}
# A trip that needs a charge before it starts, then given up: the map comes back to the car.
route_with_charge() { end_guidance && scenario "--ei level 27" && search && route; }
# The arrow back of the host has a text in one of its two looks only.
given_up() { { tap 5 '^Image$' || adb shell input tap 56 132; } && home 20 && sleep 20; }

step 01-home open_car
step 01-electric-car electric 62
step 02-search-results search
step 03-route route
# The emulator draws the whole route seconds after it is asked for.
sleep 40; shot 03-route-at-rest
step 03-route-map-touched prepared_touched
step 04-guidance start_guidance
sleep 10; shot 04-guidance-at-rest
step 04-guidance-touched touched
touch_map; sleep 1; adb exec-out screencap -p -d "$DISPLAY_ID" > "$VOLT_OUT/04-guidance-buttons.png"
step 05-guidance-night light night
sleep 10; shot 05-guidance-night-at-rest
step 06-recalculation recalculate
step 07-day light day
step 07-battery-page battery_page
step 07-battery-corrected corrected
step 07-battery-low level 36
step 07-battery-critical level 29
step 07-battery-short level 5
step 08-petrol-car petrol
step 08-electric-again electric 62
step 08-charge-added charge_added
step 08-driving drive
for i in 1 2 3 4 5 6 7 8; do sleep 12; shot "09-driving-$i"; done
step 10-host-back host_back
step 10-route-with-charge route_with_charge
sleep 40; shot 10-route-with-charge-at-rest
step 10-trip-given-up given_up
step 10-still-running alive
log "CAR RESULT $([ $FAILED = 0 ] && echo PASS || echo FAIL)"
exit $FAILED
