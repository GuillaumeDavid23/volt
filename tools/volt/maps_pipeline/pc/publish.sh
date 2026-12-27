#!/bin/bash
# Publish VoltNav data from the PC to the VPS: maps, packs of a country, catalogue. Order: maps, packs, catalogue
# (the VPS refuses a catalogue that does not match what it serves). Nothing is served before the VPS has checked
# the signature and every file; the data key never leaves Windows (data_key.sh signs, DPAPI).
#
#   publish.sh maps <YYMMDD>          validated + complete version from $VOLTMAPS_HOME/work/staging/; its
#                                     countries.json becomes the whole-world tree (catalog_countries.py);
#                                     ONLY_SERVED=1: only the regions of this version (no Organic Maps fallback),
#                                     and deposited without switching "current" (Alpha 5 unchanged)
#   publish.sh france-only <from> <to> <dir>
#                                     PREPARES (uploads nothing) version <to>: the .mwm of <from> hard-linked, plus
#                                     World.mwm, WorldCoasts.mwm of <dir> (checked against <dir>/SHA256SUMS);
#                                     countries.json of these regions only, validate, check_release.py. Then, with
#                                     Guillaume's agreement: ONLY_SERVED=1 publish.sh maps <to> (deposit, current unchanged)
#   publish.sh france-world <YYMMDD> <dir>
#                                     PREPARES (uploads nothing) a version night.sh generated and validated: adds
#                                     World.mwm, WorldCoasts.mwm of <dir> (checked against <dir>/SHA256SUMS, built by
#                                     build_world_fr.sh) dated <YYMMDD> by set_mwm_date.py, then as france-only
#   publish.sh packs <CC> <dir>       <dir>/manifest.json (schema 2) + files laid out as packs/<CC>/<kind>/<file>
#   publish.sh catalog <catalog.json> signed then activated as catalog/releases/<id>
#   publish.sh make-catalog <YYMMDD> <packs/FR/manifest.json> <out dir>
#                                     writes <out dir>/catalog.json from the signed maps manifest of the staging
#                                     version (countries.json and zones.json hashes) and the pack manifest exactly
#                                     as published; uses make_catalog.py of the app repository ($MAKE_CATALOG,
#                                     default $VOLT_APP_REPO/tools/volt/packs/make_catalog.py)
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
# data_key.sh works under umask 077: a signature is public, make it readable (rsync, the container, the VPS).
sign() { "$HERE/pc/data_key.sh" sign "$1" "$KEYNAME" | tee -a "$LOG"; chmod 644 "$1.sig"; }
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

france_finish() {  # countries.json of the served regions only, validate, check_release (radars, World roads)
  local v=$1
  CC --base /base/countries.json --stage "/work/staging/$v" --version "$v" --out "/work/staging/$v/countries.json" \
    --fallback "/work/staging/$v/fallback.json" --only_served || { log "france $v: countries.json refused"; exit 4; }
  VM validate --version "$v" || { log "france $v: validate failed"; exit 4; }
  VOLTMAPS_WORK=$W VOLTMAPS_PUBLISH=$BASE/publish VOLTMAPS_SECRETS=$BASE/secrets VOLTMAPS_ARCHIVE=$BASE/archive \
    docker compose -f "$HERE/compose.yaml" run --rm --name voltmaps-check --entrypoint python3 \
    -v "$HERE":/p:ro -v "$REPO/data/countries.json":/base/countries.json:ro voltmaps /p/check_release.py \
    --release "/work/staging/$v" --base /base/countries.json --only_served || { log "france $v: check failed"; exit 4; }
  sha256sum "$W/staging/$v/countries.json"
  log "france $v: prepared $2, nothing uploaded (publish: ONLY_SERVED=1 publish.sh maps $v)"
}

case "${1:-}" in
  maps)
    v=$2; [[ $v =~ ^[0-9]{6}$ ]] || { echo "version YYMMDD"; exit 2; }
    st=$W/staging/$v
    # Whole-world countries.json (the app reads one tree, one version): our regions + the base version's others.
    # ONLY_SERVED=1 (France only, no Organic Maps file; see france_only.sh): only the regions of this version.
    CC --base /base/countries.json --stage "/work/staging/$v" --version "$v" --out "/work/staging/$v/countries.json" \
      --fallback "/work/staging/$v/fallback.json" ${ONLY_SERVED:+--only_served} \
      || { log "maps $v: countries.json refused"; exit 4; }
    # Refused unless validate passed after the last map was written and every region is there.
    VM manifest --version "$v" > /dev/null || { log "maps $v: refused (not validated, incomplete or changed)"; exit 4; }
    t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
    cp "$st/manifest.json" "$t/manifest.json"
    sign "$t/manifest.json"
    # The staging tree belongs to the container user: place the signature through Docker.
    docker run --rm -v "$t":/t:ro -v "$st":/s mirror.gcr.io/library/busybox:latest \
      sh -c "cmp /t/manifest.json /s/manifest.json && cp /t/manifest.json.sig /s/ && chown 990:990 /s/manifest.json.sig && chmod 644 /s/manifest.json.sig"
    # Same check as the VPS, before anything leaves the PC.
    python3 -c "import sys; sys.path.insert(0, '$HERE/vps'); from voltmaps_vps import verify_release as v
