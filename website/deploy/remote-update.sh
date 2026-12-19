#!/bin/sh
# Site update on the VPS, run by .github/workflows/website-deploy.yaml over SSH (or by hand, same commands).
# Touches only the voltnav-site container: never Caddy, never the telemetry. See docs/DEPLOIEMENT.md, section CI/CD.
#
#   remote-update.sh current            prints the tag of the running voltnav-site image (fails if none is running)
#   remote-update.sh install <tag>      reads `git archive <commit> website` on stdin into $SITE_DIR/releases/<tag>
#   remote-update.sh up <tag>           builds that release (if needed) and starts it, waits until it is healthy
#   remote-update.sh rollback <tag>     starts the already built image <tag> again, without building
#
# Environment: CADDY_NETWORK (required for up/rollback), SITE_DIR (default /opt/voltnav/site).
set -eu

SITE_DIR="${SITE_DIR:-/opt/voltnav/site}"
cmd="${1:-}"
tag="${2:-}"

check_tag() {
  case "$tag" in
    '' | *[!0-9a-f]*) echo "étiquette invalide : '$tag' (empreinte de commit attendue)" >&2; exit 2 ;;
  esac
}

compose() { # release tag, compose args...
  rel="$SITE_DIR/releases/$1"; shift
  [ -f "$rel/deploy/compose.yaml" ] || { echo "version absente : $rel" >&2; exit 3; }
  : "${CADDY_NETWORK:?CADDY_NETWORK manquant}"
  VOLTNAV_SITE_TAG="$(basename "$rel")" docker compose -p voltnav-site -f "$rel/deploy/compose.yaml" "$@"
}

case "$cmd" in
  current)
    img=$(docker inspect voltnav-site --format '{{.Config.Image}}' 2>/dev/null) || {
      echo "aucun conteneur voltnav-site : la première mise en place se fait à la main (DEPLOIEMENT.md §3)" >&2; exit 4; }
    echo "${img#voltnav-site:}"
    ;;
  install)
    check_tag
    rel="$SITE_DIR/releases/$tag"
    tmp="$rel.partial"
    rm -rf "$tmp"
    mkdir -p "$tmp"
    tar -x -C "$tmp" --strip-components=1
    rm -rf "$rel"
    mv "$tmp" "$rel"
    echo "installé : $rel"
    ;;
  up)
    check_tag
    compose "$tag" up -d --build --wait --wait-timeout 120
    ;;
  rollback)
    check_tag
    docker image inspect "voltnav-site:$tag" >/dev/null
    compose "$tag" up -d --no-build --wait --wait-timeout 120
    ;;
  *)
    echo "usage : $0 current | install <tag> | up <tag> | rollback <tag>" >&2
    exit 2
    ;;
esac
