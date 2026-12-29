#!/usr/bin/env bash
# night.sh: night falls during the guidance, then day comes back: the map changes its colours without ever going blank or
# losing the route. The three map themes are in the settings, Clarté first.
. "$(dirname "$0")/../scenario.sh"
empty_garage
flow "three map themes, Clarté by default" scenarios/themes.yaml
flow "guidance started" nav-start.yaml || exit
"$DIR/guidance_look.sh" || fail=1
turn() { # turn <yes|no> <what>: captures one after the other while the colours change
  local i blank=0 begun frame
  adb shell cmd uimode night "$1" > /dev/null
  begun=$(date +%s)
  for i in $(seq 1 12); do
    # Kept: the streets must stay in the old colours for the ten seconds the map may wait for the new ones.
    frame="$VOLT_OUT/$NAME/frame-$1-$(date +%H%M%S.%1N).raw"
    adb exec-out screencap > "$frame"
    if ! python3 "$DIR/guidance_look.py" --blank < "$frame"; then
      blank=$((blank + 1)); adb exec-out screencap -p > "$VOLT_OUT/$NAME/blank-$1-$i.png"
    fi
  done
  adb exec-out screencap -p > "$VOLT_OUT/$NAME/night-$1.png"
  # The streets are all read again: how long they take, the map being drawn without a graphics card here.
  until adb exec-out screencap | python3 "$DIR/guidance_look.py" --bare; do
    [ $(($(date +%s) - begun)) -ge 120 ] && { say "FAIL $NAME: $2, no street ahead of the car after two minutes"; fail=1; break; }
    sleep 1
  done
  say "INFO $NAME: $2, the streets ahead of the car are back $(($(date +%s) - begun)) s after the change at most"
  adb exec-out screencap -p > "$VOLT_OUT/$NAME/night-$1-after.png"
  gzip -1 "$VOLT_OUT/$NAME"/frame-"$1"-*.raw
  if [ "$blank" = 0 ]; then say "PASS $NAME: $2, the map never blank"
  else say "FAIL $NAME: $2, the map blank on $blank captures out of 12"; fail=1; fi
}
# The car drives: the reads of the streets it comes to are on their way when the colours change. Whether its battery
# falls as planned is not looked at here.
VOLT_OUT="$VOLT_OUT/$NAME" python3 "$DIR/drive.py" cruise 6 > "$VOLT_OUT/$NAME/cruise.txt" 2>&1 & driver=$!
sleep 15
turn yes "to the night, driving"
turn no "back to the day, driving"
kill "$driver" 2> /dev/null; wait "$driver"
"$DIR/guidance_look.sh" || fail=1
flow "end of the trip" nav-stop.yaml
