#!/bin/sh
# Puts the tester programme in service on the VPS, one step at a time (docs/volt/TESTERS.md §9). Root, on the VPS, from an
# unpacked `git archive <commit> tools/volt`. Played by rehearsal.py before every use. Never prints a token, never recreates
# the common Caddy: it is only reloaded, after `caddy validate`.
#
#   switch.sh state        what runs now (reads only)
#   switch.sh telemetry    copy of the telemetry (the first time only), then its new version on the same data
#   switch.sh testers      tester service, daily backup; still closed from outside
#   switch.sh check        an invented tester lives and leaves, on the private network; nothing of it may stay on disk
#   switch.sh open         the /testeurs/ route
#   switch.sh private      invited phones read the private files (updates, packs, catalog, traffic); the shared password stays
#   switch.sh shared       takes that back: the shared password alone
#   switch.sh close        removes that route (first thing to do if anything looks wrong)
#   switch.sh back         shared, close, tester service stopped, previous telemetry on the same data
set -eu
umask 077
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$(cd "$HERE/../.." && pwd)"
TEL="${TEL_DIR:-/opt/voltnav/telemetry}"
TST="${TST_DIR:-/opt/voltnav/testers}"
KEEP="${KEEP_DIR:-/opt/voltnav/before-testers}"
CADDY="${CADDY_CONTAINER:-mana-metric-caddy-1}"
CADDY_FILE="${CADDY_FILE:-/opt/caddy-sites/voltnav-telemetry.caddy}"
DATA_FILE="${DATA_FILE:-$(dirname "$CADDY_FILE")/voltnav-data.inc}"
CADDY_INSIDE="${CADDY_INSIDE:-/etc/caddy/sites}"
CADDY_CONFIG="${CADDY_CONFIG:-/etc/caddy/Caddyfile}"
CRON="${CRON_FILE:-/etc/cron.d/voltnav-testers}"
PYTHON=mirror.gcr.io/library/python:3.12-alpine
IMPORT="import $CADDY_INSIDE/voltnav-testers.inc"
PRIVATE="import $CADDY_INSIDE/voltnav-private-files.inc"

die() { echo "STOP: $*" >&2; exit 1; }
value() { sed -n "s/^$1=//p" "$2" | tail -1; }
project() { # the compose project a container already belongs to, or its own name
  p="$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$1" 2>/dev/null)" || p=
  echo "${p:-$1}"
}

healthy() { # container port
  i=0
  until docker exec "$1" wget -q -O- "http://127.0.0.1:$2/healthz" >/dev/null 2>&1; do
    i=$((i + 1)); [ $i -lt 60 ] || die "$1 does not answer; see docker logs $1"
    sleep 1
  done
}

code() { # from to: everything but the data, .env and secrets kept in deploy/
  find "$2" -mindepth 1 -maxdepth 1 ! -name deploy -exec rm -rf {} +
  (cd "$1" && tar -cf - --exclude=./deploy/.env --exclude=./deploy/telemetry-data --exclude=./deploy/testers-data \
    --exclude=./deploy/secrets .) | tar -xf - -C "$2"
}

up() { # folder compose-file container port
  (cd "$1/deploy" && p="$(project "$3")" && docker compose -p "$p" -f "$2" build -q \
    && docker compose -p "$p" -f "$2" up -d --force-recreate) > "$1/deploy/up.log" 2>&1 || die "$3 did not start; see $1/deploy/up.log"
  healthy "$3" "$4"
}

reload() {
  docker exec "$CADDY" caddy validate --config "$CADDY_CONFIG" >/dev/null 2>&1 || return 1
  docker exec "$CADDY" caddy reload --config "$CADDY_CONFIG" >/dev/null 2>&1
}

close() {
  if grep -qF "$IMPORT" "$CADDY_FILE"; then
    new="$(grep -vF "$IMPORT" "$CADDY_FILE")"
    printf '%s\n' "$new" > "$CADDY_FILE"
    reload || die "Caddy refused the file without the import: look at $CADDY_FILE"
  fi
  echo "route closed"
}

