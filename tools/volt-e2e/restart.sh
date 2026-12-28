# Sourced by trip.sh, VOLT_STORY=restart: a full battery at the start, a charge ended with less (85 %) without the app
# being killed, then the guidance stopped and started again with its destination. The level at the end must then be the
# one of the plan made for 85 %, without a new charge. The car stands still between the levels read.
drive plan || exit
drive charge 0 || exit
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL=85 || exit
drive levels
flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
drive levels
planned=$(grep -oE 'VoltTrip *: leg 1: .*85 -> [0-9]+ %' "$VOLT_OUT/logcat.txt" | tail -1 | grep -oE '[0-9]+ %$' | tr -d ' %')
drive arrival "${planned:-nan}" 3
drive arrive
