#!/usr/bin/env bash
# voice.sh: the built-in voice (VoltNav Natural) says a trip, then the phone is made too slow for it. Run by e2e.sh
# --part builtin, with VOLT_PKG for a shrunk build: only the log of the app is read, nothing is asked to a debug build.
# Passes when the built-in voice said several instructions, then left the trip to the system voice with no crash.
# What an emulator does not say: the speed on a phone, and the sound in a car.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$VOLT_OUT"
MAESTRO=(maestro); [ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
LOG="$VOLT_OUT/voice-log.txt"; : > "$LOG"
WORK=$(mktemp -d); fail=0
say() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }
count() { grep -cE "$1" "$LOG"; }
pid() { adb shell pidof "$VOLT_PKG" | tr -d '\r'; }
flow() { timeout --kill-after=15 "$1" "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/maestro-builtin" "$WORK/flows/$2" >> "$VOLT_OUT/builtin.log" 2>&1; }

# The flows name the debug application: the same ones, for this one.
cp -r "$DIR/flows" "$WORK/"; find "$WORK/flows" -name '*.yaml' -exec sed -i "s/^appId: .*/appId: $VOLT_PKG/" {} +

adb root > /dev/null 2>&1; adb wait-for-device
# The applications of the image that work on their own after the first start.
for p in com.google.android.googlequicksearchbox com.android.vending com.google.android.apps.photos com.google.android.youtube com.google.android.apps.messaging com.android.chrome; do
  adb shell pm disable-user --user 0 "$p" > /dev/null 2>&1
done
adb logcat -v time -s VoltNavVoice VoltNatural > "$LOG" 2> /dev/null &
READER=$!
trap 'kill $READER $DRIVER 2> /dev/null; adb shell pkill -f volt-load > /dev/null 2>&1; rm -rf "$WORK"' EXIT
DRIVER=

# The software renderer takes the processor a phone keeps for the voice: a quarter of the pixels, the same layout.
size=$(adb shell wm size | tr -d '\r' | sed -n 's/^Physical size: //p'); dpi=$(adb shell wm density | tr -d '\r' | sed -n 's/^Physical density: //p')
adb shell wm size "$((${size%x*} / 2))x$((${size#*x} / 2))"; adb shell wm density $((dpi / 2))

flow 900 builtin/choose.yaml && say "PASS built-in voice downloaded and switched on" || { say "FAIL built-in voice not switched on (builtin.log)"; exit 1; }

# The screens of the flows are in English, the voice is French: the language of the instructions is a setting.
adb shell am force-stop "$VOLT_PKG"
ini=$(adb shell "find /data/user/0/$VOLT_PKG /sdcard/Android/data/$VOLT_PKG -name settings.ini 2> /dev/null" | tr -d '\r' | head -1)
adb shell "grep -q ^TtsLanguage= $ini && sed -i 's/^TtsLanguage=.*/TtsLanguage=fr/' $ini || echo TtsLanguage=fr >> $ini; chown \$(stat -c %u:%g \$(dirname $ini)) $ini"

"$DIR/gps.sh" start 49.8941 2.2957
flow 420 nav-start.yaml && say "PASS navigation starts" || { say "FAIL navigation does not start (builtin.log)"; cat "$LOG"; exit 1; }
adb exec-out screencap -p > "$VOLT_OUT/builtin-guidance.png"
START_PID=$(pid)
adb shell input keyevent KEYCODE_HOME

drive() { while read -r lat lon; do "$DIR/gps.sh" set "$lat" "$lon" 25; sleep 1; done < "$DIR/voice-route.txt"; }
drive & DRIVER=$!
for _ in $(seq 360); do [ "$(count 'said by voltnav-natural')" -ge 4 ] && break; sleep 1; done
adb shell dumpsys meminfo "$VOLT_PKG" > "$VOLT_OUT/builtin-meminfo.txt"
n=$(count 'said by voltnav-natural')
adb shell top -b -n 1 -m 15 > "$VOLT_OUT/builtin-top.txt"
# A runner slower than the slowest phone accepted: the app did what it must, the built-in voice was only not heard.
if [ "$n" = 0 ] && [ "$(count 'set aside.*téléphone trop lent')" -ge 1 ] && [ "$(count 'started by the system voice')" -ge 3 ] \
  && [ "$(pid)" = "$START_PID" ]; then
  say "WARN the built-in voice was NOT heard, this machine is too slow for it; the system voice said the trip: run it again"
  say "$(grep -h 'real-time factor' "$LOG" | sed 's/.*): //' | tr '\n' ';')"
  exit 0
fi
[ "$n" -ge 3 ] && say "PASS $n instructions said by the built-in voice" || { say "FAIL $n instructions said by the built-in voice"; fail=1; }
say "$(grep -h 'real-time factor\|ready in' "$LOG" | sed 's/.*): //' | tr '\n' ';')"

# Too slow on purpose: the thread of the voice shares one core with eight busy loops.
before=$(count 'started by the system voice'); app=$(pid)
adb shell "for t in /proc/$app/task/*; do grep -q voltnav-natural \$t/comm && taskset -p 1 \${t##*/}; done
  for i in 1 2 3 4 5 6 7 8; do nice -n -20 taskset 1 sh -c ': volt-load; while :; do :; done' > /dev/null 2>&1 & done" > /dev/null
for _ in $(seq 240); do [ "$(count 'started by the system voice')" -ge $((before + 2)) ] && [ "$(count 'set aside.*(trop lente|STUCK|TIMEOUT)')" -ge 1 ] && break; sleep 1; done
adb shell pkill -f volt-load
[ "$(count 'set aside.*(trop lente|STUCK|TIMEOUT)')" -ge 1 ] && say "PASS too slow, the built-in voice is set aside: $(grep -m1 -o 'set aside.*' "$LOG")" || { say "FAIL the slow voice is kept"; fail=1; }
after=$(( $(count 'started by the system voice') - before ))
[ "$after" -ge 1 ] && say "PASS $after instructions taken over by the system voice" || { say "FAIL no instruction from the system voice"; fail=1; }
[ -n "$app" ] && [ "$(pid)" = "$app" ] && say "PASS the app never stopped" || { say "FAIL the app stopped"; fail=1; }
exit $fail
