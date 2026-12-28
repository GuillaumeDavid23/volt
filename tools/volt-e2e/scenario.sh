# Sourced by scenarios/NAME.sh, run by e2e.sh --part scenarios: the app, the Somme map and a position in Amiens are there.
# Each scenario starts with an empty garage and ends with « SCENARIO name RESULT PASS|FAIL » in summary.txt.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"
DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
NAME=$(basename "$0" .sh)
export VOLT_OUT VOLT_PKG
mkdir -p "$VOLT_OUT/$NAME"
MAESTRO=(maestro)
[ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
fail=0

say() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }
flow() { # flow <what it checks> <file of flows/> [KEY=value ...]
  local what=$1 file=$2 kv args=() t0; shift 2
  for kv in "$@"; do args+=(-e "$kv"); done
  t0=$(date +%s)
  if timeout --kill-after=15 600 "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/$NAME/maestro" "${args[@]}" \
      "$DIR/flows/$file" >> "$VOLT_OUT/$NAME/maestro.log" 2>&1; then say "PASS $NAME: $what ($(( $(date +%s) - t0 )) s)"
  else
    say "FAIL $NAME: $what ($NAME/maestro.log)"; fail=1
    adb exec-out screencap -p > "$VOLT_OUT/$NAME/failed-$(basename "$file" .yaml).png"
    return 1
  fi
}
drive() { VOLT_OUT="$VOLT_OUT/$NAME" python3 "$DIR/drive.py" "$@" || { say "FAIL $NAME: drive $*"; fail=1; return 1; }; }
# Without the file the app takes over the car of a phone older than the garage as soon as a level was typed.
empty_garage() {
  adb shell am force-stop "$VOLT_PKG"
  adb shell "run-as $VOLT_PKG sh -c 'echo \"{\\\"version\\\":1,\\\"vehicles\\\":[]}\" > files/volt_garage.json'"
}
finish() {
  "$DIR/gps.sh" set 49.8941 2.2957
  say "SCENARIO $NAME RESULT $([ "$fail" = 0 ] && echo PASS || echo FAIL)"
  exit "$fail"
}
trap finish EXIT
