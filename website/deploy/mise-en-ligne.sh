#!/bin/sh
# Première mise en ligne du site sur le VPS, à lancer À LA MAIN par Guillaume (root ou sudo), étape par étape.
# Ne touche jamais à la télémétrie : seul le bloc final « respond "VoltNav" 200 » du fichier Caddy du domaine change.
#
#   sh mise-en-ligne.sh releve      lecture seule : fichier Caddy du domaine, réseaux Docker, espace disque
#   sh mise-en-ligne.sh installer   télécharge le site (commit figé), construit et démarre le conteneur voltnav-site
#                                   (rien de public : il n'est joignable que par Caddy, sur le réseau interne)
#   sh mise-en-ligne.sh basculer    sauvegarde le fichier Caddy, remplace le bloc final, valide, recharge à chaud,
#                                   puis vérifie télémétrie + site ; au moindre échec, remet l'ancien fichier
#   sh mise-en-ligne.sh retour      remet le dernier fichier Caddy sauvegardé et recharge (retour à « VoltNav »)
#
# Variables (valeurs par défaut entre parenthèses) : COMMIT (obligatoire pour installer, donné par Claude), CADDY (mana-metric-caddy-1),
# SITES_DIR (/opt/caddy-sites), CADDYFILE (/etc/caddy/Caddyfile, chemin DANS le conteneur Caddy), SITE_DIR (/opt/voltnav/site).
set -eu

REPO="https://github.com/GuillaumeDavid23/volt.git"
BRANCH="claude/project-thread-q35t5s"
COMMIT="${COMMIT:-}"
CADDY="${CADDY:-mana-metric-caddy-1}"
SITES_DIR="${SITES_DIR:-/opt/caddy-sites}"
CADDYFILE="${CADDYFILE:-/etc/caddy/Caddyfile}"
SITE_DIR="${SITE_DIR:-/opt/voltnav/site}"
BACKUP_DIR="/root/backups/voltnav"
DOMAIN="volt.hexoria.fr"
OLD_LINE='respond "VoltNav" 200'
NEW_LINE='reverse_proxy voltnav-site:8080'
TAG=$(printf '%s' "$COMMIT" | cut -c1-8)