p = v('$st', '$PUB'); print('\n'.join(p)); sys.exit(1 if p else 0)" || { log "maps $v: signature check failed"; exit 4; }
    dirs releases
    up "$st/" "$VPS_HOST:releases/$v.partial/"
    if [ -n "${ONLY_SERVED:-}" ]; then
      # France only, read by builds that embed this countries.json: served under maps/$v/ without moving
      # "current", so the apps that follow it (Alpha 5) see no change.
      vps deposit "$v" && log "maps $v: uploaded, verified and deposited (current unchanged)"
    else
      vps activate "$v" && log "maps $v: uploaded, verified and activated by the VPS"
    fi ;;
  france-only)
    from=$2; v=$3; wd=$(cd "$4" && pwd)
    [[ $from =~ ^[0-9]{6}$ && $v =~ ^[0-9]{6}$ && $v -gt $from ]] || { echo "usage: france-only <from> <newer to> <dir>"; exit 2; }
    [ -d "$W/staging/$from" ] && [ ! -e "$W/staging/$v" ] || { echo "need staging/$from and no staging/$v"; exit 2; }
    (cd "$wd" && grep -E ' (World|WorldCoasts)\.mwm$' SHA256SUMS | sha256sum -c -) || { log "france-only $v: World files changed"; exit 4; }
    docker run --rm -v "$W/staging":/s -v "$wd":/w:ro mirror.gcr.io/library/busybox:latest sh -c \
      "mkdir /s/$v && ln /s/$from/*.mwm /s/$v/ && cp /w/World.mwm /w/WorldCoasts.mwm /s/$v/ && chown -R 990:990 /s/$v"
    france_finish "$v" "from $from" ;;
  france-world)
    v=$2; wd=$(cd "$3" && pwd)
    [[ $v =~ ^[0-9]{6}$ ]] || { echo "usage: france-world <YYMMDD> <dir>"; exit 2; }
    n=$(ls "$W/staging/$v"/*.mwm 2> /dev/null | grep -vc '/World') || true
    [ "$n" -gt 0 ] && [ ! -e "$W/staging/$v/World.mwm" ] || { echo "need staging/$v with regions and no World yet"; exit 2; }
    [ -f "$BASE/night/validate.done" ] || { echo "generation not validated (night/validate.done absent)"; exit 2; }
    (cd "$wd" && sha256sum -c SHA256SUMS) || { log "france-world $v: World files changed"; exit 4; }
    t=$(mktemp -d)
    for f in World WorldCoasts; do python3 "$HERE/set_mwm_date.py" "$wd/$f.mwm" "$v" --out "$t/$f.mwm"; done
    chmod 644 "$t"/*.mwm
    docker run --rm -v "$W/staging":/s -v "$t":/w:ro mirror.gcr.io/library/busybox:latest sh -c \
      "cp /w/World.mwm /w/WorldCoasts.mwm /s/$v/ && chown -R 990:990 /s/$v"
    rm -rf "$t"
    france_finish "$v" "with World of $wd dated $v" ;;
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
  make-catalog)
    v=$2; pm=$3; out=$4; st=$W/staging/$v
    [[ $v =~ ^[0-9]{6}$ ]] && [ -f "$pm" ] && [ -n "$out" ] || { echo "usage: make-catalog YYMMDD manifest.json outdir"; exit 2; }
    MC=${MAKE_CATALOG:-${VOLT_APP_REPO:?VOLT_APP_REPO=app checkout with tools/volt/packs}/tools/volt/packs/make_catalog.py}
    # Only from the manifest that publish.sh maps signed: its hashes are those of the files the VPS serves.
    verify "$st/manifest.json" || { log "make-catalog $v: maps manifest not signed (run publish.sh maps first)"; exit 4; }
    python3 -c "import json,sys; f=json.load(open(sys.argv[1]))['files']; sys.exit(0 if 'zones.json' in f else 1)" \
      "$st/manifest.json" || { log "make-catalog $v: zones.json missing from the maps release"; exit 4; }
    verify "$pm" || { log "make-catalog $v: $pm is not the signed pack manifest"; exit 4; }
    mkdir -p "$out"
    python3 "$MC" --base-url https://volt.hexoria.fr/ --maps-manifest "$st/manifest.json" \
      --pack-manifest "FR:France=$pm" --out "$out/catalog.json" > /dev/null
    log "make-catalog $v: $out/catalog.json written, next: publish.sh catalog $out/catalog.json" ;;
  *) sed -n 2,19p "$0"; exit 2 ;;
esac
