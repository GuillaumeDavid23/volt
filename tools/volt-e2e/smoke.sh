#!/usr/bin/env bash
# Level 1, start smoke test of a VoltNav APK on a running emulator or device (adb only, no Maestro).
#   smoke.sh <apk> [--from <older apk>] [--lifecycle]
# Without --from: fresh install. With --from: installs the older APK, starts it, then updates in place.
# Checks: first start and cold start reach the map screen, the map engine renders, the process stays
# alive. With --from, the driver's data must survive the update: a marker setting and file, the name typed
# for a vehicle of the garage, every saved setting and data file of the older version (upgrade-data.txt;
# a removal a migration makes on purpose goes in upgrade-allowed-losses.txt). --lifecycle (level 2) adds warm start, rotation, background and resume.
# Fails on a dead process, a map never shown, a crash (Java or native), an ANR on a native ABI,
# or any step over its time limit. Writes screenshots, logcat, crash buffer, timings.tsv and
# summary.txt to $VOLT_OUT. Exit code 0 = pass.
set -uo pipefail
. "$(dirname "$0")/env.sh"

# Hard limit for the whole run: a stuck adb or emulator can never block a CI job or a terminal.
if [ -z "${VOLT_WATCHDOG:-}" ]; then
  VOLT_WATCHDOG=1 exec timeout --kill-after=10 "${VOLT_MAX_S:-600}" "$0" "$@"
fi

APK=""; FROM=""; LIFECYCLE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --from) FROM="${2:?--from needs an APK}"; shift 2 ;;
    --lifecycle) LIFECYCLE=1; shift ;;
    *) APK="$1"; shift ;;
  esac
done
[ -n "$APK" ] || { echo "usage: smoke.sh <apk> [--from <older apk>] [--lifecycle]"; exit 2; }
STAY_S="${VOLT_STAY_S:-10}"                 # the app must stay alive this long after the map shows
MAIN_TIMEOUT_S="${VOLT_MAIN_TIMEOUT_S:-90}" # splash + first-run data unpacking on a slow CI emulator
BG_S="${VOLT_BG_S:-30}"                     # time in background before resuming (--lifecycle)
mkdir -p "$VOLT_OUT"; : > "$VOLT_OUT/summary.txt"; : > "$VOLT_OUT/start-times.txt"
printf 'step\tseconds\tresult\n' > "$VOLT_OUT/timings.tsv"
FAILED=0

# Every adb call has a time limit (installing a 200 MB APK on a CI emulator can take a while).
adb() { timeout "${VOLT_ADB_TIMEOUT_S:-120}" adb "$@"; }
log() {
  echo "$*" | tee -a "$VOLT_OUT/summary.txt"
  # On GitHub Actions a warning (ANR under ARM translation) is also annotated on the run and the PR.
  if [ -n "${GITHUB_ACTIONS:-}" ]; then case "$*" in WARN*) echo "::warning title=VoltNav smoke::$*" ;; esac; fi
}
fail() { log "FAIL $*"; FAILED=1; }
shot() { adb exec-out screencap -p > "$VOLT_OUT/$1.png" 2>/dev/null || true; }
pid() { adb shell pidof "$VOLT_PKG" 2>/dev/null | tr -d '\r'; }
top() { adb shell dumpsys activity activities 2>/dev/null | grep -m1 topResumedActivity | tr -d '\r'; }
ms() { echo $(( $(date +%s%N) / 1000000 )); }

# wait_for <seconds> <command...>: polls every 0.3 s, returns 1 at the time limit.
wait_for() {
  local end=$(( $(ms) + $1 * 1000 )); shift
  until "$@"; do
    [ "$(ms)" -gt "$end" ] && return 1
    sleep 0.3
  done
}

# step <name> <command...>: runs one step, records its duration and result.
step() {
  local name=$1 t0 dt r; shift
  t0=$(ms)
  "$@"; r=$?
  dt=$(( $(ms) - t0 )); dt="$((dt / 1000)).$(( dt % 1000 / 100 ))"
  printf '%s\t%s\t%s\n' "$name" "$dt" "$([ $r = 0 ] && echo pass || echo fail)" >> "$VOLT_OUT/timings.tsv"
  [ $r = 0 ] && log "PASS $name (${dt}s)"
  return $r
}

