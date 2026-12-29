# Sourced by trip.sh, VOLT_STORY=restart: a full battery at the start, a charge ended with less (95 %) without the app
# being killed, then the guidance stopped and started again with its destination. The level at the end must then be the
# one of the plan made for 95 %, without a new charge. The car stands still between the levels read.
# VOLT_STORY=thirsty: the car comes to the charger with 8 points less than planned and leaves with 5 points less than
# the plan asks, too little by far at that rate: a stop is added. What the car used must count in the new plan, and still do
# once the guidance was stopped and started again, then once the app was killed and the trip resumed. The next trip,
# elsewhere and later, must not count it.
# VOLT_MORE=8 with restart: as thirsty, but no stop is added: the level said by the guidance must be the one of the
# charging screen at once, after minutes of road, once started again, and once resumed.
# VOLT_LEAVE_AT with thirsty: another level at the start again, at most, for a stop added close to the end.
# VOLT_ARRIVE=12 with it: the car leaves with what brings it there at that level, under the reserve but not worth a stop.
MORE="${VOLT_MORE:-0}" LEAVE=95
killed_and_resumed() {
  sleep 40 # what the trip showed is saved twice a minute
  local killed; killed=$(pid); adb shell kill -9 "$killed"
  for _ in $(seq 1 50); do [ "$(pid)" != "$killed" ] && break; sleep 0.2; done
  flow "the trip is resumed after the process was killed" interruptions/resume.yaml DEST="$DEST" || exit
  drive levels same
}
[ "$VOLT_STORY" = thirsty ] && MORE=8
legs() { grep -aoE 'VoltTrip *: leg [0-9]+: .*, [0-9]+ -> [0-9]+ %' "$VOLT_OUT/logcat.txt"; }
# kWh per km of lines of the log, all together: « leg 2: 106-257 km, 33,3 kWh, 84 -> 15 % ».
rate() { tr ',' '.' | sed -nE 's/.*: ([0-9.]+)-([0-9.]+) km\. ([0-9.]+) kWh.*/\1 \2 \3/p' | awk '{ kwh += $3; km += $2 - $1 } END { printf "%.4f", kwh / km }'; }
# What the car used over what was predicted, as the app keeps it for the trip; 1 in a version that does not.
used() {
  local kept; kept=$(adb shell cat "/data/data/$VOLT_PKG/shared_prefs/${VOLT_PKG}_preferences.xml" 2> /dev/null \
    | sed -nE 's/.*name="volt_trip_energy">([^<]*)<.*/\1/p' | cut -d';' -f4)
  echo "${kept:-1}"
}

drive plan || exit
drive charge 0 || exit
# Far faster than the speed said, the drive uses next to nothing: the level planned at the stop is typed instead.
if [ "${VOLT_REAL:-}" != yes ]; then
  there=$(legs | grep -aF ': leg 1:' | tail -1 | grep -oE '[0-9]+ %$' | tr -d ' %')
  flow "level at the stop set to $((there - MORE)) %, $there planned" scenarios/level.yaml LEVEL="$((there - MORE))" || exit
fi
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
# The last leg of the plan costs what it costs, whatever the level at its start, times what the car showed so far.
last=$(legs | tail -1) leg=$(legs | tail -1 | grep -oE '[0-9]+ -> [0-9]+') ratio=$(used)
[ "$VOLT_STORY" = thirsty ] && LEAVE=${VOLT_LEAVE_AT:-$((${leg%% *} - 5))}
[ -n "${VOLT_ARRIVE:-}" ] && LEAVE=$(awk -v from="${leg%% *}" -v to="${leg##* }" -v r="$ratio" -v end="$VOLT_ARRIVE" 'BEGIN { printf "%.0f", end + (from - to) * r }')
# The charger of the moment may be so close to the end that no stop is missing: 3 % left there always asks for one.
[ "$VOLT_STORY" = thirsty ] && LEAVE=$(awk -v from="${leg%% *}" -v to="${leg##* }" -v r="$ratio" -v at="$LEAVE" \
  'BEGIN { need = 3 + (from - to) * r; printf "%.0f", at < need ? at : need }')
