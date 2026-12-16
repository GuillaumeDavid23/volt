#!/usr/bin/env bash
# Start smoke test of a VoltNav APK on a running emulator or device (adb only, no Maestro).
#   smoke.sh <apk> [--from <older apk>]
# Without --from: fresh install. With --from: installs the older APK, starts it, then updates in place.
# Steps: cold start, stays open after the splash, warm start, rotation, background and resume.
# Fails on a dead process, a main screen never reached, a crash (Java or native) or an ANR.
# Writes screenshots, logcat, crash buffer and summary.txt to $VOLT_OUT. Exit code 0 = pass.
set -uo pipefail
. "$(dirname "$0")/env.sh"

APK="${1:?usage: smoke.sh <apk> [--from <older apk>]}"
FROM=""; [ "${2:-}" = --from ] && FROM="${3:?--from needs an APK}"
STAY_S="${VOLT_STAY_S:-20}"        # how long the app must stay alive after each start
MAIN_TIMEOUT_S="${VOLT_MAIN_TIMEOUT_S:-90}"  # splash + first-run data unpacking on a slow CI emulator
mkdir -p "$VOLT_OUT"; : > "$VOLT_OUT/summary.txt"
FAILED=0

log() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }
fail() { log "FAIL $*"; FAILED=1; }
shot() { adb exec-out screencap -p > "$VOLT_OUT/$1.png" 2>/dev/null || true; }
pid() { adb shell pidof "$VOLT_PKG" 2>/dev/null | tr -d '\r'; }
resumed() { adb shell dumpsys activity activities 2>/dev/null | grep -m1 topResumedActivity | tr -d '\r'; }

# Java or native crash of our package since the last logcat -c. Prints the evidence, returns 0 if found.
crashed() {
  local c
  c=$(adb logcat -d -b crash 2>/dev/null | grep -E "$VOLT_PKG|Abort message|Fatal signal" | head -20)
  [ -n "$c" ] && { echo "$c"; return 0; }
  return 1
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
  ANR_SEEN=$n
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

# The process must still be there every second for STAY_S seconds, with no crash or ANR logged.
stays_alive() {
  local step=$1 p0 p ev
  p0=$(pid)
  for _ in $(seq 1 "$STAY_S"); do
    p=$(pid)
    if [ -z "$p" ]; then fail "$step: process gone"; return 1; fi
    [ "$p" != "$p0" ] && { fail "$step: process restarted ($p0 -> $p)"; return 1; }
    sleep 1
  done
  if ev=$(crashed); then fail "$step: crash"; echo "$ev" | tee -a "$VOLT_OUT/summary.txt"; return 1; fi
  if new_anr > "$VOLT_OUT/.anr"; then
    ev=$(cat "$VOLT_OUT/.anr")
    if [ "$TRANSLATED" = 1 ]; then log "WARN $step: ANR under ARM translation ($APK_ABIS on $DEVICE_ABI)"
    else fail "$step: ANR"; fi
    echo "$ev" | tee -a "$VOLT_OUT/summary.txt"
    [ "$TRANSLATED" = 1 ] || return 1
  fi
  return 0
}

# Launches the app and waits until the main map activity is resumed, then checks it stays alive.
start_and_check() {
  local step=$1 t
  t=$(adb shell am start -W -n "$VOLT_PKG/$VOLT_LAUNCHER" 2>&1 | tr -d '\r' | grep -E '^(TotalTime|WaitTime):' | tr '\n' ' ')
  for _ in $(seq 1 "$MAIN_TIMEOUT_S"); do
    resumed | grep -q "$VOLT_PKG/$VOLT_MAIN" && break
    [ -z "$(pid)" ] && break
    sleep 1
  done
  shot "$step"
  if [ -z "$(pid)" ]; then fail "$step: process gone after the splash ($t)"; crashed | tee -a "$VOLT_OUT/summary.txt"; return 1; fi
  if ! resumed | grep -q "$VOLT_PKG/$VOLT_MAIN"; then fail "$step: main screen not reached in ${MAIN_TIMEOUT_S}s ($(resumed))"; return 1; fi
  stays_alive "$step" || return 1
  shot "$step-after-${STAY_S}s"
  log "PASS $step ($t)"
}

install() {
  # -g grants runtime permissions: the location dialog would otherwise sit on top of the map.
  local out; out=$(adb install -r -g "$1" 2>&1 | tail -1)
  [ "$out" = Success ] || { fail "install $(basename "$1"): $out"; return 1; }
}

finish() {
  adb logcat -d -b all -v threadtime > "$VOLT_OUT/logcat.txt" 2>/dev/null
  adb logcat -d -b crash > "$VOLT_OUT/crash.txt" 2>/dev/null
  adb shell dumpsys package "$VOLT_PKG" 2>/dev/null | grep -E 'versionName|versionCode|lastUpdateTime' > "$VOLT_OUT/package.txt"
  # Renderer actually used (OpenGL ES or Vulkan), as logged by the drape engine.
  grep -m3 -iE 'drape.*(vulkan|opengl|GLES)|Api version|GL_RENDERER' "$VOLT_OUT/logcat.txt" > "$VOLT_OUT/renderer.txt" || true
  adb shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
  [ "$FAILED" = 0 ] && log "RESULT PASS" || log "RESULT FAIL"
  echo "Artifacts: $VOLT_OUT"
  exit "$FAILED"
}
trap finish EXIT

log "VoltNav smoke $(date -u +%FT%TZ) apk=$(basename "$APK") from=${FROM:+$(basename "$FROM")} device=$(adb shell getprop ro.product.model | tr -d '\r') android=$(adb shell getprop ro.build.version.release | tr -d '\r')"
adb uninstall "$VOLT_PKG" >/dev/null 2>&1 || true
# Old ANR traces would be copied with this run's (emulator only: needs root).
adb root >/dev/null 2>&1 && adb wait-for-device && adb shell 'rm -f /data/anr/*' 2>/dev/null
adb logcat -b all -c

if [ -n "$FROM" ]; then
  install "$FROM" || exit
  start_and_check old-version-start || exit
  adb shell am force-stop "$VOLT_PKG"
  adb logcat -b all -c; ANR_SEEN=0
  install "$APK" || exit
  start_and_check update-first-start || exit
else
  install "$APK" || exit
  start_and_check fresh-install-first-start || exit
fi

adb shell am force-stop "$VOLT_PKG"
start_and_check cold-start || exit

adb shell input keyevent KEYCODE_HOME; sleep 5
start_and_check warm-start || exit

adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1; sleep 3
stays_alive landscape && shot landscape && log "PASS landscape"
adb shell settings put system user_rotation 0; sleep 3
stays_alive portrait && shot portrait && log "PASS portrait"

adb shell input keyevent KEYCODE_HOME; sleep 30
start_and_check resume-after-30s-background || exit
