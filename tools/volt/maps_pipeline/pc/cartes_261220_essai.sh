#!/bin/bash
# Android test of the VoltNav maps of a release, served from this PC (emulator: http://10.0.2.2:8080/).
# Builds the three releases of the test next to the staging, without writing into it:
#   <out>/261110  mirror of the APK's catalogue (every region from the Organic Maps CDN): starting point
#   <out>/<v>     our regions (links to the staged .mwm) + the others from 261110
#   <out>/261223  rollback: every region from 261110 again, newer than <v>
# then serves the chosen ones (pc/serve_maps.py, HTTP Range, optional Basic auth with VOLT_MAPS_AUTH=user:pass).
#
#   cartes_261220_essai.sh prepare [<v>=261220] [<out>=~/voltnav-nuit/cartes-<v>]
#   cartes_261220_essai.sh serve <out> 261110            # step C6 "before"
#   cartes_261220_essai.sh serve <out> 261110 <v>        # newest = <v>: the app offers the update
#   cartes_261220_essai.sh serve <out> 261110 <v> 261223 # rollback (C7)
set -euo pipefail
HERE=$(cd "$(dirname "$0")/.." && pwd)
REPO=$(cd "$HERE/../../.." && pwd)
BASE=${VOLTMAPS_HOME:-$HOME/voltmaps}
IMAGE=${VOLTMAPS_IMAGE:-voltmaps:${VOLTMAPS_TAG:-latest}}
case "${1:-}" in
  prepare)
    v=${2:-261220}; out=${3:-$HOME/voltnav-nuit/cartes-$v}; st=$BASE/work/staging/$v
    [ -f "$st/countries.json" ] || { echo "no staging $st"; exit 2; }
    mkdir -p "$out/261110" "$out/$v" "$out/261223" "$out/empty"
    ln -sf "$st"/*.mwm "$out/$v/"
    cc() {  # catalog_countries.py with the image's blake3; reads the staging, writes only into <out>
      docker run --rm --entrypoint python3 --user "$(id -u):$(id -g)" -v "$HERE":/p:ro -v "$st":/s:ro \
        -v "$REPO/data/countries.json":/base.json:ro -v "$out":/o "$IMAGE" /p/catalog_countries.py --base /base.json "$@"
    }
    cc --stage /o/empty --version 261110 --out /o/261110/countries.json --fallback /o/261110/fallback.json
    # The release links point into the staging: hash the staged files themselves.
    cc --stage /s --version "$v" --out "/o/$v/countries.json" --fallback "/o/$v/fallback.json"
    cc --stage /o/empty --version 261223 --out /o/261223/countries.json --fallback /o/261223/fallback.json
    echo "prepared $out" ;;
  serve)
    out=$2; shift 2; args=()
    for r in "$@"; do args+=(--release "$r=$out/$r"); done
    exec python3 "$HERE/pc/serve_maps.py" "${args[@]}" --port "${PORT:-8080}" ;;
  *) sed -n 2,14p "$0"; exit 2 ;;
esac
