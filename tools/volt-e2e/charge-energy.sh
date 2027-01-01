# Sourced by trip.sh, VOLT_STORY=energy: to the last charger, a charge ended at VOLT_LEAVE_AT %, then ten minutes of
# road, all at real speed (VOLT_REAL=yes): the level said at the end must stay the one planned when leaving the charger.
# Then the rest of the way.
# VOLT_SPARE=4 leaves with 4 points more than the rest of the plan takes, the route kept: the driver must be warned.
# The wind can plan more charges than one: every one is taken, the checks are those of the last.
drive plan || exit
drive levels
charges=$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$VOLT_OUT/stops-before.json")
while [ "$charges" -gt 1 ]; do
  drive charge "${VOLT_PARK_M:-0}" || exit
  flow "charge started, followed and corrected, $charges to take" scenarios/charge-begin.yaml || exit
  flow "charge ended, level confirmed, $((charges - 1)) left" scenarios/charge-end.yaml LEVEL="${VOLT_LEAVE_AT:-80}" || exit
  # What the rest of the way asks for now, from the level typed.
  drive onward 1 && drive plan || exit
  left=$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$VOLT_OUT/stops-before.json")
  [ "$left" -lt "$charges" ] || { say "FAIL $left charge(s) ahead after one of $charges was taken"; fail=1; exit; }
  charges=$left
done
[ "$charges" = 1 ] || { say "FAIL no charge ahead: nothing is proven"; fail=1; exit; }
drive charge "${VOLT_PARK_M:-0}" || exit
weather charger
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
# The last leg of the plan costs what it costs, whatever the level at its start.
leg=$(grep -aoE 'VoltTrip *: leg [0-9]+: .*, [0-9]+ -> [0-9]+ %' "$VOLT_OUT/logcat.txt" | tail -1 | grep -oE '[0-9]+ -> [0-9]+')
if [ -n "${VOLT_SPARE:-}" ]; then
  low=$((${leg%% *} - ${leg##* } + VOLT_SPARE))
  flow "charge ended too early at $low %, route kept" scenarios/charge-end.yaml LEVEL="$low" KEEP=yes || exit
  drive levels
  drive alert 10
  exit
fi
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL="$VOLT_LEAVE_AT" || exit
drive levels
planned=$((VOLT_LEAVE_AT - ${leg%% *} + ${leg##* }))
say INFO "plan: last leg $leg %, so $planned % at the end from $VOLT_LEAVE_AT %"
told=$(grep -aoE "levels: .*arrival [0-9]+" "$VOLT_OUT/summary.txt" | tail -1 | grep -oE "[0-9]+$")
drive arrival "$planned" 4
drive cruise 10
drive levels
drive arrival "$planned" 5
# The way to the end, about an hour: what was told when leaving is what the car has there. Without OBD2 the level is the
# one of our own model: this proves that the screens agree with each other over the trip, not what a real car uses.
drive go 500 && drive reached "${told:-nan}" 3
