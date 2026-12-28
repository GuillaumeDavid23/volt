#!/usr/bin/env bash
# emulator.sh create | start [--window] [--cold] | idle | stop | status
# Starts the VoltNav AVD once and leaves it running between tests. The first start boots cold and
# saves a "clean" snapshot (booted, animations off, nothing installed); later starts load it in a few
# seconds and never write it back, so every session starts from the same state. --cold ignores it.
# VOLT_DEVICE, VOLT_SCREEN, VOLT_MEMORY: another kind of device, see car.sh.
# VOLT_GPU: auto (default: the PC's GPU when WSL exposes one, else SwiftShader), host, swiftshader.
#   host: OpenGL ES on the real GPU (RTX through Mesa D3D12 on WSL2), guest Vulkan off.
#   swiftshader: CPU rendering, the app picks Vulkan: keep it to cover the Vulkan renderer (CI uses it).
set -euo pipefail
. "$(dirname "$0")/env.sh"
LOG="$HOME/voltnav-test/logs/emulator-$VOLT_AVD.log"
BOOT_TIMEOUT_S="${VOLT_BOOT_TIMEOUT_S:-300}"

booted() { [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
running() { adb devices | grep -q "^${ANDROID_SERIAL:-emulator-}.*device$"; }

# A device that has just booted still starts its own apps: an app opened then waits for the processor and
# Android calls it "not responding" (CI, 27/12/2026: load 38, 5 s of waiting for 1.9 s of work). Wait for two
# samples in a row of 2 s with at least half of the processor idle; after IDLE_TIMEOUT_S, say so and go on.
IDLE_TIMEOUT_S="${VOLT_IDLE_TIMEOUT_S:-120}"
cpu_ticks() { timeout 10 adb shell cat /proc/stat 2>/dev/null < /dev/null | awk '$1 == "cpu" { t = 0; for (i = 2; i <= 9; i++) t += $i; print t, $5 }'; }
wait_idle() {
  local t0 calm=0 total=0 idle=0 now_total now_idle share=0
  t0=$(date +%s)
  read -r total idle < <(cpu_ticks) || true
  while [ $(( $(date +%s) - t0 )) -lt "$IDLE_TIMEOUT_S" ]; do
    sleep "${VOLT_IDLE_STEP_S:-2}"
    read -r now_total now_idle < <(cpu_ticks) || continue
    # No first sample yet (adb not answering): the ticks since the boot say nothing about now.
    [ "${total:-0}" -gt 0 ] && [ "$now_total" -gt "$total" ] || { total=$now_total; idle=$now_idle; continue; }
    share=$(( 100 * (now_idle - idle) / (now_total - total) ))
    total=$now_total; idle=$now_idle
    if [ "$share" -ge 50 ]; then calm=$((calm + 1)); else calm=0; fi
    [ "$calm" -ge 2 ] && { echo "Device idle after $(( $(date +%s) - t0 ))s"; return 0; }
  done
  echo "WARN the device is still busy after ${IDLE_TIMEOUT_S}s (${share}% idle)"
}

gpu_mode() {
  local g="${VOLT_GPU:-auto}"
  if [ "$g" = auto ]; then
    # WSL2 with a GPU driver: /dev/dxg and the D3D12 libraries. Elsewhere (CI), software rendering.
    if [ -e /dev/dxg ] && [ -e /usr/lib/wsl/lib/libd3d12.so ]; then g=host; else g=swiftshader; fi
  fi
  echo "$g"
}

case "${1:-start}" in
  create)
    # -p pins the AVD folder; some avdmanager versions (CI runners) write the .ini elsewhere: write it
    # next to the folder where the emulator looks (ANDROID_AVD_HOME).
    mkdir -p "$ANDROID_AVD_HOME"
    echo no | avdmanager create avd --force -n "$VOLT_AVD" -k "$VOLT_IMAGE" -d "${VOLT_DEVICE:-pixel_8}" -p "$ANDROID_AVD_HOME/$VOLT_AVD.avd"
    [ -f "$ANDROID_AVD_HOME/$VOLT_AVD.ini" ] || printf 'avd.ini.encoding=UTF-8\npath=%s\npath.rel=avd/%s.avd\n' \
      "$ANDROID_AVD_HOME/$VOLT_AVD.avd" "$VOLT_AVD" > "$ANDROID_AVD_HOME/$VOLT_AVD.ini"
    # VOLT_SCREEN: another size than the device's, "width x height x density", such as the screen of a car.
    if [ -n "${VOLT_SCREEN:-}" ]; then
      IFS=x read -r w h dpi <<< "$VOLT_SCREEN"
      ini="$ANDROID_AVD_HOME/$VOLT_AVD.avd/config.ini"
      sed -i '/^hw\.lcd\.\(width\|height\|density\) *=/d; /^skin\./d; /^showDeviceFrame/d' "$ini"
      printf 'hw.lcd.width=%s\nhw.lcd.height=%s\nhw.lcd.density=%s\n' "$w" "$h" "$dpi" >> "$ini"
    fi
    emulator -list-avds | grep -qx "$VOLT_AVD" || { echo "AVD $VOLT_AVD not visible to the emulator"; exit 1; }
    echo "AVD $VOLT_AVD ready in $ANDROID_AVD_HOME"
    ;;
  start)
    if running && booted; then echo "Emulator already running: $(adb devices | grep -m1 '^emulator-' | cut -f1)"; exit 0; fi
    window=-no-window; cold=0
    for a in "${@:2}"; do
      case "$a" in --window) window= ;; --cold) cold=1 ;; esac
    done
    gpu=$(gpu_mode)
    snap="clean-$gpu"   # a snapshot only loads with the GPU mode it was taken with
    # VOLT_WAV=<file>: what the speaker of the phone plays is written there.
    audio=-no-audio; [ -n "${VOLT_WAV:-}" ] && audio=
    opts=(-avd "$VOLT_AVD" $window $audio -no-boot-anim -memory "${VOLT_MEMORY:-2048}" -cores "${VOLT_CORES:-3}" -no-snapshot-save ${VOLT_PORT:+-port "$VOLT_PORT"})
    env=(); [ -n "${VOLT_WAV:-}" ] && env=(QEMU_AUDIO_DRV=wav QEMU_WAV_PATH="$VOLT_WAV" QEMU_AUDIO_DAC_FIXED_FREQ=44100)
    if [ "$gpu" = host ]; then
      opts+=(-gpu host -feature -Vulkan)
      env+=(GALLIUM_DRIVER=d3d12 LD_LIBRARY_PATH=/usr/lib/wsl/lib)
    else
      opts+=(-gpu swiftshader_indirect)
    fi
    have_snap=0
    [ "$cold" = 0 ] && [ -d "$ANDROID_AVD_HOME/$VOLT_AVD.avd/snapshots/$snap" ] && have_snap=1
    if [ "$have_snap" = 1 ]; then opts+=(-snapshot "$snap"); else opts+=(-no-snapshot-load); fi

    mkdir -p "$(dirname "$LOG")"
    cmd=$(printf '%q ' env "${env[@]}" emulator "${opts[@]}")
    # Group kvm added after this login (usermod): sg gives it without a new session or sudo.
    if [ -w /dev/kvm ]; then
      setsid nohup bash -c "$cmd" > "$LOG" 2>&1 < /dev/null &
    else
      sg kvm -c "setsid nohup bash -c $(printf '%q' "$cmd") > $(printf '%q' "$LOG") 2>&1 < /dev/null &"
    fi
    t0=$(date +%s)
    until running; do
      sleep 1
      # The emulator quits at once on a bad AVD or missing KVM: stop waiting and show why.
      pgrep -f "qemu-system.*$VOLT_AVD|emulator.*-avd $VOLT_AVD" > /dev/null || { echo "Emulator exited"; tail -20 "$LOG"; exit 1; }
      [ $(( $(date +%s) - t0 )) -gt "$BOOT_TIMEOUT_S" ] && { echo "No device after ${BOOT_TIMEOUT_S}s"; tail -20 "$LOG"; exit 1; }
    done
    until booted; do
      [ $(( $(date +%s) - t0 )) -gt "$BOOT_TIMEOUT_S" ] && { echo "Boot timeout"; tail -20 "$LOG"; exit 1; }
      sleep 1
    done
    adb shell settings put global window_animation_scale 0
    adb shell settings put global transition_animation_scale 0
    adb shell settings put global animator_duration_scale 0
    # A snapshot the emulator cannot load any more (PC, 26/12/2026: "Error -1") boots cold without failing. The mark set
    # before saving lives in memory only: not there, the snapshot was not loaded, and a new one replaces it.
    from=cold
    if [ "$have_snap" = 1 ]; then
      if [ "$(adb shell getprop debug.volt.snapshot | tr -d '\r')" = "$snap" ]; then from="snapshot $snap"
      else have_snap=0; from="cold, snapshot $snap did not load"; fi
    fi
    wait_idle
    if [ "$have_snap" = 0 ] && [ "$cold" = 0 ]; then
      # A clean state: an AVD reused from earlier runs may still hold the app.
      adb uninstall "$VOLT_PKG" >/dev/null 2>&1 || true
      adb shell setprop debug.volt.snapshot "$snap"
      adb emu avd snapshot save "$snap" >/dev/null && echo "Saved snapshot $snap"
    fi
    echo "Booted in $(( $(date +%s) - t0 ))s ($from, GPU $gpu):" \
      "Android $(adb shell getprop ro.build.version.release | tr -d '\r'), ABIs $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
    ;;
  stop) adb emu kill 2>/dev/null || true ;;
  idle) wait_idle ;;
  status) running && booted && echo running || { echo stopped; exit 1; } ;;
  *) echo "usage: $0 create | start [--window] [--cold] | idle | stop | status"; exit 2 ;;
esac
