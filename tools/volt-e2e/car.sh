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
timeout 2700 adb logcat -b main,system,crash -v threadtime > "$VOLT_OUT/logcat.txt" 2> /dev/null &
LOGCAT=$!

# Both languages: a later image may refuse French, the captures would show it.
SEARCH='^(Recherche|Search)$'
START='^(Démarrer|Start)'
# On a small screen, one of the two looks of the host leaves the search under the fold.
home() { at "$1" "$SEARCH" > /dev/null && return; local w h; IFS=x read -r w h _ <<< "$VOLT_SCREEN"
  for _ in 1 2; do
    adb shell input swipe $((w / 4)) $((h * 7 / 10)) $((w / 4)) $((h * 4 / 10)) 400; at 5 "$SEARCH" > /dev/null && return
  done; return 1; }
car() { adb shell dumpsys activity --user "$CAR_USER" service "$VOLT_PKG/app.organicmaps.car.AndroidAutoService" "$@" < /dev/null; }
open_car() { adb shell am start --user "$CAR_USER" -n "$VOLT_PKG/androidx.car.app.activity.CarAppActivity" > /dev/null; at 90 "^(Domicile|Home)$" > /dev/null; sleep 8; tap 1 "^(Annuler|Cancel)$"; home 20; }
search() { home 10 && tap 10 "$SEARCH" && sleep 3 && tap 10 "$SEARCH"; sleep 2; shot 02-search-open; adb shell input text Abbeville; adb shell input keyevent KEYCODE_ENTER; at 30 '^Abbeville' result > /dev/null; }
route() { tap 20 '^Abbeville' result && at 60 "$START" > /dev/null; }
# Neither the home screen nor the trip before its start.
guided() { ! at 1 "$SEARCH|$START|^(Domicile|Home)$" > /dev/null; }
start_guidance() { tap 5 "$START" && sleep 5 && guided; }
light() { adb shell cmd car_service day-night-mode "$1" > /dev/null; sleep 5; guided; }
# The colours of the map, `dark` or `light`, as the last icons it loaded: the car draws its screen again when the night
# comes, and the map once went back to its day colours then.
map_is() { grep -ao 'symbols/[a-z]*/[a-z]*/symbols.xml' "$VOLT_OUT/logcat.txt" | tail -1 | grep -q "/$1/"; }
# The car leaves the route: it goes south, away from it. A jump would not count, the engine waits for a car that
# moves away.
# Where it stays afterwards, until the end.
HERE=(49.8881 2.2957)
routes() { adb logcat -d -s OMcore:I | grep -c "Route found"; }
recalculate() { local n; n=$(routes)
  for i in $(seq 20); do "$DIR/gps.sh" set "$(awk "BEGIN { print 49.8941 - $i * 0.0003 }")" 2.2957 60; sleep 1.5; done
  sleep 10; [ "$(routes)" -gt "$n" ] && guided; }
drive() { car AUTO_DRIVE > /dev/null; sleep 20; guided; }

# The vehicle and the level of its battery, as the driver gives them (VoltScenarioReceiver, debug build).
scenario_result() { adb shell "am broadcast --user $CAR_USER -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver $*" < /dev/null | tee -a "$VOLT_OUT/scenario.txt" | grep 'result=.*data='; }
scenario() { scenario_result "$@" > /dev/null; }
electric() { scenario_result "--es car '$ELECTRIC' --ei level $1" | grep -E 'data="?ELECTRIC("|[[:space:]]|,|$)' > /dev/null; }
# What the app itself says of the guidance, whatever the screen shows: said <key>, the number of stops for "stops".
said() {
  adb shell "am broadcast --user $CAR_USER -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver --es ask guidance" < /dev/null |
    tee -a "$VOLT_OUT/scenario.txt" | python3 -c '
import json, re, sys
found = re.search(r"data=\"(\{.*\})\"", sys.stdin.read(), re.S)
value = json.loads(found[1]).get(sys.argv[1], "") if found else ""
print(len(value) if isinstance(value, list) else value)' "$1"
}
says() { local v; for _ in 1 2 3 4 5 6; do v=$(said "$1"); [[ "$v" =~ ^$2$ ]] && return 0; sleep 3; done
  log "  $1 is '$v', not $2"; return 1; }
