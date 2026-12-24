#!/usr/bin/env bash
# Signs a VoltNav APK for private distribution, on Guillaume's PC only (docs/volt/UPDATES_KEYS.md §5).
#   sign_private.sh [--pont] <input.apk> [<output.apk>]
# The input is any build of fr.hexoria.volt.debug (the CI APK is signed with the public K0 key). The output
# is signed with K1 and carries the K0 -> K1 lineage, so phones that have a K0 version update in place.
# --pont: bridge lineage (K0 keeps the permission capability). Required for the FIRST K1 version installed over a
# K0 one, otherwise Android refuses it (INSTALL_FAILED_DUPLICATE_PERMISSION, emulator test of 19/12). Later versions
# use the strict lineage (default), which also takes the permission capability away from K0.
# The K1 password is asked by apksigner, or read from the VOLT_K1_PASS environment variable when set (Sign-VoltNav.ps1
# fills it from DPAPI for its own process only): it never goes on the command line, in a file or in the logs.
# Checks the result: package, signer = expected K1 certificate, v3.1 rotation, SHA-256 and size.
set -euo pipefail
MODE=strict
if [ "${1:-}" = --pont ]; then MODE=pont; shift; fi
IN="${1:?usage: sign_private.sh [--pont] <input.apk> [<output.apk>]}"
OUT="${2:-${IN%.apk}-K1.apk}"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
KEYS="${VOLT_KEYS_DIR:-$HOME/voltnav-keys}"
K1="${VOLT_K1_KEYSTORE:-$KEYS/voltnav-private.p12}"
if [ "$MODE" = pont ]; then DEFAULT_LINEAGE="$REPO/android/app/update-keys/voltnav-k0-to-k1-pont.lineage"
else DEFAULT_LINEAGE="$REPO/android/app/update-keys/voltnav-k0-to-k1.lineage"; fi
LINEAGE="${VOLT_LINEAGE:-$DEFAULT_LINEAGE}"
K1_PASS=()
[ -n "${VOLT_K1_PASS:-}" ] && K1_PASS=(--ks-pass env:VOLT_K1_PASS)
EXPECTED="${VOLT_K1_SHA256:-$(tr -d ' \r\n' < "$REPO/android/app/update-keys/k1.sha256" 2>/dev/null || true)}"
PKG="fr.hexoria.volt.debug"

command -v apksigner >/dev/null || { echo "apksigner not found: add <Android SDK>/build-tools/<version> to PATH"; exit 2; }
[ -f "$K1" ] || { echo "K1 keystore not found: $K1"; exit 2; }
[ -f "$LINEAGE" ] || { echo "lineage not found: $LINEAGE"; exit 2; }
[ ${#EXPECTED} = 64 ] || { echo "expected K1 SHA-256 missing (android/app/update-keys/k1.sha256)"; exit 2; }

badging=$(aapt2 dump badging "$IN" 2>/dev/null | head -1 || true)
case "$badging" in *"name='$PKG'"*) ;; *) echo "not a $PKG APK: $badging"; exit 1 ;; esac

# K0 is the public MAPS.ME debug key: it only countersigns the lineage, its password is public.
apksigner sign \
  --ks "$REPO/android/app/debug.keystore" --ks-key-alias debug --ks-pass pass:12345678 \
  --next-signer --ks "$K1" --ks-key-alias "${VOLT_K1_ALIAS:-voltnav-private}" "${K1_PASS[@]}" \
  --lineage "$LINEAGE" --out "$OUT" "$IN"
rm -f "$OUT.idsig"

report=$(apksigner verify -v --print-certs "$OUT")
echo "$report" | grep -q 'Verified using v3.1 scheme (APK Signature Scheme v3.1): true' \
  || { echo "FAIL: no v3.1 rotation in $OUT"; rm -f "$OUT"; exit 1; }
echo "$report" | grep -qi "certificate SHA-256 digest: $EXPECTED" \
  || { echo "FAIL: signer is not the expected K1 ($EXPECTED)"; rm -f "$OUT"; exit 1; }
echo "OK $OUT ($MODE lineage)"
echo "  $(aapt2 dump badging "$OUT" | head -1)"
echo "  size   $(stat -c %s "$OUT" 2>/dev/null || wc -c < "$OUT") bytes"
echo "  sha256 $(sha256sum "$OUT" | cut -d' ' -f1)"
