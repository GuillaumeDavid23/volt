#!/usr/bin/env bash
# instrumented.sh <androidTest apk>: runs the VoltNav instrumented tests (package fr.hexoria.volt) against
# the app already installed (smoke.sh). Exit 0 only if the runner reports OK.
set -uo pipefail
. "$(dirname "$0")/env.sh"
[ -f "${1:-}" ] || { echo "usage: instrumented.sh <androidTest apk>"; exit 2; }
timeout 300 adb install -r -g "$1" > /dev/null || { echo "FAIL install of the test APK"; exit 1; }
out=$(timeout 600 adb shell am instrument -w -e package fr.hexoria.volt "$VOLT_PKG.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r')
echo "$out"
grep -q '^OK (' <<< "$out"