now_is() { says now "$1[^0-9]*%"; }
# The points of the route, and how much of the route kept as <name> is still in the one of now (percent).
keep_route() {
  adb shell "am broadcast --user $CAR_USER -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver --es ask route" < /dev/null > /dev/null
  adb exec-out cat "/data/user/$CAR_USER/$VOLT_PKG/files/volt_scenario_route.txt" | sort -u > "$VOLT_OUT/route-$1.txt"
  [ -s "$VOLT_OUT/route-$1.txt" ]
}
share() { keep_route now || { echo 0; return; }
  echo $(( 100 * $(comm -12 "$VOLT_OUT/route-$1.txt" "$VOLT_OUT/route-now.txt" | wc -l) / $(wc -l < "$VOLT_OUT/route-$1.txt") )); }
same_route() { local p; p=$(share "$1"); log "  $p % of the route $1 kept"; [ "$p" -ge 80 ]; }
# The badge follows the guidance, which counts again within a few seconds. It is drawn on the map: only the captures
# show it, `uiautomator` does not.
level() { scenario "--ei level $1" && sleep 12 && guided; }
petrol() { scenario "--es car '$PETROL'" && sleep 12 && guided; }
# A touch on the free part of the map brings the buttons of the host back.
touch_map() { local w h; IFS=x read -r w h _ <<< "$VOLT_SCREEN"; adb shell input tap $((w * 6 / 10)) $((h / 2)); }
# They stay 10 s, which a slow emulator may need to read them, and a touch may also hide those that a new screen has
# just shown: touched again then.
battery_button() { local i; for i in 1 2 3; do touch_map; sleep 1; at 4 "${1:-62}.?.?%\$" && return 0; done; return 1; }
touched() { battery_button > /dev/null || { touch_map; sleep 1; guided; }; }
# Where the captures show it when they are gone before a slow emulator has read them.
battery_page() {
  local p; p=$(battery_button "${1:-62}") || { touch_map; sleep 1; p="$((${VOLT_SCREEN%%x*} - 286)) 124"; }
  adb shell input tap $p && at 10 '^Batter(ie|y)' > /dev/null
}
# One of the two looks of the host shows two to four gauges of the six, the others under the fold.
gauge() {
  local h; IFS=x read -r _ h _ <<< "$VOLT_SCREEN"
  for _ in 1 2 3; do
    tap 3 "^$1" && return
    adb shell input swipe 250 $((h * 6 / 10)) 250 $((h * 4 / 10)) 600; sleep 1
  done
  return 1
}
corrected() { gauge '\+5' && sleep 5 && guided && now_is 67; }
lowered() { touch_map; sleep 1; battery_page 67 && gauge '[−-]5' && sleep 5 && guided && now_is 62; }
# By VoltNav's settings, the last button of the host: its own cross has no text, and one of its two looks has none.
end_guidance() {
  local w; w=${VOLT_SCREEN%%x*}
  touch_map; sleep 1; at 3 '%$' > /dev/null || { touch_map; sleep 1; }
  adb shell input tap $((w - 50)) 124
  tap 10 '^(Arrêter le guidage|Stop guidance)$' && tap 10 '^(Terminer|End|Finish|Stop)$' && home 20
}
# The time left of an alert is a moving bar in one of the two looks of the host: `uiautomator` waits for a still screen
# and reads nothing until it is gone. The first button is then pressed where the captures show it.
add_stop() { press_alert '^(Ajouter|Add)' "${1:-08-charge-offered}"; }
press_alert() {
  local y=260
  sleep 40; adb exec-out screencap -p -d "$DISPLAY_ID" > "$VOLT_OUT/$2.png" 2> /dev/null
  tap 1 "$1" && return 0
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
  at 90 '[•·].*km$' > /dev/null && guided
}
host_back_3() { local i; for i in 1 2 3; do host_back && says state navigating || { log "  loss $i"; return 1; }; done; }
# A trip that needs a charge before it starts, then given up: the map comes back to the car.
route_with_charge() { end_guidance && scenario "--ei level 27" && search && route; }
# The arrow back of the host has a text in one of its two looks only.
given_up() { { tap 5 '^Image$' || adb shell input tap 56 132; } && home 20 && sleep 20; }
# Another route than the proposed one, chosen in the list of the trip, is the one that guides, and it stays.
# The button of the routes cannot be pressed before the other routes are there: the third button is then the second.
# The proposed route is only known once the list is there: VoltNav may show another one when it has compared them.
# When VoltNav shows another route, the button is dead for a few seconds and the press is lost: pressed again then.
routes_list() {
  local d p
  for _ in $(seq 20); do
    d=$(dump); python3 "$DIR/car_ui.py" find '^Itinéraires$' <<< "$d" > /dev/null && return
    python3 "$DIR/car_ui.py" button 2 <<< "$d" > /dev/null && p=$(python3 "$DIR/car_ui.py" button 1 <<< "$d") &&
      { adb shell input tap $p; sleep 4; }
    sleep 1
  done
  return 1
}
other_route() {
  # From Villers-Bretonneux: a charge is offered to be taken off only 3 km or more before it, Amiens has one at 2 km.
  HERE=(49.8677 2.5170); "$DIR/gps.sh" set "${HERE[@]}"; sleep 5
  local p; scenario "--ei level 62" && search && route && sleep 5 && routes_list || return 1
  sleep 5; keep_route proposed || return 1; shot 11-routes
  p=$(dump | python3 "$DIR/car_ui.py" nth 1 ' km$') || { log "  no second route"; return 1; }
  adb shell input tap $p; at 60 "$START" > /dev/null && sleep 10 && start_guidance && keep_route chosen || return 1
  p=$(share proposed); log "  the chosen route has $p % of the proposed one"; [ "$p" -lt 95 ]
}
other_route_back() { host_back && same_route chosen; }
other_stop_added() { scenario "--ei level 25" && add_stop 11-charge-offered && sleep 30 && says via 1 && same_route chosen; }
# The level goes up again: the charge is offered to be taken off (30 s after it became useless).
other_stop_removed() {
  scenario "--ei level 62"; sleep 15; press_alert '^(Retirer|Remove)' 11-charge-spare; sleep 20
  adb logcat -d | grep "Charge dropped at the driver's request" > /dev/null && says via 0 && same_route chosen
}
# The driver of the emulator is English: the texts of the app change language with it now and then.
gps_lost() { "$DIR/gps.sh" silence; at 90 'Position (perdue|lost)' > /dev/null; local r=$?; shot 12-gps-lost-screen; [ $r = 0 ] && says state navigating; }
gps_back() { "$DIR/gps.sh" start "${HERE[@]}"; local i; for i in $(seq 20); do at 1 'Position (perdue|lost)' > /dev/null || break; sleep 2; done
  ! at 1 'Position (perdue|lost)' > /dev/null && at 20 '[•·].*km$' > /dev/null && says state navigating; }
