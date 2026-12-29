#!/usr/bin/env bash
# trip.sh <apk> [none|thermal|electric]: a whole trip on a phone that never had the app, with the maps in service, without
# OBD2: first run, permissions, car, first maps, destination in a map not there yet, route, start, motorway exit, network
# lost and back, app left and killed then resumed, exit missed, new route, arrival. Memory, freezes and crashes on the way.
#   The APK is a debug one built with -Pvolt.mapsBaseUrl=https://volt.hexoria.fr/ (x86_64 for the CI emulator).
#   The app delivered to Google Play (googlePlaytest, R8) is driven the same way: VOLT_PKG=fr.hexoria.volt, and the
#   scenario receiver of the debug build added (.github/workflows/volt-delivered-trip.yaml).
#   VOLT_PICK=B: guidance on the second route of the comparison, 10 km only. VOLT_OLD_APK: first run in that version, then
#   the APK installed over it.
#   VOLT_STORY=update: VOLT_OLD_APK guides, and the APK is installed over it during the trip.
#   VOLT_STORY=charge: the charging stop, played whole (charge-stop.sh). meal: leaves at 11:20, eats on the way.
#   restart: stopped after a charge with the destination kept, then started again (restart.sh).
#   thirsty: a car that uses more than planned, whose stops change after the charge; stopped, started, killed, resumed.
#   energy: to the charger and ten minutes after it, at real speed (charge-energy.sh). VOLT_START=100: 100 % at the start.
#   toll: the routes and their tolls (toll.sh). added: a charge accepted on the way, where none was planned.
#   drain: the battery down to 8 %; from 30 % or less, VOLT_PARK_S=30: 30 s at the first charger, no charge started.
#   VOLT_PHONE_DATA=<dir of phone_data.py>: the maps and packs of the destination are on the phone already; the first maps
#   still come from our server. VOLT_FRESH=<map>: that map of the destination must have been downloaded by the app.
#   VOLT_HURRY=yes: the route is asked for while the maps around the start still arrive.
#   chargers: the state of the chargers, service cut, silent, then old (chargers-state.sh).
#   live, swap: the states of our own server, with a fake one: how it fails, a charger that breaks down (live-chargers.sh).
#   arriving: the servers slowed down, so that maps around the start arrive during the guidance.
#   screens: position refused at the first start, then every row of the settings opened (settings_open.py).
#   reference: a reference trip and what goes wrong on every trip (reference.sh). VOLT_WHOLE=yes: to the arrival.
#   abroad: what the app says of a trip to a country it has no charger for.
#   spare: the level corrected upwards makes a planned charge useless (spare-charge.sh). VOLT_ANSWER=keep: it is kept.
#   kept: the second route chosen, a charge added on the way then removed: the same route, and a map that keeps up.
#   twice: the level corrected upwards then downwards during the guidance.
#   picked: a toll-free route chosen (VOLT_PICK=B), VOLT_TOWN added away from it, then the app killed.
#   short: VOLT_TOWN added with VOLT_LEVEL %, not enough for the way through it: said within seconds.
#   early: the level typed on the home screen 20 minutes before leaving, the app closed in between.
#   carried: the app closed on the way, opened again 5, 15 then 20 km further on.
#   retyped, other-car: closed on the way, and the level typed, or another car driven, while the route is calculated.
#   typed-first: the same, the level typed before the first position.
#   unanswered: « did you charge? » left without an answer for more than ten minutes of road.
#   unreached: VOLT_TOWN added without a network nor its map: the route of now goes on.
#   fewer: two charges left after one that ends full: one goes, the other stays.
#   unseen: positions good to 500 m only, then a charging stop gone by without a position.
#   learned: VOLT_OLD_APK has a car that learned, then the update: the garage opens and the car keeps it all.
#   guidance: an exit missed at 108 km/h along the real motorway, then parked close to the destination, not at it.
#   map: the chargers drawn on the map, one to confirm touched, the slow ones hidden (map-chargers.sh).
#   VOLT_CLOCK=1850: the phone is set to that hour first.
#   VOLT_FROM="lat lon", VOLT_DEST: another trip. VOLT_LANG: language of the app (fr-FR).
# Reports in $VOLT_OUT: summary.txt, drive.tsv, memory.tsv, screenshots, logcat.txt. Exit 0 when everything passed.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
APK="${1:?usage: trip.sh <apk> [none|thermal|electric]}"
CAR="${2:-none}"
case "$CAR" in
  none) QUERY="" ;;
  thermal) QUERY="renault clio 2026" ;;
  electric) QUERY="kona electric" ;;
  *) echo "Unknown car $CAR"; exit 2 ;;
