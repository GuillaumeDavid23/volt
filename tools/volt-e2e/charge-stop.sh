# Sourced by trip.sh, VOLT_STORY=charge: an electric trip with a charge planned, up to the charger and after it, without
# OBD2. The levels follow the car, the trip taken up too fast keeps its charge, then the charge itself. The part before
# the charger is also the check of a fix to deliver. VOLT_PARK_M: how far from the point of the charger the car is parked.
# VOLT_CHARGE_KILL=no: the app stays alive during the charge, and goes on with the route it worked out there.
kill_app() {
  adb root > /dev/null 2>&1; adb wait-for-device
  local killed; killed=$(pid); adb shell kill -9 "$killed"
  for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
}

drive plan || exit
drive cruise 4
drive go 25 || exit
drive leave || exit
drive levels
# The arrival time follows a longer charge: to compare with level-corrected.png.
adb exec-out screencap -p > "$VOLT_OUT/level-before.png"
flow "level now corrected, 4 points less" scenarios/level.yaml DROP=4 || exit
drive levels lower
kill_app
flow "trip resumed, Start tapped too early" scenarios/resume-fast.yaml || exit
drive resumed
drive plan kept || exit
memory resumed

drive charge "${VOLT_PARK_M:-0}" || exit
flow "charge started, followed and corrected" scenarios/charge-begin.yaml SLIDERS=yes || exit
drive charging
. "$DIR/charge-note.sh"
drive walk 150
if [ "${VOLT_CHARGE_KILL:-yes}" = yes ]; then
  kill_app
  flow "trip and charge resumed" scenarios/charge-resumed.yaml || exit
fi
flow "the charger of this stop is not ahead any more" scenarios/charge-not-ahead.yaml \
  STOPS="$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$VOLT_OUT/stops-before.json")"
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL="${VOLT_LEAVE_AT:-70}" || exit
drive levels
drive go 25
drive levels
drive arrive
