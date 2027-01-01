# Shared settings for the VoltNav emulator scripts. Sourced, not run.
# Every value can be overridden from the environment (CI sets ANDROID_HOME itself).

export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
# avdmanager and the emulator must look in the same place (they disagree on CI runners otherwise).
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
VOLT_TOOLS="${VOLT_TOOLS:-$HOME/voltnav-test/tools}"
# Local JDK installed by setup.sh when the machine has none.
if ! command -v java >/dev/null 2>&1 && [ -z "${JAVA_HOME:-}" ] && [ -x "$VOLT_TOOLS/jdk21/bin/java" ]; then
  export JAVA_HOME="$VOLT_TOOLS/jdk21"
fi
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$VOLT_TOOLS/maestro/bin:$PATH"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true

# Android 17 Google APIs x86_64: carries libndk_translation, so the arm64-only APK runs on it.
VOLT_API="${VOLT_API:-37.0}"
VOLT_IMAGE="${VOLT_IMAGE:-system-images;android-$VOLT_API;google_apis;x86_64}"
VOLT_AVD="${VOLT_AVD:-voltnav-api37}"
# Two emulators at once (e.g. the Play Store AVD for Android Auto): give each a port, adb then targets it.
[ -n "${VOLT_PORT:-}" ] && export ANDROID_SERIAL="emulator-$VOLT_PORT"
VOLT_PKG="${VOLT_PKG:-fr.hexoria.volt.debug}"
VOLT_LAUNCHER="app.organicmaps.DownloadResourcesActivity"
VOLT_MAIN="app.organicmaps.MwmActivity"
VOLT_OUT="${VOLT_OUT:-$HOME/voltnav-test/runs/$(date +%Y%m%d-%H%M%S)}"

# On the developer PC (WSL), every campaign first checks VoltNav's disk cap and the free space of C:
# (tools/volt/disk_guard.sh); CI runners have no /mnt/c and skip it.
if [ -z "${CI:-}" ] && [ -d /mnt/c ] && [ -z "${VOLT_DISK_GUARD_DONE:-}" ]; then
  export VOLT_DISK_GUARD_DONE=1
  bash "$(dirname "${BASH_SOURCE[0]}")/../volt/disk_guard.sh" check || exit 1
fi