esac
FROM="${VOLT_FROM:-49.8941 2.2957}" DEST="${VOLT_DEST:-Le Havre}"
mkdir -p "$VOLT_OUT"; : > "$VOLT_OUT/summary.txt"
printf 'moment\tpss_mb\n' > "$VOLT_OUT/memory.tsv"
export VOLT_OUT VOLT_PKG
MAESTRO=(maestro)
[ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
fail=0

say() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }
flow() { # flow <what it checks> <file> [KEY=value ...]
  local what=$1 file=$2 kv args=(); shift 2
  for kv in "$@"; do args+=(-e "$kv"); done
  local t0; t0=$(date +%s)
  if timeout --kill-after=15 900 "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/maestro" "${args[@]}" "$DIR/flows/$file" \
      >> "$VOLT_OUT/maestro.log" 2>&1; then say "PASS $what ($(( $(date +%s) - t0 )) s)"
  else
    say "FAIL $what (maestro.log)"; fail=1
    adb exec-out screencap -p > "$VOLT_OUT/failed-$(basename "$file" .yaml).png"
    return 1
  fi
}
drive() { python3 "$DIR/drive.py" "$@" || { fail=1; return 1; }; }
memory() {
  local mb; mb=$(adb shell dumpsys meminfo "$VOLT_PKG" | tr -d '\r' | awk '/TOTAL PSS:/ { printf "%d", $3 / 1024; exit }')
  printf '%s\t%s\n' "$1" "$mb" >> "$VOLT_OUT/memory.tsv"
}
pid() { adb shell pidof "$VOLT_PKG" | tr -d '\r'; }
once_said() { # once_said <regex> <line of the log> <broadcast ...>: sent as soon as the log says it after that line
  local what=$1 from=$2 extras; shift 2
  for _ in $(seq 1 1200); do tail -n "+$((from + 1))" "$VOLT_OUT/logcat.txt" | grep -aqE "$what" && break; sleep 0.1; done
  for extras in "$@"; do
    adb shell "am broadcast -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver $extras" < /dev/null >> "$VOLT_OUT/scenario.txt"
  done
}
open_app() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null; }
online() { # online <on|off>: waits until the phone really has a network, or none
  local state=off
  adb shell cmd connectivity airplane-mode "$([ "$1" = on ] && echo disable || echo enable)"
  for _ in $(seq 1 60); do
    adb shell dumpsys connectivity 2> /dev/null | grep -qE 'Active default network: [0-9]' && state=on || state=off
    [ "$state" = "$1" ] && return
    sleep 0.5
  done
  say "WARN the network is not $1 after 30 s"
}
# The weather and the wind the app counted on, by public places of the trip: apart from them a level cannot be explained.
weather() { # weather <name>
  adb exec-out "find /data/data/$VOLT_PKG -name volt_weather_cache.txt -exec cat {} +" > "$VOLT_OUT/weather-$1.txt" 2> /dev/null
}
finish() {
  "$DIR/gps.sh" stop
  weather end
  adb shell cmd connectivity airplane-mode disable > /dev/null 2>&1
  adb logcat -d -b crash > "$VOLT_OUT/crash.txt"
  # The crash buffer was once empty after a crash that the log of the trip held.
  grep -aE "Fatal signal .*\($VOLT_PKG\)|AndroidRuntime: Process: $VOLT_PKG," "$VOLT_OUT/logcat.txt" >> "$VOLT_OUT/crash.txt"
  if grep -aq "$VOLT_PKG" "$VOLT_OUT/crash.txt"; then say "FAIL crash during the trip (crash.txt)"; fail=1; else say "PASS no crash"; fi
  # An empty or cut log proves nothing: it must hold the start of the app and reach the end of the trip.
  adb shell log -t VoltTrip end-of-trip; sleep 2; kill "$LOGCAT" 2> /dev/null
  local anr late; anr=$(grep -c "ANR in $VOLT_PKG" "$VOLT_OUT/logcat.txt")
  if ! grep -q "$VOLT_PKG" "$VOLT_OUT/logcat.txt" || ! grep -q "VoltTrip: end-of-trip" "$VOLT_OUT/logcat.txt"; then
    say "FAIL no whole log: whether the app always answered is not known"; fail=1
  elif [ "$anr" != 0 ]; then say "FAIL the app stopped answering $anr times"; fail=1; else say "PASS always answering"; fi
  # More than a second without a frame. The CI emulator has no graphics card: a figure to compare, not a verdict.
  late=$(grep -oE 'Choreographer: Skipped [0-9]+ frames' "$VOLT_OUT/logcat.txt" | awk '$3 >= 60 { n++; if ($3 > top) top = $3 } END { printf "%d, the longest %.1f s", n, top / 60 }')
  say "INFO freezes over 1 s: $late"
  # The device allows 4096: they once piled up until the app closed, after an hour of guidance.
  say "INFO $(grep -aoE 'Vulkan memory blocks: [0-9]+ of [0-9]+' "$VOLT_OUT/logcat.txt" | sort -u -t: -k2 | paste -sd';' | sed 's/^$/no new level of Vulkan memory blocks/')"
  say "INFO memory: $(awk 'NR > 1 { printf "%s %s MB, ", $1, $2 }' "$VOLT_OUT/memory.tsv" | sed 's/, $//')"
  ! grep -q "^FAIL" "$VOLT_OUT/summary.txt" || fail=1
  say "TRIP $CAR RESULT $([ "$fail" = 0 ] && echo PASS || echo FAIL)"
  exit "$fail"
}