# Java or native crash of our package since the last logcat -c. Prints the evidence.
crashed() {
  local c
  # Only crashes of the app: a native tombstone names it (">>> pkg <<<"), a Java one too ("Process: pkg").
  # Other processes crash on the emulator too (Bluetooth stack under netsim).
  c=$(adb logcat -d -b crash 2>/dev/null)
  grep -q "$VOLT_PKG" <<< "$c" || return 1
  grep -E "$VOLT_PKG|Abort message|Fatal signal" <<< "$c" | head -20
}

# The APK runs through ARM translation when the device's first ABI is not in the APK (arm64 APK on an
# x86_64 emulator). Native code is then several times slower: the core init that upstream runs on the
# main thread in SplashActivity takes ~6 s, so Android logs an ANR the phone does not get. Under
# translation an ANR is a warning with its trace kept; on a native ABI it fails the test.
DEVICE_ABI=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
APK_ABIS=$(python3 -c 'import sys,zipfile; print(" ".join(sorted({n.split("/")[1] for n in zipfile.ZipFile(sys.argv[1]).namelist() if n.startswith("lib/") and n.count("/")>=2})))' "$APK")
TRANSLATED=0; [ -n "$APK_ABIS" ] && ! grep -qw -- "$DEVICE_ABI" <<< "$APK_ABIS" && TRANSLATED=1
ANR_SEEN=0

new_anr() {
  local n; n=$(adb logcat -d -b main,system 2>/dev/null | grep -c "ANR in $VOLT_PKG")
  [ "$n" -gt "$ANR_SEEN" ] || return 1
  adb logcat -d -b main,system 2>/dev/null | grep -A3 "ANR in $VOLT_PKG" | tail -4
  # Traces need root: available on emulator userdebug images, skipped on a phone.
  if adb root >/dev/null 2>&1; then
    adb wait-for-device
    for f in $(adb shell ls /data/anr 2>/dev/null | tr -d '\r' | grep '^anr_'); do
      adb shell cat "/data/anr/$f" > "$VOLT_OUT/$f.txt" 2>/dev/null
    done
  fi
  return 0
}

# Crash and ANR check, then STAY_S seconds during which the same process must stay alive.
other_pid() { [ "$(pid)" != "$1" ]; }
stays_alive() {
  local what=$1 p0 ev
  p0=$(pid)
  [ -n "$p0" ] && wait_for "$STAY_S" other_pid "$p0" && fail "$what: process gone or restarted within ${STAY_S}s"
  if ev=$(crashed); then fail "$what: crash"; echo "$ev" | tee -a "$VOLT_OUT/summary.txt"; return 1; fi
  [ "$FAILED" = 1 ] && return 1
  if new_anr > "$VOLT_OUT/.anr"; then
    ANR_SEEN=$(adb logcat -d -b main,system 2>/dev/null | grep -c "ANR in $VOLT_PKG")
    ev=$(cat "$VOLT_OUT/.anr")
    if [ "$TRANSLATED" = 1 ]; then log "WARN $what: ANR under ARM translation ($APK_ABIS on $DEVICE_ABI)"
    else fail "$what: ANR"; fi
    echo "$ev" | tee -a "$VOLT_OUT/summary.txt"
    [ "$TRANSLATED" = 1 ] || return 1
  fi
  return 0
}

