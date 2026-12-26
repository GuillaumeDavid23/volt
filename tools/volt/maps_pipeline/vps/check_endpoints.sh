#!/bin/bash
# HTTP status of every site the VPS serves, to compare before and after a change of the shared Caddy.
#   check_endpoints.sh > before.txt ; ...change... ; check_endpoints.sh > after.txt ; diff before.txt after.txt
# Hosts are read from the Caddy configuration (site addresses at the start of a block); extra URLs (paths
# of volt.hexoria.fr, ...) one per line in $EXTRA_URLS_FILE. Only status codes are printed, never a body.
set -uo pipefail
CONF=${CADDY_CONF:-"/opt/mana-metric/docker/caddy/Caddyfile.prod /opt/caddy-sites"}
hosts=$(for c in $CONF; do
  if [ -d "$c" ]; then cat "$c"/*.caddy 2> /dev/null; else cat "$c" 2> /dev/null; fi
done | sed -n 's/^\([a-z0-9][a-z0-9.,: -]*\)[[:space:]]*{[[:space:]]*$/\1/p' | tr ', ' '\n\n' |
  grep -E '^[a-z0-9-]+(\.[a-z0-9-]+)+$' | sort -u)
{ for h in $hosts; do echo "https://$h/"; done; [ -n "${EXTRA_URLS_FILE:-}" ] && cat "$EXTRA_URLS_FILE"; } |
  while read -r u; do
    [ -n "$u" ] || continue
    printf '%s %s\n' "$(curl -s -o /dev/null --max-time 15 -w '%{http_code}' "$u")" "$u"
  done
