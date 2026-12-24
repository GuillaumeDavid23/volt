#!/usr/bin/env bash
# Signs an update manifest with M1, on Guillaume's PC only (docs/volt/UPDATES.md §4, UPDATES_KEYS.md).
#   sign_manifest.sh <manifest.json> [--secours]
# Writes <manifest.json>.sig: detached ECDSA P-256 / SHA-256 signature (DER) of the exact file bytes, which the app
# checks against the M1 / M1-secours certificates compiled into it (fr.hexoria.volt.ev.update.UpdateKeys).
# The keystore password comes from VOLT_M1_PASS (Sign-VoltNav.ps1 fills it from DPAPI for its own process) or is asked
# by openssl; the private key only goes through a pipe, never to a file, the command line or the logs.
set -euo pipefail
MANIFEST="${1:?usage: sign_manifest.sh <manifest.json> [--secours]}"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
KEYS="${VOLT_KEYS_DIR:-$HOME/voltnav-keys}"
if [ "${2:-}" = --secours ]; then
  P12="$KEYS/voltnav-manifest-m1-secours.p12"; CERT="$REPO/android/app/update-keys/m1-secours.crt"
else
  P12="${VOLT_M1_KEYSTORE:-$KEYS/voltnav-manifest-m1.p12}"; CERT="$REPO/android/app/update-keys/m1.crt"
fi
CERT="${VOLT_M1_CERT:-$CERT}"  # tests with throwaway keys only
[ -f "$P12" ] || { echo "manifest keystore not found: $P12"; exit 2; }
python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); assert m["schema"]==1 and m["releases"] is not None' "$MANIFEST"
PASS=(-passin stdin)
[ -n "${VOLT_M1_PASS:-}" ] && PASS=(-passin env:VOLT_M1_PASS)
openssl dgst -sha256 -sign <(openssl pkcs12 -in "$P12" -nocerts -nodes "${PASS[@]}" 2>/dev/null) \
  -out "$MANIFEST.sig" "$MANIFEST"
openssl dgst -sha256 -verify <(openssl x509 -in "$CERT" -pubkey -noout) -signature "$MANIFEST.sig" "$MANIFEST" >/dev/null \
  || { echo "FAIL: signature does not verify with $(basename "$CERT")"; rm -f "$MANIFEST.sig"; exit 1; }
echo "OK $MANIFEST.sig ($(basename "$CERT"))"
