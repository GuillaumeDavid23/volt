#!/usr/bin/env bash
# Installs or rolls back the charger relay on the VPS (README.md). Run as root on the server, from a copy of this
# folder. Never touches Caddy: the public route (chargers.caddy) is a separate step.
#   deploy.sh install  [target]   back up, install, recreate, wait for the first file (the first start reads 130 MB)
#   deploy.sh rollback [target]   put back the previous installation; stops the relay when there was none
#   deploy.sh check    [target]   container state and age of the file
set -euo pipefail
ACTION="${1:?install, rollback or check}"
TARGET="${2:-/opt/voltnav/chargers}"
HERE="$(cd "$(dirname "$0")" && pwd)"
BACKUPS="${BACKUPS:-/root/backups/voltnav-chargers}"
NAME=voltnav-chargers

healthy() {
  for _ in $(seq 1 60); do
    docker exec "$NAME" python3 -I -B /app/chargers_relay.py check --out /data/out && return 0
    sleep 5
  done 2>/dev/null
  return 1
}

up() { (cd "$TARGET" && docker compose up -d --force-recreate --remove-orphans); }

case "$ACTION" in
  install)
    mkdir -p "$TARGET/app" "$TARGET/data/out" "$TARGET/data/state" "$BACKUPS"
    chown -R 65534:65534 "$TARGET/data"
    stamp="$(date -u +%Y%m%dT%H%M%SZ)"
    # The program only: data/ is made again from the national file.
    tar -C "$TARGET" --exclude=./data -czf "$BACKUPS/$stamp.tgz" .
    ln -sfn "$BACKUPS/$stamp.tgz" "$BACKUPS/previous.tgz"
    install -m 644 "$HERE/chargers_relay.py" "$TARGET/app/chargers_relay.py"
    install -m 644 "$HERE/compose.yaml" "$TARGET/compose.yaml"
    # A file left by the previous version would pass the check in place of the new one.
    find "$TARGET/data/out" -type f -name 'chargers-FR*' -delete
    (cd "$TARGET" && docker compose config --quiet)
    up
    if healthy; then
      echo "installed: $(sha256sum "$TARGET/app/chargers_relay.py" | cut -c1-12), backup $BACKUPS/$stamp.tgz"
    else
      echo "not healthy, rolling back" >&2
      "$0" rollback "$TARGET"
      exit 1
    fi
    ;;
  rollback)
    archive="$(readlink -f "$BACKUPS/previous.tgz")"
    [[ -f "$archive" ]] || { echo "no backup to roll back to" >&2; exit 1; }
    (cd "$TARGET" && docker compose down) || true
    rm -f "$TARGET/app/chargers_relay.py" "$TARGET/compose.yaml"
    tar -C "$TARGET" -xzf "$archive"
    if [[ ! -f "$TARGET/compose.yaml" ]]; then
      echo "nothing was installed before: the relay is stopped"
      exit 0
    fi
    up
    healthy && echo "rolled back to $archive" || { echo "rolled back to $archive, NOT healthy" >&2; exit 1; }
    ;;
  check)
    docker inspect -f '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{end}}' "$NAME"
    docker exec "$NAME" python3 -I -B /app/chargers_relay.py check --out /data/out
    ;;
  *) echo "unknown action $ACTION" >&2; exit 2 ;;
esac
