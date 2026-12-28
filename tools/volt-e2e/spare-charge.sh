# Sourced by trip.sh, VOLT_STORY=spare: a charge is planned, then the driver reads more on the car. Three points more
# change nothing; 85 % makes the charge useless: VoltNav offers to remove it, and the route changes only with a yes.
# VOLT_ANSWER=keep: the driver keeps it, and is not asked again.
SPARE='Recharge plus nécessaire|Charge no longer needed'
spare_level() { # the level at the end told by the question, empty without a question
  local dump
  for _ in 1 2 3; do
    dump=$(adb exec-out uiautomator dump /dev/tty 2> /dev/null | grep -aoE "($SPARE)[^\"]*")
    [ -n "$dump" ] && { grep -oE '[0-9]+[^0-9]{0,4}%' <<< "$dump" | head -1 | tr -dc 0-9; return; }
    sleep 1
  done
}
never_asked() { flow "$1" scenarios/spare-silent.yaml; }

drive plan || exit
flow "level corrected to 48 %" scenarios/level.yaml LEVEL=48 || exit
never_asked "a charge still needed is not offered to be removed" || exit
drive plan kept || exit
flow "level corrected to 85 %" scenarios/level.yaml LEVEL=85 || exit
flow "the charge is told useless within a minute" scenarios/spare-asked.yaml || exit
told=$(spare_level)
say INFO "level at the end told by the question: ${told:-not read} %"
if [ "${VOLT_ANSWER:-}" = keep ]; then
  flow "the charge is kept" scenarios/spare-answer.yaml ANSWER="Keep|Garder" || exit
  drive plan kept || exit
  never_asked "the question does not come back" || exit
  drive plan kept
  drive go 5
  exit
fi
flow "the charge is removed" scenarios/spare-answer.yaml ANSWER="Remove the stop|Retirer l.arrêt" || exit
if [ -n "$told" ]; then drive arrival "$told" 3; else say FAIL "the level of the question was not read"; fail=1; fi
adb exec-out screencap -p > "$VOLT_OUT/spare-removed.png"
drive go 40 && drive levels
drive arrive
