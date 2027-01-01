#!/usr/bin/env bash
# interruptions.sh: what a real trip goes through and a desk test never does. Navigation Amiens - Abbeville, then:
#   1. the GPS goes silent, and comes back;   2. the network goes away, and comes back;
#   3. another app covers the guidance;       4. the process is killed, and the trip is resumed.
# The app and the Somme map must already be on the device (e2e.sh does it). Exit 0 when each one is handled.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$VOLT_OUT"
MAESTRO=(maestro)
[ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
fail=0

flow() { # flow <name of the check> <file>
  if timeout --kill-after=15 420 "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/maestro-interruptions" "$DIR/flows/$2" \
      >> "$VOLT_OUT/interruptions.log" 2>&1; then
    echo "PASS $1" | tee -a "$VOLT_OUT/summary.txt"
  else
    echo "FAIL $1 (interruptions.log)" | tee -a "$VOLT_OUT/summary.txt"; fail=1; return 1
  fi
}
pid() { adb shell pidof "$VOLT_PKG" | tr -d '\r'; }

"$DIR/gps.sh" start 49.8941 2.2957
trap '"$DIR/gps.sh" start 49.8941 2.2957; adb shell cmd connectivity airplane-mode disable > /dev/null 2>&1' EXIT
flow "navigation starts" nav-start.yaml || exit 1
"$DIR/guidance_look.sh" || fail=1

"$DIR/gps.sh" silence
flow "position lost is said" interruptions/position-lost.yaml
"$DIR/gps.sh" start 49.8941 2.2957
flow "guidance goes on when the position is back" interruptions/position-back.yaml

network() { # network <on|off>: waits until the phone really has one, or none (20 s at most)
  local state=off
  for _ in $(seq 1 40); do
    adb shell dumpsys connectivity 2> /dev/null | grep -qE 'Active default network: [0-9]' && state=on || state=off
    [ "$state" = "$1" ] && return
    sleep 0.5
  done
  echo "WARN the network is not $1 after 20 s" | tee -a "$VOLT_OUT/summary.txt"
}

before=$(pid)
adb shell cmd connectivity airplane-mode enable; network off
sleep 5 # on purpose: the guidance goes on without a network
adb shell cmd connectivity airplane-mode disable; network on
adb shell input keyevent KEYCODE_HOME
sleep "${VOLT_COVERED_S:-20}" # on purpose: the time another app covers the guidance
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null
flow "guidance survives the network loss and the background" interruptions/position-back.yaml
[ -n "$before" ] && [ "$(pid)" = "$before" ] || { echo "FAIL the process did not survive" | tee -a "$VOLT_OUT/summary.txt"; fail=1; }

# SIGKILL, as Android does when it needs memory: a force-stop would also cancel services and alarms.
adb root > /dev/null 2>&1; adb wait-for-device
killed=$(pid); adb shell kill -9 "$killed"
for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
flow "the trip is resumed after the process was killed" interruptions/resume.yaml && { "$DIR/guidance_look.sh" || fail=1; }
flow "navigation stops" nav-stop.yaml

echo "INTERRUPTIONS RESULT $([ $fail = 0 ] && echo PASS || echo FAIL)" | tee -a "$VOLT_OUT/summary.txt"
exit $fail
