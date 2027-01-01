#!/usr/bin/env bash
# reroute.sh: a slowdown measured on the route followed makes another route of the trip worth taking. It is proposed over
# the guidance: refused, the route stays and nothing is asked again; accepted, the real engine builds the other one while
# the guidance goes on. The slowdown is made up (VoltScenarioReceiver), the phone has no network.
. "$(dirname "$0")/../scenario.sh"
empty_garage
# From Camon the motorway and the toll-free road part after 11 minutes. From the middle of Amiens they do after 54 s:
# too late to ask, by the rules of LiveRoutes.
"$DIR/gps.sh" set 49.8890 2.3440
jam() {
  local said
  said=$(adb shell am broadcast -n "$VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver" --ei jam 2 | tr -d '\r')
  if grep -q 'data="[0-9]' <<< "$said"; then say "PASS $NAME: slowdown put on the route"
  else say "FAIL $NAME: no slowdown on the route ($(tail -1 <<< "$said"))"; fail=1; return 1; fi
}
flow "guidance started" nav-start.yaml || exit
drive axis && jam || exit
flow "another route proposed, refused, not asked again" scenarios/route-kept.yaml || exit
drive rerouted no
flow "end of the first trip" nav-stop.yaml || exit
flow "guidance started again" nav-start.yaml || exit
drive axis && jam || exit
flow "another route proposed, accepted" scenarios/route-changed.yaml || exit
drive rerouted && drive go 5
flow "end of the trip" nav-stop.yaml
