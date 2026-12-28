# Sourced by trip.sh, VOLT_STORY=restart: a full battery at the start, a charge ended with less (85 %) without the app
# being killed, then the guidance stopped and started again with its destination. The level at the end must then be the
# one of the plan made for 85 %, without a new charge. The car stands still between the levels read.
drive plan || exit
drive charge 0 || exit
# Far faster than the speed said, the drive uses next to nothing: the level planned at the stop is typed instead.
if [ "${VOLT_REAL:-}" != yes ]; then
  there=$(grep -aoE 'VoltTrip *: leg 1: .*, [0-9]+ -> [0-9]+ %' "$VOLT_OUT/logcat.txt" | tail -1 | grep -oE '[0-9]+ %$' | tr -d ' %')
  flow "level at the stop set to $there %" scenarios/level.yaml LEVEL="$there" || exit
fi
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
# The last leg of the plan costs what it costs, whatever the level at its start.
leg=$(grep -aoE 'VoltTrip *: leg [0-9]+: .*, [0-9]+ -> [0-9]+ %' "$VOLT_OUT/logcat.txt" | tail -1 | grep -oE '[0-9]+ -> [0-9]+')
planned=$((85 - ${leg%% *} + ${leg##* }))
say INFO "plan: last leg $leg %, so $planned % at the end from 85 %"
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL=85 || exit
drive levels
drive arrival "$planned" 5
flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
drive levels
drive arrival "$planned" 3
drive arrive
