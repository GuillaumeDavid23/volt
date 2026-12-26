#!/usr/bin/env bash
# Signing key rotation test K0 (public MAPS.ME debug key) -> K1, on an EMULATOR only (docs/volt/UPDATES_KEYS.md).
#   rotation_test.sh <dir>
# <dir> holds six APKs made from one build, with TEST keys only (never the real K1):
#   A-orig-K0.apk            the delivered APK, signed K0
#   B-pont-K0toK1.apk        same bytes, K1 + BRIDGE lineage (K0 keeps installed-data and permission)
#   B2-strict-K0toK1.apk     same bytes, K1 + STRICT lineage (K0 keeps installed-data only) -> refused over A
#   C-K1-sans-lignee.apk     same bytes, K1 without lineage                                  -> refused over A
#   E-K0-vc+1.apk            versionCode + 1, K0 only (what anyone can make)                 -> refused after F
#   F-strict-K1-vc+1.apk     versionCode + 1, K1 + strict lineage (next normal update)       -> installed, data kept
# Steps: C and B2 refused over A; smoke.sh --from A on B (bridge: data seeded, kept, app starts); F accepted
# with the same data; then A and E refused. Writes rotation-summary.txt to $VOLT_OUT. Exit code 0 = pass.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR="${1:?usage: rotation_test.sh <dir with the six APKs>}"
mkdir -p "$VOLT_OUT"; SUMMARY="$VOLT_OUT/rotation-summary.txt"; : > "$SUMMARY"
FAILED=0
log() { echo "$*" | tee -a "$SUMMARY"; }
fail() { log "FAIL $*"; FAILED=1; }

# Never on a phone: the test uninstalls VoltNav and installs APKs signed with test keys.
[ "$(adb shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')" = 1 ] \
  || [ "$(adb shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r')" = 1 ] \
  || { echo "Not an emulator: refusing to run"; exit 2; }
for f in A-orig-K0 B-pont-K0toK1 B2-strict-K0toK1 C-K1-sans-lignee E-K0-vc+1 F-strict-K1-vc+1; do
  [ -f "$DIR/$f.apk" ] || { echo "missing $DIR/$f.apk"; exit 2; }
done

as_app() { printf '%s\n' "$1" | adb shell "run-as $VOLT_PKG sh" 2>/dev/null | tr -d '\r'; }
certs() { adb shell dumpsys package "$VOLT_PKG" | grep -A3 -m1 'signatures' | tr -d '\r'; }
version() { adb shell dumpsys package "$VOLT_PKG" | grep -m1 versionCode | tr -d '\r' | awk '{print $1}'; }
maps() { adb shell "ls -R /sdcard/Android/data/$VOLT_PKG/files 2>/dev/null" | tr -d '\r' | grep -E '\.mwm$' | sort; }

# 0. Over a K0 install: K1 without lineage and the strict lineage are refused (the latter must go through the bridge).
refused() {  # refused <apk> <why>
  local out; out=$(adb install -r "$DIR/$1.apk" 2>&1 | tr -d '\r' | grep -v '^[[:space:]]*$' | tail -2)
  case "$out" in
    *Success*) fail "$1 was INSTALLED ($2): $out" ;;
    *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*INSTALL_FAILED_DUPLICATE_PERMISSION*|*INSTALL_FAILED_VERSION_DOWNGRADE*|*INSTALL_PARSE_FAILED_NO_CERTIFICATES*|*signatures*) log "PASS $1 refused ($2): $out" ;;
    *) fail "$1 refused for another reason ($2): $out" ;;
  esac
}
adb uninstall "$VOLT_PKG" >/dev/null 2>&1 || true
adb install "$DIR/A-orig-K0.apk" >/dev/null
refused C-K1-sans-lignee "K1 without lineage, over K0"
refused B2-strict-K0toK1 "strict lineage straight over K0: the bridge is required"

