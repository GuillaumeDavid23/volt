# Sourced by trip.sh, VOLT_STORY=reference: a reference trip with what goes wrong on every trip. The level corrected, the
# position lost and back, no network, the app killed and the trip resumed, then the way on: to the arrival with
# VOLT_WHOLE=yes, 40 km more otherwise. Android Auto is not on this emulator: its loss is not played here.
# At a speed a car can do: the level said, then corrected, is the one of this way.
VOLT_REAL=yes drive go 5 || exit
drive levels
flow "level corrected, 4 points less" scenarios/level.yaml DROP=4 || exit
drive levels lower

"$DIR/gps.sh" silence
flow "position lost is said" interruptions/position-lost.yaml
# Back where the car was: drive.py keeps its place in this file.
"$DIR/gps.sh" start $(cut -d' ' -f1,2 "${VOLT_GPS_STATE:-$HOME/voltnav-test/gps-${ANDROID_SERIAL:-default}}/pos")
flow "guidance goes on when the position is back" interruptions/position-back.yaml || exit

online off
drive go 5 && flow "guidance without a network" interruptions/position-back.yaml
online on

drive leave && drive levels || exit
adb root > /dev/null 2>&1; adb wait-for-device
killed=$(pid); adb shell kill -9 "$killed"
for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
flow "the trip is resumed after the process was killed" interruptions/resume.yaml DEST="$DEST" || exit
drive resumed
drive levels same
if [ "${VOLT_WHOLE:-}" = yes ]; then
  drive arrive && flow "back to the map after the arrival" trip/after.yaml
else drive go 40; fi
