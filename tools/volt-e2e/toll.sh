# Sourced by trip.sh, VOLT_STORY=toll: the routes proposed towards DEST and what their tolls say (VOLT_TOLL, a regular
# expression), by day, by night, then all again without any network once the maps are there.
flow "tolls of the routes: $VOLT_TOLL" scenarios/toll.yaml DEST="$DEST" SAID="$VOLT_TOLL" NAME=toll-day || exit
adb shell cmd uimode night yes; sleep 3
flow "tolls by night" scenarios/toll-look.yaml NAME=toll-night
adb shell cmd uimode night no
online off
adb shell am force-stop "$VOLT_PKG"
open_app
flow "tolls without a network" scenarios/toll.yaml DEST="$DEST" SAID="$VOLT_TOLL" NAME=toll-offline BACK=yes
online on
