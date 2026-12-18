#!/usr/bin/env bash
# Android Auto Desktop Head Unit against the emulator (or a phone) over ADB.
#   dhu.sh start          start the DHU window (needs the real Android Auto app, see docs/volt/E2E_TESTS.md)
#   dhu.sh cmd "<cmd>"    send a DHU console command: screenshot <file.png>, tap <x> <y>, day, night…
#   dhu.sh stop
# The phone side is manual once: Android Auto › developer settings › Start head unit server.
set -euo pipefail
. "$(dirname "$0")/env.sh"

DHU_DIR="$ANDROID_HOME/extras/google/auto"
STATE="${VOLT_DHU_STATE:-$HOME/voltnav-test/dhu}"
# The DHU links against libc++, absent from Ubuntu by default: setup.sh unpacks it here without sudo.
export LD_LIBRARY_PATH="$VOLT_TOOLS/dhu-libs/root/usr/lib/llvm-18/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
mkdir -p "$STATE"

case "${1:-}" in
  start)
    aa=$(adb shell dumpsys package com.google.android.projection.gearhead | tr -d '\r' | sed -n 's/^ *versionName=//p' | head -1)
    case "$aa" in
      ""|*stub*) echo "Android Auto is missing or a stub ($aa): use the Play Store AVD and install it (docs/volt/E2E_TESTS.md)"; exit 1 ;;
    esac
    adb forward tcp:5277 tcp:5277 > /dev/null
    [ -p "$STATE/in" ] || mkfifo "$STATE/in"
    # The fifo stays open on our side (fd 3 in the background shell) so the DHU never reads EOF.
    setsid nohup bash -c "exec 3<>'$STATE/in'; exec '$DHU_DIR/desktop-head-unit' --adb <&3" > "$STATE/dhu.log" 2>&1 &
    echo $! > "$STATE/pid"
    for _ in $(seq 1 50); do
      grep -qiE "connected|projection" "$STATE/dhu.log" && break
      kill -0 "$(cat "$STATE/pid")" 2> /dev/null || { echo "DHU exited"; tail -20 "$STATE/dhu.log"; exit 1; }
      sleep 0.2
    done
    echo "DHU started (Android Auto $aa), log $STATE/dhu.log"
    ;;
  cmd)
    [ -p "$STATE/in" ] || { echo "DHU not started"; exit 1; }
    echo "$2" > "$STATE/in"
    ;;
  stop)
    [ -f "$STATE/pid" ] && kill "$(cat "$STATE/pid")" 2> /dev/null || true
    pkill -f "$DHU_DIR/desktop-head-unit" 2> /dev/null || true
    rm -f "$STATE/pid"
    ;;
  *) sed -n '2,6p' "$0"; exit 2 ;;
esac
