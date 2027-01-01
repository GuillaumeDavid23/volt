#!/usr/bin/env bash
# play_videos.sh <apk>: the two videos Google Play asks for with the foreground services declared in the manifest
# (docs/volt/EXAMEN_GOOGLE.md): the guidance that goes on once the app is left (FOREGROUND_SERVICE_LOCATION), then a map
# asked for by the driver that goes on downloading (FOREGROUND_SERVICE_DATA_SYNC). The real app on an emulator, the
# position simulated from a public place. Raw pieces of 3 min at most in $VOLT_OUT/{guidance,download}-N.mp4, with the
# moments to keep in times.txt. VOLT_RATE (8mbit): speed of the network, for a download that can be seen.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
APK="${1:?usage: play_videos.sh <apk>}"
mkdir -p "$VOLT_OUT"; export VOLT_OUT VOLT_PKG
fail=0
flow() {
  local file=$1 kv args=(); shift
  for kv in "$@"; do args+=(-e "$kv"); done
  timeout --kill-after=15 600 maestro test --test-output-dir "$VOLT_OUT/maestro" "${args[@]}" "$DIR/flows/$file" \
    >> "$VOLT_OUT/maestro.log" 2>&1 && { mark "done $file"; return; }
  mark "FAIL $file"; fail=1; adb exec-out screencap -p > "$VOLT_OUT/failed-$(basename "$file" .yaml).png"; return 1
}
mark() { echo "$(date +%s.%N | cut -c1-14) $*" | tee -a "$VOLT_OUT/times.txt"; }
record() { # record <name>: until unrecord, by pieces
  touch "$VOLT_OUT/.on"
  ( n=0
    while [ -e "$VOLT_OUT/.on" ]; do
      n=$((n + 1)); mark "piece $1-$n"
      adb shell screenrecord --bit-rate 8000000 --time-limit 175 "/sdcard/$1-$n.mp4"
      adb pull "/sdcard/$1-$n.mp4" "$VOLT_OUT/$1-$n.mp4" > /dev/null
    done ) &
  RECORDER=$!
}
unrecord() { rm -f "$VOLT_OUT/.on"; adb shell pkill -INT screenrecord; wait "$RECORDER"; }
service() { mark "service: $(adb shell dumpsys activity services "$VOLT_PKG" | tr -d '\r' | grep -E 'ServiceRecord|isForeground=true' | tr -s ' ' | tr '\n' ' ')"; }
shade() { mark "shade $1"; adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > "$VOLT_OUT/shade-$1.png"; service; sleep 7; adb shell cmd statusbar collapse; sleep 2; }
back() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" > /dev/null; mark "app again"; }

adb uninstall "$VOLT_PKG" > /dev/null 2>&1
adb root > /dev/null 2>&1; sleep 2; adb wait-for-device
adb logcat -b all -c; adb logcat -v threadtime > "$VOLT_OUT/logcat.txt" 2> /dev/null & LOGCAT=$!
adb shell settings put system show_touches 1
timeout 300 adb install "$APK" > /dev/null || { mark "FAIL install"; exit 1; }
adb shell cmd locale set-app-locales "$VOLT_PKG" --locales fr-FR
"$DIR/gps.sh" start 49.8941 2.2957
back
flow trip/first-run.yaml QUERY= || exit 1
for _ in $(seq 1 100); do grep -aq "DownloaderService: .*onDestroy" "$VOLT_OUT/logcat.txt" && break; sleep 3; done

flow trip/routes.yaml DEST=Abbeville || exit 1
record guidance; sleep 4
if flow play/guide.yaml; then
  VOLT_REAL=yes python3 "$DIR/drive.py" go 4 > "$VOLT_OUT/drive.log" 2>&1 & DRIVE=$!
  sleep 25
  mark "app left"; adb shell input keyevent KEYCODE_HOME; sleep 6
  shade guidance; shade guidance-later
  back; sleep 15
  kill "$DRIVE" 2> /dev/null
  flow play/stop.yaml; sleep 3
  adb shell input keyevent KEYCODE_HOME; shade guidance-ended
else fail=1; fi
unrecord

back
# Slower from here on: the CI downloads a map in a second.
dev=$(ip route show default | awk '{ print $5; exit }')
sudo tc qdisc add dev "$dev" clsact 2> /dev/null # already there on GitHub
sudo tc filter add dev "$dev" ingress prio 10 protocol all matchall action police rate "${VOLT_RATE:-8mbit}" burst 256k drop || mark "WARN network not slowed down"
record download; sleep 2
if flow play/map.yaml DEST="${VOLT_DEST:-Le Havre}"; then
  sleep 6
  mark "app left"; adb shell input keyevent KEYCODE_HOME; sleep 5
  shade download; sleep 5; shade download-later
  back; sleep 8
  for _ in $(seq 1 100); do [ "$(grep -ac "DownloaderService: .*onDestroy" "$VOLT_OUT/logcat.txt")" -ge 2 ] && break; sleep 2; done
  mark "download over"; sleep 10
  adb shell input keyevent KEYCODE_HOME; shade download-ended
else fail=1; fi
unrecord
sudo tc -s filter show dev "$dev" ingress > "$VOLT_OUT/network.txt"; sudo tc filter del dev "$dev" ingress prio 10
"$DIR/gps.sh" stop; kill "$LOGCAT"
exit "$fail"