# The whole app closed by force, then opened again in the car: the same trip is there, ready to start again.
app_killed() {
  adb shell am force-stop --user "$CAR_USER" "$VOLT_PKG"; sleep 5
  adb shell am start --user "$CAR_USER" -n "$VOLT_PKG/androidx.car.app.activity.CarAppActivity" > /dev/null
  at 90 "$START" > /dev/null && at 5 '^Abbeville' > /dev/null && sleep 10
}
app_killed_route() { same_route chosen; }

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
sleep 10; step 05-guidance-night-at-rest map_is dark
step 06-recalculation recalculate
step 07-day light day
sleep 10; step 07-day-at-rest map_is light
step 07-battery-page battery_page
step 07-battery-corrected corrected
step 07-battery-lowered lowered
step 07-battery-low level 36
step 07-battery-critical level 29
step 07-battery-short level 5
step 08-petrol-car petrol
step 08-electric-again electric 62
step 08-charge-added charge_added
step 08-driving drive
for i in 1 2 3 4 5 6 7 8; do sleep 12; shot "09-driving-$i"; done
step 10-host-back-3-times host_back_3
step 10-route-with-charge route_with_charge
sleep 40; shot 10-route-with-charge-at-rest
step 10-trip-given-up given_up
step 11-other-route other_route
step 11-other-route-host-back other_route_back
step 11-other-route-stop-added other_stop_added
step 11-other-route-stop-removed other_stop_removed
step 12-gps-lost gps_lost
step 12-gps-back gps_back
step 13-app-killed app_killed
step 13-app-killed-same-route app_killed_route
step 13-start-again start_guidance
step 13-still-running alive
log "CAR RESULT $([ $FAILED = 0 ] && echo PASS || echo FAIL)"
exit $FAILED