die() { echo "ARRÊT : $*" >&2; exit 1; }
domain_file() {
  n=$(grep -l "$DOMAIN" "$SITES_DIR"/*.caddy 2>/dev/null | wc -l)
  [ "$n" = 1 ] || die "$n fichier(s) de $SITES_DIR mentionnent $DOMAIN (1 attendu) : envoie la sortie de « releve » à Claude"
  grep -l "$DOMAIN" "$SITES_DIR"/*.caddy
}
networks_of() { docker inspect "$1" --format '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}'; }
shared_network() { # the network on which Caddy already reaches the telemetry container
  for a in $(networks_of "$CADDY"); do for b in $(networks_of voltnav-telemetry); do [ "$a" = "$b" ] && { echo "$a"; return; }; done; done
  die "aucun réseau commun entre $CADDY et voltnav-telemetry"
}
caddy_reload() {
  docker exec "$CADDY" caddy validate --config "$CADDYFILE" --adapter caddyfile >/dev/null 2>&1 || return 1
  docker exec "$CADDY" caddy reload --config "$CADDYFILE" --adapter caddyfile
}

case "${1:-}" in
  releve)
    echo "== conteneurs"; docker ps --format '{{.Names}}\t{{.Image}}\t{{.Status}}'
    echo "== fichiers Caddy qui mentionnent $DOMAIN"; grep -l "$DOMAIN" "$SITES_DIR"/*.caddy || true
    for f in $(grep -l "$DOMAIN" "$SITES_DIR"/*.caddy 2>/dev/null); do echo "---- $f"; cat "$f"; done
    echo "== ligne à remplacer (doit apparaître exactement 1 fois)"; grep -c "$OLD_LINE" $(grep -l "$DOMAIN" "$SITES_DIR"/*.caddy 2>/dev/null) || true
    echo "== réseaux : $CADDY = $(networks_of "$CADDY") ; voltnav-telemetry = $(networks_of voltnav-telemetry)"
    echo "== Caddyfile dans le conteneur"; docker exec "$CADDY" ls -l "$CADDYFILE" || true
    echo "== validation de la config actuelle"; docker exec "$CADDY" caddy validate --config "$CADDYFILE" --adapter caddyfile 2>&1 | tail -2 || true
    echo "== disque"; df -h / | tail -1
    echo "== outils"; for t in git docker curl; do command -v "$t" >/dev/null && echo "$t ok" || echo "$t ABSENT"; done
    docker compose version 2>/dev/null | head -1 || echo "docker compose ABSENT"
    ;;
  installer)
    [ -n "$COMMIT" ] || die "COMMIT non renseigné (valeur donnée par Claude)"
    net=$(shared_network)
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    git clone -q --depth 1 --filter=blob:none --sparse --branch "$BRANCH" "$REPO" "$tmp/src"
    git -C "$tmp/src" sparse-checkout set website
    head=$(git -C "$tmp/src" rev-parse HEAD)
    case "$head" in "$COMMIT"*) ;; *) die "la branche est à $head, pas au commit validé $COMMIT (demande la bonne valeur à Claude)" ;; esac
    mkdir -p "$SITE_DIR"
    cp "$tmp/src/website/deploy/remote-update.sh" "$SITE_DIR/remote-update.sh"
    git -C "$tmp/src" archive HEAD website | SITE_DIR="$SITE_DIR" sh "$SITE_DIR/remote-update.sh" install "$TAG"
    CADDY_NETWORK="$net" SITE_DIR="$SITE_DIR" sh "$SITE_DIR/remote-update.sh" up "$TAG"
    if docker exec "$CADDY" wget -qO- http://voltnav-site:8080/ 2>/dev/null | grep -q 'VoltNav'; then
      echo "OK : voltnav-site ($TAG) répond à Caddy sur le réseau $net. Rien n'est encore public."
    else
      die "voltnav-site ne répond pas à Caddy (docker logs voltnav-site)"
    fi
    ;;
  basculer)
    docker inspect voltnav-site >/dev/null 2>&1 || die "lance d'abord « installer »"
    f=$(domain_file)
    [ "$(grep -c "$OLD_LINE" "$f")" = 1 ] || die "la ligne « $OLD_LINE » n'apparaît pas exactement une fois dans $f"
    mkdir -p "$BACKUP_DIR"
    bak="$BACKUP_DIR/$(basename "$f").$(date +%Y%m%d-%H%M%S)"
    cp -p "$f" "$bak"
    echo "sauvegarde : $bak"
    sed "s|$OLD_LINE|$NEW_LINE|" "$bak" > "$f"
    diff -u "$bak" "$f" || true
    restore() { cp -p "$bak" "$f"; caddy_reload || true; echo "ancien fichier remis : $f" >&2; }
    caddy_reload || { restore; die "config Caddy refusée, rien n'a changé"; }
    sleep 3
    chk="$SITE_DIR/releases/$(docker inspect voltnav-site --format '{{.Config.Image}}' | sed 's/^voltnav-site://')/deploy/check-endpoints.sh"
    if sh "$chk" "https://$DOMAIN"; then
      echo "EN LIGNE : https://$DOMAIN (télémétrie vérifiée). Retour arrière : sh $0 retour"
    else
      restore; die "un contrôle a échoué : retour à l'état précédent fait"
    fi
    ;;
  retour)
    f=$(domain_file)
    bak=$(ls -t "$BACKUP_DIR/$(basename "$f")".* 2>/dev/null | head -1) || true
    [ -n "$bak" ] || die "aucune sauvegarde dans $BACKUP_DIR"
    cp -p "$bak" "$f"
    caddy_reload && echo "retour fait avec $bak"
    ;;
  *)
    sed -n '2,12p' "$0"; exit 2 ;;
esac
