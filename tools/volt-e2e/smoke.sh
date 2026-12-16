#!/usr/bin/env bash
# Level 1, start smoke test of a VoltNav APK on a running emulator or device (adb only, no Maestro).
#   smoke.sh <apk> [--from <older apk>] [--lifecycle]
# Without --from: fresh install. With --from: installs the older APK, starts it, then updates in place.
# Checks: first start and cold start reach the map screen, the map engine renders, the process stays
# alive. --lifecycle (level 2) adds warm start, rotation, background and resume.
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
map_or_gone() { gone || { on_map && map_drawn; }; }
not_on_top() { ! top | grep -q "$VOLT_PKG/"; }

# Launches the app, waits for the map (or the death of the process), then checks it stays alive.
start_app() {
  local what=$1 t t0 tmap
  t0=$(ms)
  t=$(adb shell am start -W -n "$VOLT_PKG/$VOLT_LAUNCHER" 2>&1 | tr -d '\r' | grep -E '^TotalTime:' | tr -d ' ')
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
  local out; out=$(VOLT_ADB_TIMEOUT_S=300 adb install -r -g "$1" 2>&1 | tail -1)
  [ "$out" = Success ] || { fail "install $(basename "$1"): $out"; return 1; }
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
  stop_app; clear_logs
  step update-install install_apk "$APK" || exit
  step update-first-start start_app update-first-start || exit
else
  step install install_apk "$APK" || exit
  step first-start start_app first-start || exit
fi

stop_app
step cold-start start_app cold-start || exit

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