private() { # each file has one basic_auth; both change, or none
  for f in "$CADDY_FILE" "$DATA_FILE"; do
    ! grep -qF "$PRIVATE" "$f" || die "already done in $f"
    [ "$(grep -cE '^[[:space:]]*basic_auth[[:space:]]*\{[[:space:]]*$' "$f")" = 1 ] || die "one 'basic_auth {' expected in $f, nothing changed"
  done
  mkdir -p "$KEEP/private"
  cp "$CADDY_FILE" "$KEEP/private/site"
  cp "$DATA_FILE" "$KEEP/private/data"
  (umask 022; cp "$HERE/voltnav-private-files.inc" "$(dirname "$CADDY_FILE")/voltnav-private-files.inc")
  for f in "$CADDY_FILE" "$DATA_FILE"; do
    new="$(awk -v line="$PRIVATE" '/^[[:space:]]*basic_auth[[:space:]]*\{[[:space:]]*$/ {
      match($0, /^[[:space:]]*/); print substr($0, 1, RLENGTH) line; sub(/basic_auth[[:space:]]*/, "basic_auth @voltshared ") } { print }' "$f")"
    printf '%s\n' "$new" > "$f"
  done
  reload || { cat "$KEEP/private/site" > "$CADDY_FILE"; cat "$KEEP/private/data" > "$DATA_FILE"; reload || true; die "Caddy refused the rule, files put back"; }
  echo "private files open to invited phones, shared password kept"
}

shared() {
  for f in "$CADDY_FILE" "$DATA_FILE"; do
    if grep -qF "$PRIVATE" "$f"; then
      new="$(grep -vF "$PRIVATE" "$f" | sed 's/basic_auth @voltshared /basic_auth /')"
      printf '%s\n' "$new" > "$f"
    fi
  done
  reload || die "Caddy refused the files without the rule: look at $CADDY_FILE and $DATA_FILE"
  echo "private files: shared password only"
}

case "${1:-}" in
  state)
    docker ps -a --filter name=voltnav-te --format '{{.Names}} {{.Image}} {{.Status}}'
    echo "Caddy started: $(docker inspect -f '{{.State.StartedAt}}' "$CADDY")"
    grep -qF "$IMPORT" "$CADDY_FILE" && echo "route: open" || echo "route: closed"
    grep -qF "$PRIVATE" "$CADDY_FILE" "$DATA_FILE" 2>/dev/null && echo "private files: invited phones and shared password" || echo "private files: shared password only"
    [ ! -e "$KEEP/telemetry" ] || echo "copy before the switch: $KEEP/telemetry"
    ;;
  telemetry)
    [ -f "$TEL/deploy/.env" ] && [ -d "$TEL/deploy/telemetry-data" ] || die "no telemetry in $TEL"
    if [ -e "$KEEP/telemetry" ]; then # a later update: the way back stays the version from before the testers
      echo "copy already there, kept as it is"
    else
      mkdir -p "$KEEP"
      rm -rf "$KEEP/telemetry.part"
      docker stop voltnav-telemetry >/dev/null
      cp -a "$TEL" "$KEEP/telemetry.part" && mv "$KEEP/telemetry.part" "$KEEP/telemetry" \
        || { rm -rf "$KEEP/telemetry.part"; docker start voltnav-telemetry >/dev/null; die "copy failed, nothing changed"; }
      docker start voltnav-telemetry >/dev/null # it runs while the new image is built
    fi
    code "$SRC/telemetry" "$TEL"
    up "$TEL" compose.public.yaml voltnav-telemetry 8090
    echo "telemetry upgraded"
    ;;
  testers)
    uid="$(value TEL_UID "$TEL/deploy/.env")"; gid="$(value TEL_GID "$TEL/deploy/.env")"
    net="$(value CADDY_NETWORK "$TEL/deploy/.env")"
    [ -n "$uid" ] && [ -n "$gid" ] && [ -n "$net" ] || die "TEL_UID, TEL_GID or CADDY_NETWORK missing in $TEL/deploy/.env"
    mkdir -p "$TST/deploy"
    code "$SRC/testers" "$TST"
    cd "$TST/deploy"
    [ -f .env ] || printf 'TEL_UID=%s\nTEL_GID=%s\nCADDY_NETWORK=%s\nPLAY_TEST_URL=\nIOS_TEST_URL=\n' "$uid" "$gid" "$net" > .env
    mkdir -p testers-data secrets
    for s in provision reader; do
      if [ ! -s "secrets/$s" ]; then
        [ "$s" = provision ] && set -- add-provisioner testers || set -- add-reader "back office"
        docker exec voltnav-telemetry python3 manage.py "$@" 2>/dev/null | sed -n 's/^token: *//p' > "secrets/$s"
      fi
      [ -s "secrets/$s" ] || echo "WARNING: no $s token (telemetry not upgraded): sharing stays unavailable"
    done
    chown -R "$uid:$gid" testers-data secrets
    chmod 700 testers-data secrets
    up "$TST" compose.yaml voltnav-testers 8091
    # The copy of the telemetry goes after 6 days: with it, no record outlives its own 30 days.
    cat > "$CRON" <<EOF
