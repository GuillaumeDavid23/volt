#!/usr/bin/env bash
# Installs or rolls back the search relay on the VPS (docs/volt/ONLINE_SEARCH.md). Run as root on the server, from a
# copy of this folder. Never touches Caddy: the public route (search.caddy) is a separate, reviewed step.
#   deploy.sh install  [target]   back up, install server.py + compose.yaml, recreate, wait for /healthz
#   deploy.sh rollback [target]   put back the previous installation
#   deploy.sh check    [target]   container state and /healthz from inside the container
set -euo pipefail
ACTION="${1:?install, rollback or check}"
TARGET="${2:-/opt/voltnav/search}"
HERE="$(cd "$(dirname "$0")" && pwd)"
BACKUPS="${BACKUPS:-/root/backups/voltnav-search}"
NAME=voltnav-search

healthy() {
  for _ in $(seq 1 30); do
    if docker exec "$NAME" python3 -I -c \
      "import json, urllib.request as u; assert json.load(u.urlopen('http://127.0.0.1:8787/healthz', timeout=3))['ok']" \
      >/dev/null 2>&1; then
      return 0
    fi
    sleep 1
  done
  return 1
}

up() { (cd "$TARGET" && docker compose up -d --force-recreate --remove-orphans); }

case "$ACTION" in
  install)
    mkdir -p "$TARGET" "$BACKUPS"
    stamp="$(date -u +%Y%m%dT%H%M%SZ)"
    # The whole installation, old layouts included (compose.yml, app/search_server/), for rollback and the record.
    tar -C "$TARGET" -czf "$BACKUPS/$stamp.tgz" .
    ln -sfn "$BACKUPS/$stamp.tgz" "$BACKUPS/previous.tgz"
    rm -rf "$TARGET/app.new"
    install -d -m 755 "$TARGET/app.new"
    install -m 644 "$HERE/server.py" "$TARGET/app.new/server.py"
    install -m 644 "$HERE/compose.yaml" "$TARGET/compose.yaml.new"
    rm -rf "$TARGET/app"
    mv "$TARGET/app.new" "$TARGET/app"
    mv "$TARGET/compose.yaml.new" "$TARGET/compose.yaml"
    rm -f "$TARGET/compose.yml"
    (cd "$TARGET" && docker compose config --quiet)
    up
    if healthy; then
      echo "installed: $(sha256sum "$TARGET/app/server.py" | cut -c1-12), backup $BACKUPS/$stamp.tgz"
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
    find "$TARGET" -mindepth 1 -delete
    tar -C "$TARGET" -xzf "$archive"
    up
    healthy && echo "rolled back to $archive" || { echo "rolled back to $archive, NOT healthy" >&2; exit 1; }
    ;;
  check)
    docker inspect -f '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{end}}' "$NAME"
    healthy && echo "healthz ok"
    ;;
  *) echo "unknown action $ACTION" >&2; exit 2 ;;
esac