adb uninstall "$VOLT_PKG" > /dev/null 2>&1
# Before the log: becoming root cuts every connection, and drive.py reads the route as root.
adb root > /dev/null 2>&1; sleep 2; adb wait-for-device
adb logcat -b all -c
adb logcat -b main,system,crash -v threadtime > "$VOLT_OUT/logcat.txt" 2> /dev/null &
LOGCAT=$!
trap finish EXIT
# Without -g: Android asks for the permissions as it does on a phone.
timeout 300 adb install "${VOLT_OLD_APK:-$APK}" > /dev/null || { say "FAIL install"; fail=1; exit; }
adb shell cmd locale set-app-locales "$VOLT_PKG" --locales "${VOLT_LANG:-fr-FR}" > /dev/null
if [ -n "${VOLT_PHONE_DATA:-}" ]; then
  if python3 "$DIR/phone_data.py" push "$VOLT_PHONE_DATA"; then say "INFO maps of the destination put on the phone, not downloaded"
  else say "FAIL the maps could not be put on the phone"; fail=1; exit; fi
fi
"$DIR/gps.sh" start $FROM
open_app
if [ "${VOLT_STORY:-}" = screens ]; then
  # The map of a first start without a position is to look at: first-map.png.
  flow "first run, position refused" trip/first-run-refused.yaml || exit
  sleep 5; adb exec-out screencap -p > "$VOLT_OUT/first-map.png"
  python3 "$DIR/settings_open.py" || fail=1
  exit
fi
flow "first run ($CAR)" trip/first-run.yaml QUERY="$QUERY" || exit
memory first-run