before=$(legs | wc -l)
planned=$(awk -v from="${leg%% *}" -v to="${leg##* }" -v r="$ratio" -v at="$LEAVE" 'BEGIN { printf "%.0f", at - (from - to) * r }')
say INFO "plan: last leg $leg %, the car used $ratio times what was predicted, so $planned % at the end from $LEAVE %"
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL="$LEAVE" UNDER="${VOLT_ARRIVE:+yes}" STAYS=yes || exit
[ -n "${VOLT_ARRIVE:-}" ] && { drive onward 1 || exit; }
# The road really built may take more than the one estimated: a charge asked for then is right, and said within seconds.
say INFO "checks of the new route: $(grep -aoE '^[0-9-]+ [0-9:.]+|Stop added while driving|New route from .*|Search BREAKDOWN.*' "$VOLT_OUT/logcat.txt" | grep -B1 -E '^(Stop added|New route|Search)' | grep -v '^--' | paste -sd' ' | cut -c1-600)"
# The window of the charging screen and the guidance that follows say the same arrival.
window=$(grep -rhaE 'WINDOW .*%' "$VOLT_OUT/maestro" | tail -1 | grep -oE '(vers|about).[0-9]+.% \(estim' | tail -1 | grep -oE '[0-9]+')
if [ -n "$window" ]; then say INFO "the charging screen said $window % at the end"; drive arrival "$window" 2 any
else say INFO "the arrival said by the charging screen could not be read"; fi
if [ "$VOLT_STORY" = thirsty ]; then
  drive plan || exit
  # The charger accepted in the window is the one driven to, at once and later: it was once replaced without a word.
  drive onward 1 || exit
  sleep 60
  drive plan kept || exit
  drive levels
  flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
  drive levels same
  # A stop added without leaving the guidance writes no plan in the log: the trip prepared again does, at the same levels.
  # The whole way left, as the last leg was: its first part alone may be the flat or the slow one.
  new=$(legs | tail -n "+$((before + 1))" | awk '/: leg 1:/ { all = "" } { all = all $0 "\n" } END { printf "%s", all }')
  text="$(rate <<< "$last") kWh/km planned, $(rate <<< "$new") once the stops changed, $ratio times more used"
  if ! awk -v r="$ratio" 'BEGIN { exit !(r > 1.04) }'; then say "FAIL thirsty: the car did not use more, nothing is proven: $text"; fail=1
  elif awk -v a="$(rate <<< "$last")" -v b="$(rate <<< "$new")" -v r="$ratio" 'BEGIN { exit !(b > a * r * 0.96) }'; then say "PASS thirsty: $text"
  else say "FAIL thirsty: forgotten in the new plan: $text"; fail=1; fi
  killed_and_resumed
  say INFO "the car used $(used) times what was predicted, $ratio before"
  # Another trip 11 minutes later: the same one is prepared again with the memory erased, and must say the same.
  flow "the trip is ended" scenarios/trip-ended.yaml || exit
  adb shell settings put global auto_time 0
  adb shell "date @$(($(adb shell date +%s | tr -d '\r') + 660))" > /dev/null
  flow "another trip, later" trip/start.yaml DEST="Le Havre" PICK=A EAT="" START="" || exit
  drive levels
  flow "the other trip is ended" scenarios/trip-ended.yaml || exit
  adb shell am force-stop "$VOLT_PKG"
  prefs="/data/data/$VOLT_PKG/shared_prefs/${VOLT_PKG}_preferences.xml"
  adb shell "sed '/volt_trip_energy/d' $prefs > /data/local/tmp/prefs && cat /data/local/tmp/prefs > $prefs"
  [ "$(used)" = 1 ] || { say "FAIL the memory of the trip is not erased: nothing is proven"; fail=1; }
  open_app
  flow "the same trip without any memory" trip/start.yaml DEST="Le Havre" PICK=A EAT="" START="" || exit
  drive levels same
  exit
fi
drive levels
if [ -n "${VOLT_ARRIVE:-}" ]; then
  # Proof of what the guidance shows once the driver has left under the reserve.
  adb exec-out screencap -p > "$VOLT_OUT/left-under-reserve.png"
  adb exec-out uiautomator dump /dev/tty 2> /dev/null | grep -aoE '(text|content-desc)="[^"]+"' > "$VOLT_OUT/left-under-reserve.txt"
fi
if [ "$MORE" != 0 ]; then
  # A stop added without leaving the guidance writes no new plan in the log.
  if [ -n "$window" ] && { [ "$(legs | wc -l)" -gt "$before" ] || grep -aq 'Stop added while driving' "$VOLT_OUT/logcat.txt"; }; then
    # Not enough for this car even so: the stops were changed, and the arrival is the one of the new plan.
    say INFO "stops changed when leaving: $window % expected at the end, no longer $planned %"
    planned=$window
    stops=any
  fi
  drive arrival "$planned" 2 ${stops:-none}
  drive cruise 5
  drive levels
  drive arrival "$planned" 3 ${stops:-none}
  flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
  if [ -n "${VOLT_ARRIVE:-}" ]; then
    # Left under the reserve on purpose: prepared again, the trip gets the charge that keeps it, and shows it.
    drive plan && drive levels && drive arrival 23 8 any
  else drive levels same; fi
  killed_and_resumed
  exit
fi
drive arrival "$planned" 5
flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
drive levels same
drive arrival "$planned" 5
drive arrive
