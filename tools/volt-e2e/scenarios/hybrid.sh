#!/usr/bin/env bash
# hybrid.sh: a hybrid is asked for fuel only; a plug-in hybrid for its battery and its fuel, and a trip counts the battery
# first, then the fuel, in the preparation and in the guidance.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "hybrid: fuel only" scenarios/car.yaml ENERGY=Hybrid CONSUMPTION=4.8 TANK=40 || exit
flow "hybrid: litres of the trip, no battery asked" scenarios/hybrid-plan.yaml || exit
empty_garage
flow "plug-in hybrid: battery and fuel" scenarios/car.yaml "ENERGY=Plug-in hybrid" CONSUMPTION=5.5 TANK=40 KWH=8 || exit
flow "plug-in hybrid: battery first, then fuel" scenarios/plugin-plan.yaml || exit
flow "plug-in hybrid: both in the guidance" scenarios/fuel-guidance.yaml BATTERY=yes || exit
drive go 10
flow "end of the trip" scenarios/fuel-end.yaml
