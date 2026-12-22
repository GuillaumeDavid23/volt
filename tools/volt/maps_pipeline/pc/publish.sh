#!/bin/bash
# Publish VoltNav data from the PC to the VPS: maps, packs of a country, catalogue. Order: maps, packs, catalogue
# (the VPS refuses a catalogue that does not match what it serves). Nothing is served before the VPS has checked
# the signature and every file; the data key never leaves Windows (data_key.sh signs, DPAPI).
#
#   publish.sh maps <YYMMDD>          validated + complete version from $VOLTMAPS_HOME/work/staging/; its
#                                     countries.json becomes the whole-world tree (catalog_countries.py)
#   publish.sh packs <CC> <dir>       <dir>/manifest.json (schema 2) + files laid out as packs/<CC>/<kind>/<file>
#   publish.sh catalog <catalog.json> signed then activated as catalog/releases/<id>
# Env (same as night.sh): VOLTMAPS_HOME, VOLTMAPS_DIR; plus VPS_HOST (user@host), VPS_PORT (22),
# VPS_DIR (/srv/voltmaps/publish), VPS_SSH_KEY ($VOLTMAPS_HOME/secrets/voltmaps_publish: upload key, limited
# by voltmaps-ssh-gate), VPS_KNOWN_HOSTS ($VOLTMAPS_HOME/secrets/known_hosts), DATA_KEY_NAME, DATA_PUBKEY
# (public key PEM, $VOLTMAPS_HOME/secrets/data_ed25519.pub).
set -euo pipefail
HERE=$(cd "$(dirname "$0")/.." && pwd)
BASE=${VOLTMAPS_HOME:-$HOME/voltmaps}
W=$BASE/work
KEYNAME=${DATA_KEY_NAME:-data-ed25519-1}
PUB=${DATA_PUBKEY:-$BASE/secrets/data_ed25519.pub}
: "${VPS_HOST:?VPS_HOST=user@host}"
PORT=${VPS_PORT:-22}; RDIR=${VPS_DIR:-/srv/voltmaps/publish}
SSH=(ssh -p "$PORT" -o BatchMode=yes -o IdentitiesOnly=yes -i "${VPS_SSH_KEY:-$BASE/secrets/voltmaps_publish}"
     -o StrictHostKeyChecking=yes -o "UserKnownHostsFile=${VPS_KNOWN_HOSTS:-$BASE/secrets/known_hosts}")
LOG=$BASE/night/publish.log
log() { echo "$(date -u +%FT%TZ) $*" | tee -a "$LOG"; }
sign() { "$HERE/pc/data_key.sh" sign "$1" "$KEYNAME" | tee -a "$LOG"; }
verify() { openssl pkeyutl -verify -pubin -inkey "$PUB" -rawin -in "$1" -sigfile "$1.sig" > /dev/null; }
up() { rsync -a --partial -e "${SSH[*]}" "$@"; }
dirs() {  # create directories on the VPS by sending an empty tree (rrsync allows no remote mkdir)
  # -r only (no -a): existing directories keep their owner, mode and times; new ones get the VPS defaults.
  local e; e=$(mktemp -d); for d in "$@"; do mkdir -p "$e/$d"; done
  rsync -r -e "${SSH[*]}" "$e/" "$VPS_HOST:./"; rm -rf "$e"
}  # rrsync on the VPS confines paths to the publish tree
vps() { "${SSH[@]}" "$VPS_HOST" "voltmaps-vps $*"; }

REPO=$(cd "$HERE/../../.." && pwd)
CC() {  # catalog_countries.py in the image (blake3); base = data/countries.json the APK is built with
  VOLTMAPS_WORK=$W VOLTMAPS_PUBLISH=$BASE/publish VOLTMAPS_SECRETS=$BASE/secrets VOLTMAPS_ARCHIVE=$BASE/archive \
    docker compose -f "$HERE/compose.yaml" run --rm --name voltmaps-countries --entrypoint python3 \
    -v "$HERE":/p:ro -v "$REPO/data/countries.json":/base/countries.json:ro voltmaps /p/catalog_countries.py "$@"
}

