# Sourced by trip.sh, VOLT_STORY=toll: the routes proposed towards DEST and what their tolls say (VOLT_TOLL, a regular
# expression), by day, by night, then again without any network once the maps are there. VOLT_TOLL_FROM: what the details
# must say of the price. VOLT_TOLL_2: what the routes must say for a vehicle of class 2.
flow "tolls of the routes: $VOLT_TOLL" scenarios/toll.yaml DEST="$DEST" SAID="$VOLT_TOLL" NAME=toll-day || exit
[ -n "${VOLT_TOLL_FROM:-}" ] &&
  flow "detail of the tolls: $VOLT_TOLL_FROM" scenarios/toll-detail.yaml SAID="$VOLT_TOLL_FROM" NAME=toll-day
adb shell cmd uimode night yes; sleep 3
flow "tolls by night" scenarios/toll-look.yaml NAME=toll-night
[ -n "${VOLT_TOLL_FROM:-}" ] &&
  flow "detail of the tolls by night" scenarios/toll-detail.yaml SAID="$VOLT_TOLL_FROM" NAME=toll-night
adb shell cmd uimode night no
if [ -n "${VOLT_TOLL_2:-}" ]; then
  flow "tolls of a van, class 2: $VOLT_TOLL_2" scenarios/toll-detail.yaml SAID='(?s).*' CLASS=2 THEN="$VOLT_TOLL_2" NAME=toll-2
  flow "tolls of class 1 again" scenarios/toll-detail.yaml SAID='(?s).*' CLASS=1 THEN="$VOLT_TOLL" NAME=toll-1
fi
online off
adb shell am force-stop "$VOLT_PKG"
open_app
flow "tolls without a network" scenarios/toll.yaml DEST="$DEST" SAID="$VOLT_TOLL" NAME=toll-offline BACK=yes
online on