on_map() { top | grep -q "$VOLT_PKG/$VOLT_MAIN"; }
# The drape engine of this process logs its renderer once the map surface exists: the map is being drawn.
map_drawn() {
  local p; p=$(pid)
  [ -n "$p" ] && adb logcat -d -b main --pid="$p" 2>/dev/null | grep -q "support_manager.cpp.*Init(): Renderer"
}
gone() { [ -z "$(pid)" ]; }
# Centre of the view with this id on the screen shown now, "x y"; nothing when it is not there.
view_centre() {
  adb exec-out uiautomator dump /dev/tty 2>/dev/null | python3 -c '
import re, sys
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if f"resource-id=\"{sys.argv[1]}\"" in node:
        x1, y1, x2, y2 = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
' "${2:-$VOLT_PKG}:id/$1"
}
# Under ARM translation the app often stops responding while it starts, and the system's dialog then takes every tap and
# Back: "Wait" is pressed, as a person would. new_anr still finds the ANR in the log. The setting hide_error_dialogs is
# no way out: without a dialog to show, Android kills the app.
anr_dialog() { adb shell dumpsys window windows 2>/dev/null | grep -q "Application Not Responding: $VOLT_PKG"; }
wait_on_anr_dialog() {
  anr_dialog || return 0
  local at; at=$(view_centre aerr_wait android)
  [ -n "$at" ] || return 0
  log "not responding dialog: Wait pressed"
  adb shell input tap $at
}
# The first run comes before the map of a new install (VoltFirstRunActivity). Nothing is needed to navigate: the main
# button leaves the first screen, which has no back button, and the second one passes the vehicle and the maps.
FIRST_RUN_PRESSES=0
pass_first_run() {
  top | grep -q "$VOLT_PKG/.*VoltFirstRunActivity" || return 0
  local button=volt_first_run_main at
  [ -n "$(view_centre volt_first_run_back)" ] && button=volt_first_run_second
  at=$(view_centre "$button")
  [ -n "$at" ] || return 0
  FIRST_RUN_PRESSES=$((FIRST_RUN_PRESSES + 1))
  shot "first-run-$FIRST_RUN_PRESSES"
  log "first run: $button pressed"
  adb shell input tap $at
  sleep 2 # the next screen, before its buttons are read
}
# APKs older than 6.1 have none.
has_first_run() {
  python3 -c 'import sys,zipfile; z=zipfile.ZipFile(sys.argv[1]); sys.exit(not any(b"/VoltFirstRunActivity;" in z.read(n) for n in z.namelist() if n.endswith(".dex")))' "$APK"
}
# Before Alpha 6.1, the tester presentation opened once over the map of a new install: Back must lead to the map.
# A slow emulator names it on top seconds before its window exists, and drops a Back sent meanwhile: up to 3, 10 s apart.
WELCOMED=0
WELCOME_BACK_MS=0
leave_welcome() {
  [ "$WELCOMED" -lt 3 ] && [ $(( $(ms) - WELCOME_BACK_MS )) -ge 10000 ] &&
    top | grep -q "$VOLT_PKG/.*VoltTesterActivity" || return 0
  WELCOMED=$((WELCOMED + 1))
  WELCOME_BACK_MS=$(ms)
  shot tester-welcome
  log "tester presentation shown, Back sent ($WELCOMED)"
  adb shell input keyevent KEYCODE_BACK
}
# The dialog must have left as well: Home pressed over it closes it, and Android then kills the app ("user request after
# error"), which the next step would take for a crash.
map_or_gone() { gone || { wait_on_anr_dialog; pass_first_run; leave_welcome; on_map && map_drawn && ! anr_dialog; }; }
not_on_top() { ! top | grep -q "$VOLT_PKG/"; }

