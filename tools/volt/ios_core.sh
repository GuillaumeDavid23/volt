#!/usr/bin/env bash
# Builds VoltEvCore, the Kotlin code shared with Android, for the iPhone app. To run on a Mac before Xcode, and again
# after a change in android/libs/ev or android/libs/ev-kmp-poc. Needs Java 21.
# Usage: ios_core.sh [IosX64|IosSimulatorArm64|IosArm64]...   Default: the iPhone and the simulators of both Macs.
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
project="$root/android/libs/ev-kmp-poc"
out="$root/iphone/VoltEvCore/VoltEvCore.xcframework"
[ $# -gt 0 ] || set -- IosX64 IosSimulatorArm64 IosArm64

tasks=() slices=() simulators=()
for target in "$@"; do
  tasks+=(":phone:linkReleaseFramework$target")
  folder="$project/phone/build/bin/$(tr '[:upper:]' '[:lower:]' <<< "${target:0:1}")${target:1}/releaseFramework"
  if [ "$target" = IosArm64 ]; then slices+=(-framework "$folder/VoltEvCore.framework"); else simulators+=("$folder"); fi
done
"$root/android/gradlew" -p "$project" "${tasks[@]}"

if [ ${#simulators[@]} -gt 0 ]; then
  # Both simulators go in one slice.
  fat="$project/phone/build/simulator"
  rm -rf "$fat" && mkdir -p "$fat"
  cp -R "${simulators[0]}/VoltEvCore.framework" "$fat/"
  lipo -create "${simulators[@]/%//VoltEvCore.framework/VoltEvCore}" -output "$fat/VoltEvCore.framework/VoltEvCore"
  slices+=(-framework "$fat/VoltEvCore.framework")
fi
rm -rf "$out"
xcodebuild -create-xcframework "${slices[@]}" -output "$out"