VM() {  # voltmaps in its container: it never sees the private key nor the upload key
  VOLTMAPS_WORK=$W VOLTMAPS_PUBLISH=$BASE/publish VOLTMAPS_SECRETS=$BASE/secrets VOLTMAPS_ARCHIVE=$BASE/archive \
    docker compose -f "$HERE/compose.yaml" run --rm --name voltmaps-publish voltmaps "$@"
}

case "${1:-}" in
  maps)
    v=$2; [[ $v =~ ^[0-9]{6}$ ]] || { echo "version YYMMDD"; exit 2; }
    st=$W/staging/$v
    # Whole-world countries.json (the app reads one tree, one version): our regions + the base version's others.
    CC --base /base/countries.json --stage "/work/staging/$v" --version "$v" --out "/work/staging/$v/countries.json" \
      --fallback "/work/staging/$v/fallback.json" || { log "maps $v: countries.json refused"; exit 4; }
    # Refused unless validate passed after the last map was written and every region is there.
    VM manifest --version "$v" > /dev/null || { log "maps $v: refused (not validated, incomplete or changed)"; exit 4; }
    t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
    cp "$st/manifest.json" "$t/manifest.json"
    sign "$t/manifest.json"
    # The staging tree belongs to the container user: place the signature through Docker.
    docker run --rm -v "$t":/t:ro -v "$st":/s mirror.gcr.io/library/busybox:latest \
      sh -c "cmp /t/manifest.json /s/manifest.json && cp /t/manifest.json.sig /s/ && chown 990:990 /s/manifest.json.sig"
    # Same check as the VPS, before anything leaves the PC.
    python3 -c "import sys; sys.path.insert(0, '$HERE/vps'); from voltmaps_vps import verify_release as v
p = v('$st', '$PUB'); print('\n'.join(p)); sys.exit(1 if p else 0)" || { log "maps $v: signature check failed"; exit 4; }
    dirs releases
    up "$st/" "$VPS_HOST:releases/$v.partial/"
    vps activate "$v" && log "maps $v: uploaded, verified and activated by the VPS" ;;
  packs)
    cc=$2; dir=$3; man=$dir/manifest.json
    [[ $cc =~ ^[A-Z]{2}$ ]] && [ -f "$man" ] || { echo "usage: packs CC dir"; exit 2; }
    python3 - "$man" "$cc" << 'PY'
import json, sys
m = json.load(open(sys.argv[1]))
assert m.get("schema") == 2 and m.get("country") == sys.argv[2], "manifest schema 2 for this country"
PY
    rid=$(date -u +%Y%m%d%H%M%S)
    sign "$man"; verify "$man"
    dirs "packs/$cc/releases"
    # Files first (immutable names: --ignore-existing never rewrites a published file), then the manifest.
    (cd "$dir" && up --ignore-existing --exclude manifest.json --exclude manifest.json.sig ./ "$VPS_HOST:packs/$cc/")
    up "$man" "$man.sig" "$VPS_HOST:packs/$cc/releases/$rid.partial/"
    vps activate-packs "$cc" "$rid" && log "packs $cc $rid: verified and activated" ;;
  catalog)
    cat=$2; [ "$(basename "$cat")" = catalog.json ] && [ -f "$cat" ] || { echo "usage: catalog .../catalog.json"; exit 2; }
    rid=$(date -u +%Y%m%d%H%M%S)
    sign "$cat"; verify "$cat"
    dirs catalog/releases
    up "$cat" "$cat.sig" "$VPS_HOST:catalog/releases/$rid.partial/"
    vps activate-catalog "$rid" && log "catalog $rid: verified and activated" ;;
  *) sed -n 2,14p "$0"; exit 2 ;;
esac
