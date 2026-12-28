#!/bin/sh
# Non-regression checks for volt.hexoria.fr (read-only, no token, writes nothing). See docs/DEPLOIEMENT.md §4.
# Usage: deploy/check-endpoints.sh [base URL]   Exit status = number of failed checks.
# SITE_ONLY=1 skips the /telemetrie checks (site container tested alone, e.g. in CI, without Caddy nor telemetry).
B="${1:-https://volt.hexoria.fr}"
fails=0
check() { # name, expected code, curl args...
  name="$1"; want="$2"; shift 2
  got=$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "$@")
  if [ "$got" = "$want" ]; then echo "OK   $name ($got)"; else echo "FAIL $name: $got, attendu $want"; fails=$((fails + 1)); fi
}
if [ "${SITE_ONLY:-0}" != 1 ]; then
  check "telemetrie sans barre -> 308" 308 "$B/telemetrie"
  check "telemetrie tableau de bord" 200 "$B/telemetrie/"
  check "telemetrie healthz" 200 "$B/telemetrie/healthz"
  check "telemetrie lecture sans jeton refusee" 401 "$B/telemetrie/v1/stats"
  check "telemetrie suppression admin bloquee" 403 -X DELETE "$B/telemetrie/v1/sessions/x"
  # Private updates (docs/volt/UPDATES.md §3): Caddy basic_auth must answer before the site does.
  check "mises a jour privees sans identifiant refusees" 401 "$B/updates/v1/alpha.json"
fi
check "site accueil" 200 "$B/"
check "site barre finale -> 301" 301 "$B/cgu/"
check "site page inconnue -> 404" 404 "$B/page-inexistante-voltnav"
check "robots.txt" 200 "$B/robots.txt"
check "sitemap" 200 "$B/sitemap-index.xml"
check "page d'erreur non servie en 200" 404 "$B/404"
check "doublon .html -> 301" 301 "$B/cgu.html"
check "liens d'app /l/" 200 "$B/l/"
# Alpha 6 pages the app opens (VoltDataDeletion, VoltTesterActivity, VoltProfileActivity).
for page in confidentialite suppression-donnees testeurs-confidentialite testeurs invitation devenir-testeur cgu mentions-legales; do
  check "page /$page" 200 "$B/$page"
done
for page in confidentialite suppression-donnees testeurs-confidentialite testeurs invitation devenir-testeur; do
  body=$(curl -s --max-time 15 "$B/$page")
  if printf '%s' "$body" | grep -q 'class="draft"'; then echo "FAIL /$page affiche le bandeau brouillon"; fails=$((fails + 1)); fi
  if ! printf '%s' "$body" | grep -q 'contact@hexoria.fr\|contact (arobase) hexoria.fr'; then echo "FAIL /$page sans contact"; fails=$((fails + 1)); fi
done
if [ "${SITE_ONLY:-0}" != 1 ] && curl -s --max-time 15 "$B/telemetrie/" | grep -qi '<title>[^<]*VoltNav</title>' && curl -s --max-time 15 "$B/telemetrie/" | grep -q 'Interface reconstituée'; then
  echo "FAIL /telemetrie/ sert le site au lieu de la télémétrie"; fails=$((fails + 1))
fi
echo "$fails échec(s)"
exit "$fails"