# 1. Migration K0 -> K1 through the bridge, with the driver's data (the existing smoke test does seeding and checking).
VOLT_OUT="$VOLT_OUT/smoke-A-to-B" "$(dirname "$0")/smoke.sh" "$DIR/B-pont-K0toK1.apk" --from "$DIR/A-orig-K0.apk" < /dev/null
r=$?; [ $r = 0 ] && log "PASS A (K0) -> B (K1 + bridge lineage): app starts, data kept (smoke-A-to-B/summary.txt)" \
  || fail "A -> B migration (smoke.sh exit $r, see smoke-A-to-B/summary.txt)"
log "after B: $(version)"; certs >> "$SUMMARY"
as_app "echo rotation > files/volt_rotation_probe.txt"
maps > "$VOLT_OUT/maps-before.txt"
before=$(as_app "ls -l files shared_prefs databases 2>/dev/null" | md5sum)

# 3. Next update signed K1 with the strict lineage: accepted, data still there.
out=$(adb install -r "$DIR/F-strict-K1-vc+1.apk" 2>&1 | tr -d '\r' | grep -v '^[[:space:]]*$' | tail -1)
case "$out" in *Success*) log "PASS F (K1, versionCode + 1) installed: $(version)" ;; *) fail "F refused: $out" ;; esac
[ "$(as_app "cat files/volt_rotation_probe.txt")" = rotation ] && log "PASS marker file kept after F" || fail "marker file lost after F"
as_app "cat shared_prefs/${VOLT_PKG}_preferences.xml" | grep -q 'volt_upgrade_probe">kept<' \
  && log "PASS marker setting kept after F" || fail "marker setting lost after F"
maps > "$VOLT_OUT/maps-after.txt"
diff -q "$VOLT_OUT/maps-before.txt" "$VOLT_OUT/maps-after.txt" >/dev/null \
  && log "PASS downloaded maps kept ($(wc -l < "$VOLT_OUT/maps-after.txt") .mwm)" || fail "maps changed after F"
after=$(as_app "ls -l files shared_prefs databases 2>/dev/null" | md5sum)
[ "$before" = "$after" ] || log "NOTE file listing changed between B and F (the app ran in between)"
refused A-orig-K0 "old key only, lower versionCode, after the strict lineage"
refused E-K0-vc+1 "old key only, same versionCode as F, after the strict lineage"
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$VOLT_PKG/$VOLT_LAUNCHER" >/dev/null 2>&1; sleep 15
[ -n "$(adb shell pidof "$VOLT_PKG" | tr -d '\r')" ] && log "PASS F starts" || fail "F does not stay alive"
adb exec-out screencap -p > "$VOLT_OUT/F-started.png" 2>/dev/null || true

# 4. Fallback procedure: export, uninstall (everything lost), reinstall, restore.
BK="$VOLT_OUT/backup"
if "$(dirname "$0")/data_backup.sh" export "$BK" >> "$SUMMARY" 2>&1; then
  adb uninstall "$VOLT_PKG" >/dev/null
  adb install "$DIR/F-strict-K1-vc+1.apk" >/dev/null
  "$(dirname "$0")/data_backup.sh" restore "$BK" >> "$SUMMARY" 2>&1 || fail "restore failed"
  [ "$(as_app "cat files/volt_rotation_probe.txt")" = rotation ] && log "PASS export/restore: marker file back" \
    || fail "export/restore: marker file missing"
  as_app "cat files/volt_garage.json" | grep -q '"name":"Sonde mise a niveau"' && log "PASS export/restore: garage back" \
    || fail "export/restore: garage vehicle missing"
  maps > "$VOLT_OUT/maps-restored.txt"
  diff -q "$VOLT_OUT/maps-before.txt" "$VOLT_OUT/maps-restored.txt" >/dev/null \
    && log "PASS export/restore: maps back" || log "NOTE export/restore: maps differ (see maps-restored.txt)"
else
  fail "export failed"
fi

[ "$FAILED" = 0 ] && log "RESULT PASS" || log "RESULT FAIL"
exit "$FAILED"