# Launches the app as its icon does (without MAIN, a new install skips the first run), waits for the map (or the death
# of the process), then checks it stays alive.
start_app() {
  local what=$1 t t0 tmap
  t0=$(ms)
  t=$(adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" 2>&1 | tr -d '\r' | grep -E '^TotalTime:' | tr -d ' ')
  wait_for "$MAIN_TIMEOUT_S" map_or_gone
  tmap=$(( $(ms) - t0 ))
  shot "$what"
  if gone; then fail "$what: process gone after the splash ($t)"; crashed | tee -a "$VOLT_OUT/summary.txt"; return 1; fi
  on_map || { fail "$what: map screen not reached in ${MAIN_TIMEOUT_S}s ($(top))"; return 1; }
  map_drawn || { fail "$what: map engine never started rendering"; return 1; }
  stays_alive "$what" || return 1
  printf '%s\tmap_drawn_ms=%s\tam_start_%s\n' "$what" "$tmap" "${t:-TotalTime:n/a}" >> "$VOLT_OUT/start-times.txt"
}

install_apk() {
  # -g grants runtime permissions: the location dialog would otherwise sit on top of the map.
  # adb may end with a blank line: keep the last non-empty one, which carries the failure reason.
  local out; out=$(VOLT_ADB_TIMEOUT_S=300 adb install -r -g "$1" 2>&1 | tr -d '\r' | grep -v '^[[:space:]]*$' | tail -1)
  [ "$out" = Success ] || { fail "install $(basename "$1"): $out"; return 1; }
}

# --- Driver's data across an update (--from) -------------------------------------------------------------
PREFS="shared_prefs/${VOLT_PKG}_preferences.xml"
PROBE_NAME="Sonde mise a niveau"
# Runs a shell script as the app (debuggable APK). The script goes through stdin: any quoting is kept.
as_app() { printf '%s\n' "$1" | adb shell "run-as $VOLT_PKG sh" 2>/dev/null | tr -d '\r'; }
# What a driver would lose: saved settings (keys), data files (Volt files, databases), garage vehicles.
data_inventory() {
  as_app "find files shared_prefs databases -maxdepth 1 -type f 2>/dev/null" \
    | grep -E '^(shared_prefs/.*\.xml|databases/[^/]*\.db|files/[^/]*\.(json|kml|kmb|kmz|gpx|txt))$' \
    | sed 's/^/file /'
  as_app "cat $PREFS" | grep -oE ' name="[^"]+"' | sed 's/ name="\(.*\)"/pref \1/'
  as_app "cat files/volt_garage.json" | grep -oE '"id":"[^"]*"' | sed 's/"id":"\(.*\)"/vehicle \1/'
}
seed_user_data() {
  # A setting the app does not know, a data file and, when the older version has a garage, a vehicle name typed
  # by the driver: none of them may change.
  as_app "[ -f $PREFS ] || printf '<map>\\n</map>\\n' > $PREFS; sed -i 's#</map>#<string name=\"volt_upgrade_probe\">kept</string></map>#' $PREFS"
  as_app "echo kept > files/volt_upgrade_probe.txt"
  local g="$VOLT_OUT/garage-before.json"
  as_app "cat files/volt_garage.json" > "$g"
  if grep -q '"name":"' "$g"; then
    sed -i "0,/\"name\":\"[^\"]*\"/s//\"name\":\"$PROBE_NAME\"/" "$g"
  elif grep -q '"vehicles":\[\]' "$g"; then
    # Fresh install: the garage is empty, the driver adds a car (format version 1 of GarageFile).
    sed -i "s/\"vehicles\":\[\]/\"vehicles\":[{\"id\":\"volt-upgrade-probe\",\"name\":\"$PROBE_NAME\",\"powertrain\":\"ELECTRIC\"}]/" "$g"
  fi
  grep -q "\"name\":\"$PROBE_NAME\"" "$g" \
    && adb shell "run-as $VOLT_PKG sh -c 'cat > files/volt_garage.json'" < "$g"
  data_inventory | sort -u > "$VOLT_OUT/data-before.txt"
  log "data seeded: $(wc -l < "$VOLT_OUT/data-before.txt") items (settings, files, vehicles)"
}
check_user_data() {
  data_inventory | sort -u > "$VOLT_OUT/data-after.txt"
  local allowed="$(dirname "$0")/upgrade-allowed-losses.txt" lost
  lost=$(comm -23 "$VOLT_OUT/data-before.txt" "$VOLT_OUT/data-after.txt" \
    | grep -vxEf <(grep -vE '^(#|$)' "$allowed" 2>/dev/null || echo '^$') || true)
  { echo "# before → after: lost (-) and new (+)"; diff "$VOLT_OUT/data-before.txt" "$VOLT_OUT/data-after.txt"; } \
    > "$VOLT_OUT/upgrade-data.txt"
  [ -z "$lost" ] || { fail "data lost by the update: $(echo $lost)"; return 1; }
  [ "$(as_app "cat files/volt_upgrade_probe.txt")" = kept ] || { fail "marker file lost by the update"; return 1; }
  as_app "cat $PREFS" | grep -q 'name="volt_upgrade_probe">kept<' || { fail "marker setting lost by the update"; return 1; }
  if grep -q "\"name\":\"$PROBE_NAME\"" "$VOLT_OUT/garage-before.json" 2>/dev/null; then
    as_app "cat files/volt_garage.json" | grep -q "\"name\":\"$PROBE_NAME\"" \
      || { fail "garage: the vehicle name typed before the update is gone"; return 1; }
  fi
}

clear_logs() { adb logcat -b all -c; ANR_SEEN=0; }
stop_app() { adb shell am force-stop "$VOLT_PKG"; }
go_home() { adb shell input keyevent KEYCODE_HOME && wait_for 10 not_on_top; }
rotation_is() { adb shell dumpsys window displays 2>/dev/null | grep -q "mRotation=$1 "; }
rotate() {
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation "$1"
  wait_for 10 rotation_is "$1" || { fail "rotation $1 not applied"; return 1; }
  wait_for 10 on_map || { fail "map screen gone after rotation $1"; return 1; }
  stays_alive "rotation $1"
}
background() { go_home && sleep "$BG_S"; }  # fixed on purpose: time spent in background

finish() {
  adb logcat -d -b all -v threadtime > "$VOLT_OUT/logcat.txt" 2>/dev/null
  adb logcat -d -b crash > "$VOLT_OUT/crash.txt" 2>/dev/null
  adb shell dumpsys package "$VOLT_PKG" 2>/dev/null | grep -E 'versionName|versionCode|lastUpdateTime' > "$VOLT_OUT/package.txt"
  # Renderer actually used (OpenGL ES or Vulkan, and which driver), as logged by the drape engine.
  grep -E 'support_manager.cpp.*Init\(\): Renderer' "$VOLT_OUT/logcat.txt" | sed 's/.*Renderer = /Renderer = /' | sort -u > "$VOLT_OUT/renderer.txt"
  adb shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
  [ "$FAILED" = 0 ] && log "RESULT PASS" || log "RESULT FAIL"
  column -t "$VOLT_OUT/timings.tsv" 2>/dev/null || cat "$VOLT_OUT/timings.tsv"
  echo "Artifacts: $VOLT_OUT"
  exit "$FAILED"
}
trap finish EXIT

log "VoltNav smoke $(date -u +%FT%TZ) apk=$(basename "$APK") abi=$APK_ABIS from=${FROM:+$(basename "$FROM")} device=$(adb shell getprop ro.product.model | tr -d '\r') android=$(adb shell getprop ro.build.version.release | tr -d '\r') translated=$TRANSLATED"
adb uninstall "$VOLT_PKG" >/dev/null 2>&1 || true
# Old ANR traces would be copied with this run's (emulator only: needs root).
adb root >/dev/null 2>&1 && adb wait-for-device && adb shell 'rm -f /data/anr/*' 2>/dev/null
clear_logs

if [ -n "$FROM" ]; then
  step install-old-version install_apk "$FROM" || exit
  step old-version-start start_app old-version-start || exit
  stop_app
  step seed-data seed_user_data || exit
  clear_logs
  step update-install install_apk "$APK" || exit
  step update-first-start start_app update-first-start || exit
else
  step install install_apk "$APK" || exit
  step first-start start_app first-start || exit
  # A new install that opens the map directly means that this test, or the app, went around the first run.
  if [ "$FIRST_RUN_PRESSES" = 0 ] && has_first_run; then fail "first-start: the first run never showed"; exit; fi
fi

stop_app
step cold-start start_app cold-start || exit
if [ -n "$FROM" ]; then
  stop_app
  step data-kept check_user_data || exit
fi

if [ "$LIFECYCLE" = 1 ]; then
  step go-home go_home || exit
  step warm-start start_app warm-start || exit
  step landscape rotate 1 || exit
  shot landscape
  step portrait rotate 0 || exit
  shot portrait
  step background background || exit
  step resume start_app resume || exit
fi