20 3 * * * root $TST/deploy/backup.sh
40 3 * * * root find $KEEP -mindepth 1 -maxdepth 1 -name telemetry -cmin +8640 -exec rm -rf {} +
EOF
    chmod 644 "$CRON"
    "$TST/deploy/backup.sh"
    echo "tester service ready, closed from outside, first backup made"
    ;;
  check)
    healthy voltnav-testers 8091
    net="$(value CADDY_NETWORK "$TEL/deploy/.env")"
    invite="$(docker exec voltnav-testers python3 manage.py invite controle | cut -d: -f1)"
    out="$(docker run --rm -i --network "$net" -e INVITE="$invite" "$PYTHON" python3 - \
      http://voltnav-testers:8091/api/v1 http://voltnav-telemetry:8090/v1 < "$HERE/check_service.py")" || { echo "$out"; die "check failed: do not open"; }
    echo "$out" | grep -v '^TRACES '
    for w in $(echo "$out" | sed -n 's/^TRACES //p'); do
      ! grep -rqaF -- "$w" "$TST/deploy/testers-data" "$TEL/deploy/telemetry-data" || die "something of the invented tester is still on disk"
    done
    echo "ok   nothing of the invented tester left on disk"
    ;;
  open)
    healthy voltnav-testers 8091
    if ! grep -qF "$IMPORT" "$CADDY_FILE"; then
      [ "$(grep -cE '^[[:space:]]*handle \{[[:space:]]*$' "$CADDY_FILE")" = 1 ] || die "one catch-all 'handle {' expected in $CADDY_FILE"
      umask 022
      cp "$HERE/voltnav-testers.inc" "$(dirname "$CADDY_FILE")/voltnav-testers.inc"
      old="$(cat "$CADDY_FILE")"
      new="$(awk -v line="	$IMPORT" '/^[[:space:]]*handle \{[[:space:]]*$/ { print line } { print }' "$CADDY_FILE")"
      printf '%s\n' "$new" > "$CADDY_FILE"
      reload || { printf '%s\n' "$old" > "$CADDY_FILE"; reload || true; die "Caddy refused the route, file put back"; }
    fi
    echo "route open"
    ;;
  private) healthy voltnav-testers 8091; private ;;
  shared) shared ;;
  close) close ;;
  back)
    [ ! -f "$DATA_FILE" ] || shared
    close
    docker stop voltnav-testers >/dev/null 2>&1 || true
    rm -f "$CRON"
    if [ -d "$KEEP/telemetry" ]; then
      code "$KEEP/telemetry" "$TEL"
      up "$TEL" compose.public.yaml voltnav-telemetry 8090
      echo "previous telemetry back, on the present data"
    fi
    ;;
  *) sed -n '2,16p' "$0"; exit 2 ;;
esac
