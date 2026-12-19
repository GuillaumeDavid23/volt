#!/usr/bin/env bash
# Emergency export and restore of the driver's VoltNav data over adb, for a debuggable build
# (fr.hexoria.volt.debug). It is the fallback when an update cannot be installed in place, e.g.
# a signature that does not match (docs/volt/UPDATES_KEYS.md §8).
#   data_backup.sh export  <dir>   app data (settings, garage, OBD2 pairings, trips, databases) + downloaded maps
#   data_backup.sh restore <dir>   puts them back into the installed app (same package), then restarts it
# The phone must have USB debugging on. Nothing leaves the computer.
set -euo pipefail
PKG="${VOLT_PKG:-fr.hexoria.volt.debug}"
CMD="${1:?usage: data_backup.sh export|restore <dir>}"; DIR="${2:?usage: data_backup.sh export|restore <dir>}"
EXT="/sdcard/Android/data/$PKG/files"

case "$CMD" in
  export)
    mkdir -p "$DIR"
    adb shell am force-stop "$PKG"
    # Internal storage: only readable as the app itself, which run-as allows for a debuggable build.
    adb exec-out run-as "$PKG" tar -cf - files shared_prefs databases no_backup 2>/dev/null > "$DIR/app-data.tar"
    tar -tf "$DIR/app-data.tar" > "$DIR/app-data.list"
    # Downloaded maps and other app files on shared storage.
    adb pull "$EXT" "$DIR/external" >/dev/null 2>&1 || echo "note: $EXT not readable over adb, maps will be downloaded again"
    adb shell dumpsys package "$PKG" | grep -m2 -E 'versionCode|versionName' > "$DIR/version.txt"
    (cd "$DIR" && find . -type f ! -name SHA256SUMS -exec sha256sum {} + > SHA256SUMS)
    echo "exported: $(wc -l < "$DIR/app-data.list") entries, $(du -sh "$DIR" | cut -f1) in $DIR"
    ;;
  restore)
    (cd "$DIR" && sha256sum -c --quiet SHA256SUMS) || { echo "backup damaged: SHA256SUMS does not match"; exit 1; }
    adb shell am force-stop "$PKG"
    adb exec-in run-as "$PKG" tar -xf - < "$DIR/app-data.tar" 2>/dev/null \
      || adb shell "run-as $PKG tar -xf -" < "$DIR/app-data.tar"
    [ -d "$DIR/external" ] && adb push "$DIR/external/." "$EXT/" >/dev/null
    echo "restored into $PKG; start VoltNav to check the garage, settings and maps"
    ;;
  *) echo "usage: data_backup.sh export|restore <dir>"; exit 2 ;;
esac
