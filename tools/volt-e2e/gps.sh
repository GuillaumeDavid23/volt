#!/usr/bin/env bash
# Simulated GPS through the emulator console, one fix per second:
#   gps.sh start <lat> <lon> | set <lat> <lon> | stop | silence
# stop only stops moving: the emulator repeats its last fix for ever. silence is a tunnel: no fix at all until start.
# An optional third value in the "pos" file is the speed in knots (geo fix altitude satellites velocity).
# VOLT_GPS=app: on a phone, to the debug app only (VoltScenarioReceiver); stop then gives the real position back.
# The fix goes through the emulator's GPS like a real receiver. Maestro's setLocation is not used: each
# call re-creates its mock providers, the app sees the location switched off and refuses to navigate
# ("Current location is unknown").
set -euo pipefail
. "$(dirname "$0")/env.sh"
STATE="${VOLT_GPS_STATE:-$HOME/voltnav-test/gps-${ANDROID_SERIAL:-default}}"
mkdir -p "$STATE"
in_app() { [ "${VOLT_GPS:-}" = app ]; }
if in_app; then
  send="am broadcast -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver"
  fix="timeout 5 adb shell \"$send --es at \$lat,\$lon --ef kt \${kt:-0}\""
else
  fix='timeout 5 adb emu geo fix "$lon" "$lat" ${kt:+0 10 $kt}'
fi
still() { # no other fix is sent
  [ ! -f "$STATE/pid" ] || kill "$(cat "$STATE/pid")" 2> /dev/null || true
  rm -f "$STATE/pid"
}
provider() { # as the shell user, the one allowed to pretend, even when adb runs as root
  local as=; [ "$(adb shell id -u | tr -d '\r')" != 0 ] || as="su shell"
  adb shell $as cmd location providers "$@"
}

case "${1:-}" in
  start)
    echo "$2 $3" > "$STATE/pos"
    still
    if [ -f "$STATE/silent" ]; then
      for p in gps network; do provider remove-test-provider "$p" || true; done
      rm -f "$STATE/silent"
    fi
    # A mock location app left allowed would keep overriding the emulator's GPS.
    in_app || adb shell appops set dev.mobile.maestro android:mock_location deny 2> /dev/null || true
    setsid nohup bash -c "
      while true; do
        kt=; read -r lat lon kt < '$STATE/pos'
        $fix > /dev/null 2>&1 < /dev/null
        sleep 1
      done" > /dev/null 2>&1 < /dev/null &
    echo $! > "$STATE/pid"
    ;;
  set) echo "$2 ${3:-}" > "$STATE/pos" ;;
  stop)
    still
    # After the fix that may be on its way.
    ! in_app || { sleep 2; adb shell "$send --es at off" > /dev/null; }
    ;;
  silence)
    if in_app; then still; sleep 2; adb shell "$send --es at none"; exit; fi
    "$0" stop
    # A test provider takes the place of the real one, and says nothing.
    adb shell appops set 2000 android:mock_location allow
    for p in gps network; do
      provider add-test-provider "$p"
      provider set-test-provider-enabled "$p" true
    done
    touch "$STATE/silent"
    ;;
  *) sed -n '2,6p' "$0"; exit 2 ;;
esac
