#!/usr/bin/env bash
# drive.sh: an electric trip whose battery falls faster than planned. The arrival follows the level, a charge is proposed
# over the guidance, refused without being asked again, then accepted once it is clearly worse.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "electric trip started" nav-start.yaml || exit
drive go 8 && drive leave
flow "level corrected, much lower" scenarios/level.yaml DROP=30 || exit
flow "charge proposed, refused, not asked again" scenarios/charge-refused.yaml || exit
flow "level corrected again, lower still" scenarios/level.yaml DROP=5 || exit
flow "charge proposed again, added to the route" scenarios/charge-accepted.yaml
flow "end of the trip" nav-stop.yaml
