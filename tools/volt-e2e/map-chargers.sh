# Sourced by trip.sh, VOLT_STORY=map: the chargers drawn by VoltNav on the map. How many and how long they take, the map
# at three zooms on public places of Amiens, a charger to confirm touched, then those under 22 kW hidden. The emulator
# has no graphics card: how smooth the map is says nothing of a phone.
drawn() { # drawn <true|false>: the last line of the log with that choice, waited for
  local line
  for _ in $(seq 1 30); do
    line=$(grep -aoE "[0-9]+ chargers drawn, hideSlow=$1.*" "$VOLT_OUT/logcat.txt" | tail -1)
    [ -n "$line" ] && { echo "$line"; return; }
    sleep 2
  done
}
look() { # look <lat,lon> <zoom> <capture> [seconds]
  adb shell am start -W -a android.intent.action.VIEW -d "'geo:$1?z=$2'" "$VOLT_PKG" > /dev/null
  sleep "${4:-20}" # the emulator draws slowly
  adb exec-out screencap -p > "$VOLT_OUT/$3.png"
}
all=$(drawn false)
if [ "${all%% *}" -gt 40000 ] 2> /dev/null; then say "PASS $all"
else say "FAIL the chargers of the map are not drawn: ${all:-nothing in the log}"; fail=1; exit; fi
CENTRE=49.8925,2.3002
for z in 12 14; do look $CENTRE $z "map-zoom-$z"; done
look $CENTRE 16 map-zoom-16 60
# A site of 175 kW, two chargers of 22 kW and one of 11 kW around: what a driver looks for must be there.
look 49.87100,2.30300 16 map-fast 100
flow "chargers touched on the map give their power" scenarios/map-charger.yaml
# Luxembourg has no map: its chargers are drawn all the same. The fast one of Hosingen stands where the one above did.
if unzip -l "$APK" | grep -q volt/chargers_lu.tsv; then
  look 50.00680,6.08137 16 map-luxembourg 60
  flow "a charger of Luxembourg touched names its source" scenarios/map-charger-abroad.yaml || fail=1
fi
flow "chargers under 22 kW hidden from the garage" scenarios/hide-slow.yaml || exit
fast=$(drawn true)
if [ "${fast%% *}" -lt "${all%% *}" ] 2> /dev/null; then say "PASS $fast"
else say "FAIL the slow chargers are still drawn: ${fast:-nothing in the log}"; fail=1; fi
look 49.87100,2.30300 16 map-slow-hidden 60
memory map
