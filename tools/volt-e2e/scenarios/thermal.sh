#!/usr/bin/env bash
# thermal.sh: a petrol car typed by hand, from the garage to the guidance: its consumption and tank, the litres and the
# cost of a trip, the economic profile that never burns more, then the fuel left while driving. No battery anywhere.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "petrol car, consumption, tank and level" scenarios/car.yaml ENERGY=Petrol CONSUMPTION=6.5 TANK=40 || exit
flow "litres and cost of the trip, economic profile" scenarios/thermal-plan.yaml || exit
flow "fuel left in the guidance" scenarios/fuel-guidance.yaml BATTERY=no || exit
# At real speed: the fuel burnt is counted from the speed and the time, so a car that leaps burns almost nothing.
VOLT_REAL=yes drive go 10 && flow "fuel left after 10 km" scenarios/fuel-driven.yaml
flow "end of the trip, usual profile again" scenarios/fuel-end.yaml
