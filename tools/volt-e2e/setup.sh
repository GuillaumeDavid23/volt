#!/usr/bin/env bash
# Installs, without sudo, what the emulator tests need on a Linux/WSL2 PC: JDK (if none), SDK packages,
# the AVD and Maestro. Idempotent: rerun it after a reboot or to check the setup.
# KVM still needs one admin step: sudo usermod -aG kvm "$USER" (see docs/volt/E2E_TESTS.md).
set -euo pipefail
. "$(dirname "$0")/env.sh"
mkdir -p "$VOLT_TOOLS"

if ! command -v java >/dev/null 2>&1; then
  echo "Installing Temurin JDK 21 in $VOLT_TOOLS/jdk21"
  mkdir -p "$VOLT_TOOLS/jdk21"
  curl -fsSL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" \
    | tar -xz -C "$VOLT_TOOLS/jdk21" --strip-components=1
  export JAVA_HOME="$VOLT_TOOLS/jdk21" PATH="$VOLT_TOOLS/jdk21/bin:$PATH"
fi

command -v sdkmanager >/dev/null || { echo "cmdline-tools missing in $ANDROID_HOME (install them from Android Studio)"; exit 1; }
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager --install platform-tools emulator "$VOLT_IMAGE" "extras;google;auto" | grep -v '^\[' || true

if ! avdmanager list avd -c | grep -qx "$VOLT_AVD"; then
  echo no | avdmanager create avd -n "$VOLT_AVD" -k "$VOLT_IMAGE" -d pixel_8
fi

MAESTRO_VERSION=cli-2.14.0
if [ ! -x "$VOLT_TOOLS/maestro/bin/maestro" ]; then
  tmp=$(mktemp -d)
  gh release download "$MAESTRO_VERSION" -R mobile-dev-inc/maestro -p maestro.zip -p checksums_sha256.txt -D "$tmp"
  (cd "$tmp" && grep ' maestro.zip$' checksums_sha256.txt | sha256sum -c -)
  python3 -m zipfile -e "$tmp/maestro.zip" "$VOLT_TOOLS" && chmod +x "$VOLT_TOOLS/maestro/bin/maestro"
  rm -rf "$tmp"
fi

emulator -accel-check | tail -2
echo "Setup OK: AVD $VOLT_AVD, $(maestro --version 2>/dev/null | tail -1 | sed 's/^/Maestro /')"
