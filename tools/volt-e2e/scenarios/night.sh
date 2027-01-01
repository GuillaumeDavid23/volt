#!/usr/bin/env bash
# night.sh: night falls during the guidance, then day comes back: the map changes its colours without ever going blank or
# losing the route. The three map themes are in the settings, Clarté first.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "three map themes, Clarté by default" scenarios/themes.yaml
flow "guidance started" nav-start.yaml || exit
"$DIR/guidance_look.sh" || fail=1
turn() { # turn <yes|no> <what>: captures one after the other while the colours change
  local i blank=0
  adb shell cmd uimode night "$1" > /dev/null
  for i in $(seq 1 12); do
    adb exec-out screencap > "$VOLT_OUT/$NAME/frame.raw"
    if ! python3 "$DIR/guidance_look.py" --blank < "$VOLT_OUT/$NAME/frame.raw"; then
      blank=$((blank + 1)); adb exec-out screencap -p > "$VOLT_OUT/$NAME/blank-$1-$i.png"
    fi
  done
  rm -f "$VOLT_OUT/$NAME/frame.raw"
  adb exec-out screencap -p > "$VOLT_OUT/$NAME/night-$1.png"
  if [ "$blank" = 0 ]; then say "PASS $NAME: $2, the map never blank"
  else say "FAIL $NAME: $2, the map blank on $blank captures out of 12"; fail=1; fi
}
turn yes "to the night"
turn no "back to the day"
"$DIR/guidance_look.sh" || fail=1
flow "end of the trip" nav-stop.yaml
