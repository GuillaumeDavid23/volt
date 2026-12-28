# Sourced by trip.sh, VOLT_STORY=energy: to the charger, a charge ended at VOLT_LEAVE_AT %, then ten minutes of road, all
# at real speed (VOLT_REAL=yes): the level said at the end must stay the one planned when leaving the charger.
drive plan || exit
drive levels
drive charge "${VOLT_PARK_M:-0}" || exit
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL="$VOLT_LEAVE_AT" || exit
drive levels
# The last leg of the plan costs what it costs, whatever the level at its start.
leg=$(grep -aoE 'VoltTrip *: leg [0-9]+: .*, [0-9]+ -> [0-9]+ %' "$VOLT_OUT/logcat.txt" | tail -1 | grep -oE '[0-9]+ -> [0-9]+')
planned=$((VOLT_LEAVE_AT - ${leg%% *} + ${leg##* }))
say INFO "plan: last leg $leg %, so $planned % at the end from $VOLT_LEAVE_AT %"
drive arrival "$planned" 4
drive cruise 10
drive levels
drive arrival "$planned" 5
