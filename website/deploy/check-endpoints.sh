#!/bin/sh
# Non-regression checks for volt.hexoria.fr (read-only, no token, writes nothing). See docs/DEPLOIEMENT.md §4.
# Usage: deploy/check-endpoints.sh [base URL]   Exit status = number of failed checks.
B="${1:-https://volt.hexoria.fr}"
fails=0
check() { # name, expected code, curl args...
  name="$1"; want="$2"; shift 2
  got=$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "$@")
  if [ "$got" = "$want" ]; then echo "OK   $name ($got)"; else echo "FAIL $name: $got, attendu $want"; fails=$((fails + 1)); fi
}
check "telemetrie sans barre -> 308" 308 "$B/telemetrie"
check "telemetrie tableau de bord" 200 "$B/telemetrie/"
check "telemetrie healthz" 200 "$B/telemetrie/healthz"
check "telemetrie lecture sans jeton refusee" 401 "$B/telemetrie/v1/stats"
check "telemetrie suppression admin bloquee" 403 -X DELETE "$B/telemetrie/v1/sessions/x"
check "site accueil" 200 "$B/"
check "site barre finale -> 301" 301 "$B/cgu/"
check "site page inconnue -> 404" 404 "$B/page-inexistante-voltnav"
check "robots.txt" 200 "$B/robots.txt"
check "sitemap" 200 "$B/sitemap-index.xml"
if curl -s --max-time 15 "$B/telemetrie/" | grep -qi '<title>[^<]*VoltNav</title>' && curl -s --max-time 15 "$B/telemetrie/" | grep -q 'Interface reconstituée'; then
  echo "FAIL /telemetrie/ sert le site au lieu de la télémétrie"; fails=$((fails + 1))
fi
echo "$fails échec(s)"
exit "$fails"
