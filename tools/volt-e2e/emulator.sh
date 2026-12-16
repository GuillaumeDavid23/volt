#!/usr/bin/env bash
# emulator.sh start [--window] | stop. Starts the VoltNav AVD headless (or in a WSLg window) from a
# clean state and waits for the boot to finish.
set -euo pipefail
. "$(dirname "$0")/env.sh"

case "${1:-start}" in
  start)
    if adb devices | grep -q '^emulator-'; then echo "Emulator already running"; exit 0; fi
    window=-no-window; [ "${2:-}" = --window ] && window=
    mkdir -p "$HOME/voltnav-test/logs"
    # -no-snapshot: every run starts from a cold boot, never from a state left by a previous test.
    nohup emulator -avd "$VOLT_AVD" $window -no-audio -no-boot-anim -no-snapshot \
      -gpu swiftshader_indirect -memory 4096 -cores 4 > "$HOME/voltnav-test/logs/emulator.log" 2>&1 &
    adb wait-for-device
    for _ in $(seq 1 150); do
      [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
      sleep 2
    done
    [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { echo "Boot timeout"; exit 1; }
    adb shell settings put global window_animation_scale 0
    adb shell settings put global transition_animation_scale 0
    adb shell settings put global animator_duration_scale 0
    echo "Booted: Android $(adb shell getprop ro.build.version.release | tr -d '\r'), ABIs $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
    ;;
  stop) adb emu kill 2>/dev/null || true ;;
  *) echo "usage: $0 start [--window] | stop"; exit 2 ;;
esac
