#!/usr/bin/env bash
# Alpha 5 : l'APK arm64 unique, sur le PC (NDK). Jamais pendant la génération des cartes ni avec l'émulateur lancé.
#
# Usage : build_apk.sh <dossier de sortie> [x86_64]
#   Sans argument : APK arm64 pour le S26. Avec x86_64 : APK de la campagne émulateur, même commit.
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
cd android
./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck \
  :libs:car:testDebugUnitTest :app:testGoogleDebugUnitTest
# Natif de zéro (module sdk) : Build ID neuf, symboles exacts.
rm -rf sdk/.cxx sdk/build/intermediates/cxx
./gradlew assembleGoogleDebug -P"$ABI" -Pnjobs="${NJOBS:-8}"
APK=$(ls -t app/build/outputs/apk/google/debug/*.apk | head -1)
NAME=VoltNav-ALPHA5-$COMMIT-$ABI.apk
cp "$APK" "$OUT/$NAME"
python3 "$REPO/tools/volt/release_guard.py" --remote verify-apk "$OUT/$NAME"
# Contenu réel de l'APK (AGP renomme des fichiers) : bloque avant toute remise.
python3 "$REPO/tools/volt/apk_assets_check.py" "$OUT/$NAME"
case $ABI in arm64) DIR=arm64-v8a ;; x86_64) DIR=x86_64 ;; *) DIR=$ABI ;; esac
SO=$(find sdk/build/intermediates/cxx sdk/.cxx -path "*/$DIR/liborganicmaps.so" 2>/dev/null | head -1)
cp "$SO" "$OUT/VoltNav-ALPHA5-$COMMIT-$ABI-liborganicmaps-nonstrippe.so"
(cd "$OUT" && sha256sum "$NAME" "VoltNav-ALPHA5-$COMMIT-$ABI-liborganicmaps-nonstrippe.so" | tee -a SHA256SUMS)
echo "APK : $OUT/$NAME (commit $COMMIT)"
