# Sourced by trip.sh, VOLT_STORY=restart: a charge followed to its end without the app being killed, then the guidance
# stopped and started again with its destination: the level at the end must be the one planned, without a new charge.
drive plan || exit
drive go 25 || exit
drive charge 50 || exit
flow "charge started, followed and corrected" scenarios/charge-begin.yaml || exit
flow "charge ended, level confirmed" scenarios/charge-end.yaml LEVEL=70 || exit
drive levels
flow "stopped, destination kept, started again" scenarios/stop-keep.yaml || exit
drive levels
drive arrival "${VOLT_ARRIVAL:-17}" 3
drive arrive
