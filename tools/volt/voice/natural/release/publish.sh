#!/usr/bin/env bash
# Publishes the VoltNav Natural model release (decision of 16/12/2026, after the licence and SHA-256 audit).
# Usage: tools/volt/voice/natural/release/publish.sh <folder with the 5 model files>
# The folder holds the files from the project files (voltnav-natural/fr6-int8/) or a fresh export
# (tools/volt/voice/natural/README.md, pinned versions): either way every file must match SHA256SUMS.
set -euo pipefail

TAG=voltnav-natural-fr6-1
REPO=GuillaumeDavid23/volt
HERE=$(cd "$(dirname "$0")" && pwd)
FILES=(model.json text_embed.int8.onnx lm_step.int8.onnx flow.int8.onnx mimi_decoder.int8.onnx)

src=${1:?folder with the model files}
cd "$src"
for f in "${FILES[@]}"; do [[ -f $f ]] || { echo "missing $f" >&2; exit 1; }; done
# The app refuses any file whose size or SHA-256 differs from NaturalPacks.kt: check before uploading.
sha256sum -c "$HERE/SHA256SUMS"

if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
  echo "Release $TAG already exists: nothing done (never replace published model files)." >&2
  exit 1
fi

cp "$HERE/SHA256SUMS" "$HERE/ATTRIBUTION.txt" .
gh release create "$TAG" --repo "$REPO" --target main --prerelease \
  --title "VoltNav Natural, voix française fr6 int8 (expérimental)" \
  --notes-file "$HERE/RELEASE_NOTES.md" \
  "${FILES[@]}" SHA256SUMS ATTRIBUTION.txt

# Read back what GitHub serves and check it again.
tmp=$(mktemp -d)
gh release download "$TAG" --repo "$REPO" --dir "$tmp" --pattern '*.onnx' --pattern model.json
(cd "$tmp" && sha256sum -c "$HERE/SHA256SUMS")
rm -rf "$tmp"
echo "Published https://github.com/$REPO/releases/tag/$TAG"
