#!/usr/bin/env bash
# wishes.sh: a trip with a charge, then normal charging asked for in « My preferences »: the plan is made again with it.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "trip with a charge" ev-plan.yaml || exit
flow "normal charging asked for, the plan follows" scenarios/wishes.yaml
