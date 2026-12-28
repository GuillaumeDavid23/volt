#!/usr/bin/env bash
# reboot.sh: the phone restarts in the middle of the guidance, then during a charge. The trip is offered again and guides
# again with the same way left; the charge is still running.
. "$(dirname "$0")/../scenario.sh"
reboot() {
  adb shell sync; adb reboot
  # The old system still answers for a moment.
  sleep 5
  for _ in $(seq 1 120); do
    [ "$(timeout 10 adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && break
    sleep 2
  done
  adb root > /dev/null 2>&1; adb wait-for-device
  "$DIR/emulator.sh" idle
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
  # shellcheck disable=SC2046 # latitude and longitude, two words
  "$DIR/gps.sh" start $(cut -d' ' -f1,2 "${VOLT_GPS_STATE:-$HOME/voltnav-test/gps-${ANDROID_SERIAL:-default}}/pos")
  say "INFO $NAME: phone restarted, up for $(adb shell cut -d. -f1 /proc/uptime | tr -d '\r') s"
}
empty_garage
flow "guidance started" nav-start.yaml || exit
drive go 8 && drive leave || exit
reboot
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null
flow "the trip is resumed after a restart of the phone" interruptions/resume.yaml || exit
drive resumed
"$DIR/guidance_look.sh" || fail=1
flow "end of the trip" nav-stop.yaml
flow "charge started" scenarios/charge-start.yaml || exit
reboot
flow "the charge is still running after a restart of the phone" scenarios/charge-kept.yaml
