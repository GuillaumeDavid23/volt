#!/usr/bin/env bash
# Real screens of the iPhone app in the simulator, in French, to review the interface (docs/volt/IOS.md).
# Usage: ios_screens.sh <simulator udid> <bundle id> <region> <latitude,longitude inside the region> <output folder>
# The map comes from VoltNav's own server, into the app of the simulator, as a download by the app would leave it.
set -euo pipefail

device=$1 id=$2 region=$3 here=$4 out=$5
root=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$out"
read -r version size < <(python3 - "$root/data/volt-france/countries.json" "$region" <<'PY'
import json, sys
tree = json.load(open(sys.argv[1]))
def find(node):
    if node["id"] == sys.argv[2]:
        return node["s"]
    return next(filter(None, map(find, node.get("g", []))), None)
print(tree["v"], find(tree))
PY
)
maps="$(xcrun simctl get_app_container "$device" "$id" data)/Documents/$version"
mkdir -p "$maps"
trip="${maps%/Documents/*}/Library/Application Support/volt/volt_trip_snapshot.json"
xcrun simctl location "$device" set "$here"
xcrun simctl status_bar "$device" override --time 9:41 --batteryState charged --batteryLevel 100 || true

shot() {  # name, link opened at start (may be empty), seconds to wait
  xcrun simctl terminate "$device" "$id" 2>/dev/null || true
  # The app would open the route of the screen before, or offer its trip again.
  [ -n "${KEEP_TRIP:-}" ] || rm -f "$(dirname "$maps")/route_points.dat" "$trip"
  SIMCTL_CHILD_VOLT_OPEN_URL="$2" xcrun simctl launch --terminate-running-process "$device" "$id" \
    -AppleLanguages '(fr)' -AppleLocale fr_FR ${APP_ARGS:-} >/dev/null
  sleep "${3:-35}"
  xcrun simctl io "$device" screenshot "$out/$1.png"
}

# The first run: presentation, vehicle, maps. An argument hides that an earlier start ended it.
for page in 1 2 3; do
  APP_ARGS='-volt_first_run none' SIMCTL_CHILD_VOLT_FIRST_RUN=$page shot "light-0-premier-demarrage-$page" '' 20
done

# The map comes after: with it, the last screen above has nothing to ask. The app removes an empty folder of
# maps when it starts: made again.
mkdir -p "$maps"
curl -fsS --retry 5 --retry-all-errors -o "$maps/$region.mwm" "https://volt.hexoria.fr/maps/$version/$region.mwm"
[ "$(wc -c < "$maps/$region.mwm" | tr -d ' ')" = "$size" ] || { echo "::error::$region: not the size of the list"; exit 1; }

# Without a car first, then with this one in the garage: the home bar, the route and the guidance count on it.
shot "light-0-sans-vehicule" ''
export SIMCTL_CHILD_VOLT_GARAGE='e-208,52'

lat=${here%,*} lon=${here#*,}
there=$(python3 -c "print('%.5f,%.5f' % ($lat + 0.008, $lon + 0.012))")
for look in light dark; do
  xcrun simctl ui "$device" appearance "$look"
  shot "$look-1-carte" ''
  shot "$look-2-recherche" "om://search?query=restaurant&cll=$here&locale=fr" 45
  shot "$look-3-lieu" "om://map?ll=$there&n=Destination&z=15"
  shot "$look-4-itineraire" "om://route?sll=$here&saddr=D%C3%A9part&dll=$there&daddr=Arriv%C3%A9e&type=vehicle"
  shot "$look-5-menu" 'om://menu'
  shot "$look-6-reglages" 'om://settings'
  SIMCTL_CHILD_VOLT_GUIDE_TO="$there" shot "$look-8-guidage" '' 60
  KEEP_TRIP=1 shot "$look-15-reprise" '' 25
  SIMCTL_CHILD_VOLT_GUIDE_TO="$there" SIMCTL_CHILD_VOLT_GUIDE_COMMANDS=1 shot "$look-9-guidage-commandes" '' 60
  for screen in search maps places picker vehicle level nearest nearby packs avoid avoidform options charge note notes profile testers report; do
    SIMCTL_CHILD_VOLT_OPEN_SCREEN=$screen shot "$look-10-$screen" '' 22
  done
  SIMCTL_CHILD_VOLT_OPEN_SETTINGS=about shot "$look-7-reglages-about" '' 20
done
# The categories of the settings share the cells of the first screen: one look is enough.
xcrun simctl ui "$device" appearance light
for screen in garage navigation display privacy theme alerts; do
  SIMCTL_CHILD_VOLT_OPEN_SETTINGS=$screen shot "light-7-reglages-$screen" '' 20
done

SIMCTL_CHILD_VOLT_OPEN_SCREEN=charging shot "light-16-recharge-en-cours" '' 25
xcrun simctl terminate "$device" "$id" || true
rm -f "$(dirname "$trip")/volt_charge.txt"

SIMCTL_CHILD_VOLT_GARAGE='e-208,3' SIMCTL_CHILD_VOLT_GUIDE_TO="$there" shot "light-11-guidage-batterie-faible" '' 60

# Nearly empty, for a place across the city: the trip needs a charge, and says where. Then a charger on its own.
far=$(python3 -c "print('%.5f,%.5f' % ($lat - 0.0136, $lon + 0.0724))")
for look in light dark; do
  xcrun simctl ui "$device" appearance "$look"
  route="om://route?sll=$here&saddr=D%C3%A9part&dll=$far&daddr=Arriv%C3%A9e&type=vehicle"
  SIMCTL_CHILD_VOLT_GARAGE='e-208,12' shot "$look-12-itineraire-recharge" "$route" 45
  SIMCTL_CHILD_VOLT_GARAGE='e-208,12' SIMCTL_CHILD_VOLT_OPEN_SCREEN=trip shot "$look-13-recharges" "$route" 50
  SIMCTL_CHILD_VOLT_GARAGE='e-208,12' SIMCTL_CHILD_VOLT_OPEN_SCREEN=stay shot "$look-17-a-destination" "$route" 50
  shot "$look-14-borne" 'om://map?ll=48.86029,2.34693&n=Borne&z=16'
done
xcrun simctl ui "$device" appearance light

# The other map themes of the settings. The app is stopped first: it owns this file.
settings="$(dirname "$maps")/settings.ini"
for theme in graphite nature; do
  xcrun simctl terminate "$device" "$id" || true
  sed -i.bak '/^MapTheme=/d' "$settings"
  echo "MapTheme=$theme" >> "$settings"
  for look in light dark; do
    xcrun simctl ui "$device" appearance "$look"
    shot "theme-$theme-$look" "om://map?ll=$here&z=15"
  done
done
xcrun simctl ui "$device" appearance light
