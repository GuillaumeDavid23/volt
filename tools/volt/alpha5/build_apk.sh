#!/usr/bin/env bash
# APK arm64 unique (nom VoltNav-ALPHA61-…), sur le PC (NDK). Jamais pendant la génération des cartes ni avec l'émulateur lancé.
#
# Usage : build_apk.sh <dossier de sortie> [x86_64]
#   Sans argument : APK arm64 pour le S26. Avec x86_64 : APK de la campagne émulateur, même commit.
#   VOLT_MAPS_BASE_URL=https://volt.hexoria.fr/ : APK de dev qui télécharge cartes et catalogue sur notre serveur
#   (nom en -voltmaps) ; sans elle, serveurs Organic Maps comme avant.
# Fait, dans l'ordre : vérifie l'arbre propre, contrôles Volt (tests, ktlint, detekt), natif recompilé de zéro
# (l'Alpha 5 change du C++ : recherche, routage, drape), APK, release_guard, SHA-256, .so non dépouillée gardée.
set -euo pipefail
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
OUT=$(mkdir -p "$1" && cd "$1" && pwd)
ABI=${2:-arm64}
cd "$REPO"
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  echo "arbre modifié : commiter ou mettre de côté avant de construire l'APK de référence" >&2; exit 1
fi
COMMIT=$(git rev-parse --short=8 HEAD)
# Version in the file names (ALPHA61 = 6.1 candidate); VOLT_APK_LABEL overrides it.
LABEL=${VOLT_APK_LABEL:-ALPHA61}
cd android
./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck \
  :libs:car:testDebugUnitTest :app:testGoogleDebugUnitTest
# Natif de zéro (module sdk) : Build ID neuf, symboles exacts.
rm -rf sdk/.cxx sdk/build/intermediates/cxx
MAPS=()
SUFFIX=
if [ -n "${VOLT_MAPS_BASE_URL:-}" ]; then MAPS=(-Pvolt.mapsBaseUrl="$VOLT_MAPS_BASE_URL"); SUFFIX=-voltmaps; fi
./gradlew assembleGoogleDebug -P"$ABI" -Pnjobs="${NJOBS:-8}" "${MAPS[@]}"
APK=$(ls -t app/build/outputs/apk/google/debug/*.apk | head -1)
NAME=VoltNav-$LABEL-$COMMIT-$ABI$SUFFIX.apk
cp "$APK" "$OUT/$NAME"
# Contenu réel de l'APK (AGP renomme des fichiers) : bloque avant toute remise.
python3 "$REPO/tools/volt/apk_assets_check.py" "$OUT/$NAME"
python3 "$REPO/tools/volt/release_guard.py" --remote verify-apk "$OUT/$NAME"
case $ABI in arm64) DIR=arm64-v8a ;; x86_64) DIR=x86_64 ;; *) DIR=$ABI ;; esac
# sdk/.cxx may not exist after the clean build: find then exits 1, which set -e + pipefail turned into a failure.
SO=$(find sdk/build/intermediates/cxx sdk/.cxx -path "*/$DIR/liborganicmaps.so" 2>/dev/null | head -1 || true)
[ -n "$SO" ] || { echo "liborganicmaps.so $DIR introuvable" >&2; exit 1; }
SONAME=VoltNav-$LABEL-$COMMIT-$ABI$SUFFIX-liborganicmaps-nonstrippe.so
cp "$SO" "$OUT/$SONAME"
# Crash reading (Android Vitals, our reports): Build ID of the unstripped library, R8 mapping of a minified build.
MAPPING=$(ls -t app/build/outputs/mapping/*/mapping.txt 2>/dev/null | head -1 || true)
MAPNAME=
if [ -n "$MAPPING" ] && [ "$MAPPING" -nt "$APK" -o "$MAPPING" -ot "$APK" ]; then
  MAPNAME=VoltNav-$LABEL-$COMMIT-$ABI$SUFFIX-r8-mapping.txt
  cp "$MAPPING" "$OUT/$MAPNAME"
fi
python3 "$REPO/tools/volt/alpha5/symbols_record.py" "$OUT/$NAME" "$OUT/$SONAME" "$COMMIT" ${MAPNAME:+"$OUT/$MAPNAME"}
(cd "$OUT" && sha256sum "$NAME" "$SONAME" ${MAPNAME:+"$MAPNAME"} "$NAME.symbols.json" | tee -a SHA256SUMS)
echo "APK : $OUT/$NAME (commit $COMMIT)"
