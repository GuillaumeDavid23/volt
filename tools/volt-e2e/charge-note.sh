# Sourced by charge-stop.sh, the charge under way: its notification, « + 5 min » then « + 10 min » pressed in the shade as
# on a phone. Each press must move the time to leave by as much, and the target up. Read from Android, not from the app.
note() { # the title of the notification of the charge: « Recharge : 80 % vers 14:32 »
  adb shell dumpsys notification --noredact | tr -d '\r' | python3 "$DIR/charge_note.py" title
}
before=$(note)
if [ -z "$before" ]; then say "FAIL no notification of the charge"; fail=1
else
  say "PASS notification of the charge: $before"
  adb shell cmd statusbar expand-notifications; sleep 3
  adb exec-out screencap -p > "$VOLT_OUT/note-shade.png"
  for minutes in 5 10; do
    flow "« + $minutes min » pressed in the notification" scenarios/charge-note.yaml MINUTES="$minutes" || break
    after=$before
    for _ in $(seq 1 10); do after=$(note); [ "$after" != "$before" ] && break; sleep 1; done
    adb exec-out screencap -p > "$VOLT_OUT/note-plus-$minutes.png"
    said=$(python3 "$DIR/charge_note.py" compare "$before" "$after" "$minutes") || fail=1
    say "$said"
    before=$after
  done
  adb shell cmd statusbar collapse; sleep 2
fi