version() { adb shell dumpsys package "$VOLT_PKG" | tr -d '\r' | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
maps() { adb shell find "/sdcard/Android/data/$VOLT_PKG/files" -name "'*.mwm'" -size +1000k 2> /dev/null | tr -d '\r' | sort; }
# The first maps, while the map is on screen: 34 MB at least.
t0=$(date +%s)
for _ in $(seq 1 100); do [ -n "$(maps)" ] && break; sleep 3; done
if [ -n "$(maps)" ]; then say "PASS first maps downloaded: $(maps | xargs -n1 basename | tr '\n' ' ')($(( $(date +%s) - t0 )) s)"
else say "FAIL no map downloaded after 5 min"; fail=1; fi
# With the maps of the destination already there nothing makes the trip wait for the ones around, and a map that arrived
# cancelled the route being worked out (seen on 30520596): the trip begins once they are all there, but with
# VOLT_HURRY=yes, which checks that very case.
if [ -n "${VOLT_PHONE_DATA:-}" ] && [ -z "${VOLT_HURRY:-}" ]; then
  for _ in $(seq 1 100); do grep -aq "DownloaderService: .*onDestroy" "$VOLT_OUT/logcat.txt" && break; sleep 3; done
  if grep -aq "DownloaderService: .*onDestroy" "$VOLT_OUT/logcat.txt"; then
    say "PASS maps around the start downloaded: $(grep -ac "Registering downloaded file: .* success: 1" "$VOLT_OUT/logcat.txt") ($(($(date +%s) - t0)) s)"
  else say "FAIL the maps around the start are still not there after 5 min"; fail=1; fi
fi

update() {
  local before was why
  before=$(maps); was=$(version)
  if why=$(timeout 300 adb install -r "$APK" 2>&1); then say "PASS update: version $was then $(version)"
  else say "FAIL update refused over $was: $(tail -1 <<< "$why")"; fail=1; exit; fi
  if [ "$(maps)" = "$before" ]; then say "PASS the maps are kept"; else say "FAIL maps lost by the update"; fail=1; fi
}
if [ "${VOLT_STORY:-}" = learned ]; then
  # A car that has learned in the version on the phone, then the update: the garage opens, the car and its drives stay.
  garage="/data/data/$VOLT_PKG/files/volt_garage.json"
  adb shell am force-stop "$VOLT_PKG"
  adb exec-out cat "$garage" | python3 "$DIR/learned_garage.py" teach > "$VOLT_OUT/garage-before.json"
  adb exec-in "cat > $garage" < "$VOLT_OUT/garage-before.json"
  open_app; sleep 20
  adb exec-out cat "$garage" > "$VOLT_OUT/garage-old.json"
  python3 "$DIR/learned_garage.py" check "$VOLT_OUT/garage-before.json" "$VOLT_OUT/garage-old.json" > /dev/null \
    || { say "FAIL the version before did not keep the car that learned: nothing is proven"; fail=1; exit; }
fi
if [ -n "${VOLT_OLD_APK:-}" ] && [ "${VOLT_STORY:-}" != update ]; then update; open_app; fi

if [ "${VOLT_STORY:-}" = learned ]; then flow "the garage opens with its car after the update" scenarios/garage-open.yaml CAR=Kona || exit; fi
if [ "${VOLT_STORY:-}" = chargers ]; then . "$DIR/chargers-state.sh"; exit; fi
if [ "${VOLT_STORY:-}" = live ] || [ "${VOLT_STORY:-}" = swap ]; then . "$DIR/live-chargers.sh"; exit; fi
if [ "${VOLT_STORY:-}" = map ]; then . "$DIR/map-chargers.sh"; exit; fi
if [ "${VOLT_STORY:-}" = abroad ]; then flow "a trip abroad: $DEST" scenarios/abroad.yaml DEST="$DEST" AT="$VOLT_AT" START="${VOLT_START:-}"; exit; fi
# What comes from the servers kept to a trickle: the speed of the emulator's own network setting changed nothing.
trickle() { # trickle <-I|-D>
  local t
  for t in iptables ip6tables; do
    adb shell "$t" "$1" INPUT -p tcp --sport 443 -j DROP
    adb shell "$t" "$1" INPUT -p tcp --sport 443 -m limit --limit 30/second --limit-burst 30 -j ACCEPT
  done
}
if [ "${VOLT_STORY:-}" = arriving ]; then
  # The map of the start first: without it there is no route to ask for.
  for _ in $(seq 1 100); do grep -aq "Registering downloaded file: France_Picardy_Somme Map ; success: 1" "$VOLT_OUT/logcat.txt" && break; sleep 1; done
  trickle -I
  if ! adb shell iptables -S INPUT | grep -q -- "--sport 443 -j DROP"; then say "FAIL the network could not be slowed down"; fail=1; exit; fi
fi
if [ "${VOLT_STORY:-}" = toll ]; then . "$DIR/toll.sh"; exit; fi
EAT=""
if [ "${VOLT_STORY:-}" = meal ]; then
  adb shell settings put global auto_time 0
  adb shell settings put global auto_time_zone 0
  adb shell cmd alarm set-timezone Europe/Paris > /dev/null # opening hours are read on the French clock
  [ "$(adb shell date +%Z | tr -d '\r')" = UTC ] && say "FAIL the phone is not on the French clock"
  adb shell date "$(adb shell date +%m%d | tr -d '\r')1120" > /dev/null
  EAT=yes
fi
if [ -n "${VOLT_CLOCK:-}" ]; then
  # The chargers open and the plan change with the hour: a fixed one plays the same case by day and by night.
  adb shell settings put global auto_time 0
  adb shell date "$(adb shell date +%m%d | tr -d '\r')$VOLT_CLOCK" > /dev/null
  say INFO "clock of the phone set to $(adb shell date +%R | tr -d '\r')"
fi
if [ "${VOLT_STORY:-}" = early ]; then
  # The level is typed 20 minutes before leaving, outside any trip, and the app is closed at once.
  flow "level typed on the home screen" scenarios/level-at-home.yaml LEVEL="${VOLT_START:?}" || exit
  adb shell am force-stop "$VOLT_PKG"; sleep 1200; open_app
  flow "home screen 20 minutes later" scenarios/level-still-at-home.yaml || exit
  flow "the trip prepared without giving the level" trip/start.yaml DEST="$DEST" TYPED="${VOLT_TYPED:-}" PICK=A EAT="" START="" PASS_LEVEL=yes || exit
else
  flow "search, map downloaded on the way, route, start" trip/start.yaml DEST="$DEST" TYPED="${VOLT_TYPED:-}" PICK="${VOLT_PICK:-A}" EAT="$EAT" START="${VOLT_START:-}" || exit
fi
downloaded() { grep -aqF "Registering downloaded file: $1 Map ; success: 1" "$VOLT_OUT/logcat.txt"; }
if [ -n "${VOLT_FRESH:-}" ]; then
  if downloaded "$VOLT_FRESH"; then say "PASS map of the destination downloaded by the app: $VOLT_FRESH"
  else say "FAIL $VOLT_FRESH was not downloaded by the app"; fail=1; fi
fi
for m in "${VOLT_PHONE_DATA:-/nowhere}"/maps/*/*.mwm; do
  [ -e "$m" ] || continue
  if downloaded "$(basename "$m" .mwm)"; then say "FAIL $(basename "$m") was on the phone and downloaded again"; fail=1; fi
done
if [ "${VOLT_HURRY:-}" = yes ]; then
  # A map registered between the start of a calculation and its end, the other routes included.
  during=$(awk '/CalculateRoute\(\): Calculating the route/ { on = 1 }
    /VoltNav alternatives:|Route calculation cancelled, elapsed/ { on = 0 }
    on && /Registering downloaded file: .* success: 1/ { n++ } END { print n + 0 }' "$VOLT_OUT/logcat.txt")
  if [ "$during" != 0 ]; then say "PASS route given although $during map(s) arrived while it was worked out"
  else say "FAIL no map arrived while the route was worked out: nothing is proven"; fail=1; fi
fi
if [ -n "$(find "$VOLT_OUT/maestro" -name 14-other-route-chosen.png)" ]; then
  say "PASS another route chosen$([ "${VOLT_PICK:-A}" = B ] || echo ", then the first one")"
else say "INFO no other route to choose from"; fi
memory guidance
"$DIR/guidance_look.sh" || fail=1
if [ "${VOLT_STORY:-}" = learned ]; then
  drive levels && drive go 10 && drive levels
  adb exec-out cat "$garage" > "$VOLT_OUT/garage-after.json"
  said=$(python3 "$DIR/learned_garage.py" check "$VOLT_OUT/garage-before.json" "$VOLT_OUT/garage-after.json") || fail=1
  say "$said"
  exit
fi
if [ "${VOLT_STORY:-}" = arriving ]; then
  registered() { grep -ac "Registering downloaded file: .* Map ; success: 1" "$VOLT_OUT/logcat.txt"; }
  before=$(registered)
  trickle -D
  drive go 5 || exit
  # Then at the speed of the road until one is there, 6 min at most.
  for _ in 1 2 3; do [ "$(registered)" -gt "$before" ] && break; drive go 3 || exit; sleep 60; done
  got=$(($(registered) - before))
  if [ "$got" -gt 0 ]; then say "PASS $got map(s) arrived during the guidance"
  else say "FAIL no map arrived during the guidance: nothing is proven"; fail=1; exit; fi
  drive go 10 && "$DIR/guidance_look.sh" || fail=1
  exit
fi
if [ "${VOLT_STORY:-}" = energy ]; then . "$DIR/charge-energy.sh"; exit; fi
if [ "${VOLT_STORY:-}" = drain ]; then
  drive levels
  # From a low level the fast drain would take it all at once: at the speed of the road then.
  if [ "${VOLT_START:-100}" -le 30 ]; then drive drain 8 36 "${VOLT_PARK_S:-0}"; else drive drain 8; fi
  say INFO "warnings searched: $(grep -aoE 'Search [A-Z]+: .*' "$VOLT_OUT/logcat.txt" | head -3 | tr '\n' ';')"
  exit
fi
if [ "${VOLT_STORY:-}" = update ]; then
  # Google Play updates the app during the guidance: the trip is offered again by the new version.
  # At the speed of the road: ten fast kilometres cost 13 points, told late.
  drive cruise 8 && drive levels && drive leave || exit
  sleep 40
  update
  flow "the trip is resumed after the update" interruptions/resume.yaml DEST="$DEST" || exit
  drive resumed && drive levels same && drive go 5
  exit
fi
if [ "${VOLT_STORY:-}" = added ]; then
  # Enough at the start for the whole trip, then the driver reads much less on the car: a charge is proposed.
  drive axis || exit
  flow "level corrected to 40 %" scenarios/level.yaml LEVEL=40 || exit
  flow "charge proposed on the way, added" scenarios/stop-added.yaml || exit
  drive added || exit
  # The map once stayed where the stop was added while the guidance went on: what it shows all along is kept.
  # With what each thread does, to tell a stuck map from a slow one.
  (n=0; while sleep 12; do
    n=$((n + 1)); adb exec-out screencap -p > "$VOLT_OUT/added-way-$n.png"
    case $n in 2 | 3 | 6)
      adb shell "top -H -b -n 1 -m 25 -p $(pid)" > "$VOLT_OUT/threads-$n.txt" 2>&1
      adb shell "debuggerd -b $(pid)" > "$VOLT_OUT/stacks-$n.txt" 2>&1 ;;
    esac
  done) & looks=$!
  drive charge 0
  kill "$looks" 2> /dev/null
  exit
fi
if [ "${VOLT_STORY:-}" = fewer ]; then
  # Two charges are left after this one, and it is left full: one of them is taken off, the other stays.
  drive plan && drive charge 0 && drive plan || exit
  [ "$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$VOLT_OUT/stops-before.json")" -ge 2 ] \
    || { say "FAIL fewer than two charges after this one: nothing is proven"; fail=1; exit; }
  flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
  flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL=100 STAYS=yes || exit
  drive onward 1 && drive fewer && drive levels && drive go 25 && drive charge 0
  exit
fi
if [ "${VOLT_STORY:-}" = kept ]; then
  # The route chosen is the second one: it stays the one guided once a charge is added to it, then removed, and the map
  # keeps up with the car each time, however slowly this emulator draws.
  moves() { python3 "$DIR/map_moves.py" 30 30 -- python3 "$DIR/drive.py" "$@" && "$DIR/guidance_look.sh" || fail=1; }
  [ -n "$(find "$VOLT_OUT/maestro" -name 14-other-route-chosen.png)" ] || { say "FAIL no other route: nothing is proven"; fail=1; exit; }
  drive axis || exit
  moves go 5
  flow "level corrected to 40 %" scenarios/level.yaml LEVEL=40 || exit
  flow "charge proposed on the way, added" scenarios/stop-added.yaml || exit
  # Left just after its route changed: the drawing starts again with the new one.
  adb shell input keyevent KEYCODE_HOME; sleep 20
  open_app
  flow "guidance back on the screen" interruptions/position-back.yaml
  "$DIR/guidance_look.sh" || fail=1
  drive kept 1
  moves go 4
  flow "level corrected to 97 %" scenarios/level.yaml LEVEL=97 || exit
  flow "the charge is told useless within a minute" scenarios/spare-asked.yaml || exit
  flow "the charge is removed" scenarios/spare-answer.yaml ANSWER="Remove the stop|Retirer l.arrêt" || exit
  drive kept 0
  moves go 15
  exit
fi
if [ "${VOLT_STORY:-}" = picked ]; then
  # The toll-free route chosen stays toll-free with a town added away from it, then once the app was killed.
  drive axis && drive noted chosen && drive go 5 || exit
  flow "a town away from the route added" scenarios/town-added.yaml TOWN="${VOLT_TOWN:?}" || exit
  # The guidance goes on while the way through the town is worked out.
  drive onward 1 || exit
  sleep 30; drive via 1; drive noted town
  if grep -aq "Stop added while driving" "$VOLT_OUT/logcat.txt"; then say "PASS the town is added without leaving the guidance"
  else say "FAIL the town is not added while driving"; fail=1; fi
  adb root > /dev/null 2>&1; adb wait-for-device
  sleep 40; killed=$(pid); adb shell kill -9 "$killed"
  for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
  flow "the trip is resumed after the process was killed" interruptions/resume.yaml DEST="$DEST" || exit
  drive noted resumed && drive go 5
  exit
fi
if [ "${VOLT_STORY:-}" = early ]; then
  # Ten kilometres and more than three minutes: a level given too long ago was lost after two.
  drive drain $((${VOLT_START:?} - 6)) 36
  exit
fi
if [ "${VOLT_STORY:-}" = carried ]; then
  # The app is closed on the way and the car drives on: what it used meanwhile is counted once the trip is resumed.
  VOLT_REAL=yes drive go 5 && drive levels || exit
  for km in ${VOLT_KM:-5 15 20}; do
    drive carried "$km" || exit
    open_app
    flow "the trip is resumed $km km further on" interruptions/resume.yaml DEST="$DEST" PASS_LEVEL=yes || exit
    drive fallen
  done
  exit
fi
case "${VOLT_STORY:-}" in retyped | typed-first | other-car)
  # Closed on the way, opened again further on; while the route is calculated, the driver types the level, or looks at
  # another car and comes back: the way driven before is not taken off a level typed since, nor any other car's.
  VOLT_REAL=yes drive go 5 && drive levels && drive carried "${VOLT_KM:-15}" || exit
  opened=$(wc -l < "$VOLT_OUT/logcat.txt")
  before="route built" asked=yes
  case "$VOLT_STORY" in
    retyped) once_said "Calculating the route" "$opened" "--ei level 70" & changing=$! ;;
    typed-first) once_said "Start proc.*$VOLT_PKG" "$opened" "--ei level 70" & changing=$!; before="position 1 after the start" ;;
    other-car) asked=no
      once_said "Calculating the route" "$opened" "--es car openev:peugeot/e_208/2024/e_208 --ei level 40" "--es car back" & changing=$! ;;
  esac
  open_app
  flow "the trip is resumed" interruptions/resume.yaml DEST="$DEST" PASS_LEVEL="$asked" || exit
  wait "$changing"
  python3 "$DIR/route_race.py" "$VOLT_OUT/logcat.txt" "$opened" "$before" | tee -a "$VOLT_OUT/summary.txt" | grep -q '^PASS' || fail=1
  if [ "$VOLT_STORY" = other-car ]; then drive own 40; else drive typed 70; fi
  drive go 5; drive levels
  exit ;;
esac
if [ "${VOLT_STORY:-}" = unanswered ]; then
  drive levels
  drive unanswered 3 330
  flow "the question of the charge still waits" scenarios/after-charge-asked.yaml || fail=1
  exit
fi
if [ "${VOLT_STORY:-}" = short ]; then
  # Just enough for the trip, then a town that asks for more: the new route is checked at once, not minutes later.
  drive go 5 || exit
  flow "level corrected to ${VOLT_LEVEL:?} %" scenarios/level.yaml LEVEL="$VOLT_LEVEL" || exit
  drive levels
  flow "a town away from the route added" scenarios/town-added.yaml TOWN="${VOLT_TOWN:?}" || exit
  flow "a battery too short is said on the new route" scenarios/gap-said.yaml || fail=1
  drive onward 1 || exit
  drive steady 5
  flow "the battery is still told too short" scenarios/gap-said.yaml || fail=1
  python3 "$DIR/gap_log.py" "$VOLT_OUT/logcat.txt" 15 | tee -a "$VOLT_OUT/summary.txt" | grep -q '^PASS' || fail=1
  drive levels
  exit
fi
if [ "${VOLT_STORY:-}" = unreached ]; then
  # Without a network, a town on a map the phone does not have: no way through it, and the guidance never stops.
  drive go 5 && drive axis || exit
  online off || { say "FAIL the network is still there"; fail=1; exit; }
  flow "a town no map leads to added" scenarios/town-added.yaml TOWN="${VOLT_TOWN:?}" || exit
  drive onward 2 || exit
  if grep -aq "Stop not added after 0 of 1" "$VOLT_OUT/logcat.txt"; then say "PASS the stop that no route reaches is refused"
  else say "FAIL nothing says that the stop is not added"; fail=1; fi
  drive kept 0 && drive go 5
  online on
  exit
fi
if [ "${VOLT_STORY:-}" = unseen ]; then
  drive plan && drive go 5 || exit
  "$DIR/gps.sh" silence
  drive vague 100 & vague=$!
  flow "position lost is said although vague ones come" interruptions/position-lost.yaml
  wait "$vague" || fail=1
  "$DIR/gps.sh" start $(cut -d' ' -f1,2 "${VOLT_GPS_STATE:-$HOME/voltnav-test/gps-${ANDROID_SERIAL:-default}}/pos")
  flow "guidance goes on when the position is back" interruptions/position-back.yaml || exit
  drive beyond && drive go 5
  exit
fi
if [ "${VOLT_STORY:-}" = twice ]; then
  # The driver reads more on the car, then less: back at the first level everything is told as at first, then it goes down.
  drive levels || exit
  cp "$VOLT_OUT/levels-before.json" "$VOLT_OUT/levels-first.json"
  flow "level corrected, 8 points more" scenarios/level.yaml DROP=-8 || exit
  drive levels higher
  flow "level corrected, 8 points less" scenarios/level.yaml DROP=8 || exit
  drive levels lower
  cp "$VOLT_OUT/levels-first.json" "$VOLT_OUT/levels-before.json"
  drive levels same
  drive go 5
  drive levels
  flow "level corrected, 12 points less" scenarios/level.yaml DROP=12 || exit
  drive levels lower
  drive go 5 && "$DIR/guidance_look.sh" || fail=1
  exit
fi
if [ "${VOLT_STORY:-}" = restart ] || [ "${VOLT_STORY:-}" = thirsty ]; then . "$DIR/restart.sh"; exit; fi
if [ "${VOLT_STORY:-}" = reference ]; then . "$DIR/reference.sh"; exit; fi
if [ "${VOLT_STORY:-}" = spare ]; then . "$DIR/spare-charge.sh"; exit; fi
if [ "${VOLT_STORY:-}" = guidance ]; then
  # The shaders of a pull request run here in Vulkan, on a software one: a pack that does not match the code stops the app.
  if grep -aq "Api = Vulkan" "$VOLT_OUT/logcat.txt"; then say "PASS the map is drawn with Vulkan"
  else say "FAIL the map is not drawn with Vulkan: nothing is proven"; fail=1; fi
  drive go 5 || exit
  adb exec-out screencap -p > "$VOLT_OUT/car-day.png"
  adb shell cmd uimode night yes; sleep 5
  drive go 5 && adb exec-out screencap -p > "$VOLT_OUT/car-night.png"
  adb shell cmd uimode night no; sleep 5
  drive miss road
  drive near && flow "back to the map after the arrival" trip/after.yaml
  exit
fi
if [ "${VOLT_STORY:-}" = charge ]; then . "$DIR/charge-stop.sh"; exit; fi
if [ "${VOLT_STORY:-}" = meal ]; then drive via 1 && drive go 25; exit; fi
if [ "${VOLT_PICK:-A}" = B ]; then
  drive go 10 && flow "guidance on the route chosen" interruptions/position-back.yaml
  exit
fi

drive exit || exit
memory exit
online off
drive go 15 && flow "guidance without a network" interruptions/position-back.yaml
online on
adb shell input keyevent KEYCODE_HOME
drive go 5
open_app
flow "guidance back on the screen" interruptions/position-back.yaml

drive leave || exit
# SIGKILL, as Android does when it needs memory: a force-stop would also cancel services and alarms.
adb root > /dev/null 2>&1; adb wait-for-device
killed=$(pid); adb shell kill -9 "$killed"
for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
flow "the trip is resumed after the process was killed" interruptions/resume.yaml DEST="$DEST" || exit
drive resumed
adb shell cmd uimode night yes
drive go 10 && adb exec-out screencap -p > "$VOLT_OUT/night.png"
adb shell cmd uimode night no
drive miss || exit
memory new-route
drive arrive
memory arrival
flow "back to the map after the arrival" trip/after.yaml
[ "$CAR" = none ] && flow "searches at the destination" trip/searches.yaml DEST="$DEST"
