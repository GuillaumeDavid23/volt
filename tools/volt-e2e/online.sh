#!/usr/bin/env bash
# online.sh: the online search on the emulator when its service fails (docs/volt/ONLINE_SEARCH.md). A fake service
# (online_mock.py) answers each way the relay can fail; for each, the local rows must be the same as with the online
# search off, stay in place, and no error is shown. The « ok » mode proves the online row does come on this install.
# The app and the Somme map must already be on the device (e2e.sh does it). Exit 0 when every case passes.
set -uo pipefail
. "$(dirname "$0")/env.sh"
DIR=$(cd "$(dirname "$0")" && pwd)
OUT="$VOLT_OUT/online"; mkdir -p "$OUT"
PORT="${VOLT_ONLINE_PORT:-8787}"
QUERY="${VOLT_ONLINE_QUERY:-gare abbeville}"
WITNESS="Témoin en ligne"
MAESTRO=(maestro); [ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
RECEIVER="$VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver"
fail=0
log() { echo "$*" | tee -a "$VOLT_OUT/summary.txt"; }

echo ok > "$OUT/mode"
python3 "$DIR/online_mock.py" "$OUT/mode" "$PORT" > "$OUT/mock.log" 2>&1 &
MOCK=$!
cleanup() {
  kill "$MOCK" 2> /dev/null
  adb shell am broadcast -n "$RECEIVER" --es online off > /dev/null 2>&1
}
trap cleanup EXIT
adb shell cmd connectivity airplane-mode disable > /dev/null 2>&1
"$DIR/gps.sh" start 50.1054 1.8352 > /dev/null 2>&1 # Abbeville

# read_screen <file>: Android sometimes answers « null root node » in place of the screen; that is no list of rows, so
# the screen is read again, three times at most.
read_screen() {
  local i
  for i in 1 2 3; do
    adb exec-out uiautomator dump /dev/tty > "$1" 2> /dev/null
    grep -q '<hierarchy' "$1" && return 0
  done
  log "WARN online: the screen could not be read ($(basename "$1"))"
}

# rows <name>: types the query from a fresh start, reads the list 3 s and 6 s later (local search over by then).
rows() {
  if ! timeout --kill-after=15 240 "${MAESTRO[@]}" test --test-output-dir "$OUT/maestro-$1" -e QUERY="$QUERY" \
      "$DIR/flows/online/type.yaml" >> "$OUT/maestro.log" 2>&1; then
    log "FAIL online $1: could not type the search (online/maestro.log)"; fail=1; return 1
  fi
  local t0; t0=$(date +%s.%N)
  sleep 3; read_screen "$OUT/$1-3s.xml"
  sleep "$(python3 -c "import time; print(max(0, 6 - (time.time() - $t0)))")"
  read_screen "$OUT/$1-6s.xml"
  adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null
  python3 "$DIR/online_rows.py" < "$OUT/$1-3s.xml" > "$OUT/$1-3s.txt"
  python3 "$DIR/online_rows.py" < "$OUT/$1-6s.xml" > "$OUT/$1-6s.txt"
  python3 "$DIR/online_rows.py" errors < "$OUT/$1-6s.xml" > "$OUT/$1-errors.txt"
  # Online rows come below the local ones (often dozens): scroll to the end of the list, reading every screen,
  # until a swipe shows nothing new. The first swipe may only open the sheet.
  : > "$OUT/$1-end.txt"
  local i prev="" cur seen
  for i in $(seq 1 25); do
    adb shell input swipe 540 2000 540 700 300 > /dev/null 2>&1; sleep 1
    read_screen "$OUT/$1-end.xml"
    cur=$(python3 "$DIR/online_rows.py" < "$OUT/$1-end.xml")
    printf '%s\n' "$cur" >> "$OUT/$1-end.txt"
    python3 "$DIR/online_rows.py" errors < "$OUT/$1-end.xml" >> "$OUT/$1-errors.txt"
    # Not the titles: eight « Rue d'Abbeville » follow eight others, their villages and distances tell them apart.
    seen=$(grep -o ' text="[^"]*"' "$OUT/$1-end.xml")
    [ -n "$seen" ] && [ "$seen" = "$prev" ] && break
    prev=$seen
  done
  adb exec-out screencap -p > "$OUT/$1-end.png" 2> /dev/null
  echo "$i swipes, $(sort -u "$OUT/$1-end.txt" | grep -c .) distinct titles" > "$OUT/$1-end-count.txt"
}

rows off || exit 1
[ -s "$OUT/off-6s.txt" ] || { log "FAIL online: no local row for « $QUERY » with the online search off"; exit 1; }
adb shell am broadcast -n "$RECEIVER" --es online "http://10.0.2.2:$PORT/v1/search" | grep -q '"active": true' \
  || { log "FAIL online: the debug receiver could not switch the online search on"; exit 1; }

for m in ok 504 429 drop hang slow; do
  echo "$m" > "$OUT/mode"
  rows "$m" || continue
  local_6s=$(grep -vxF "$WITNESS" "$OUT/$m-6s.txt")
  problems=()
  [ -s "$OUT/$m-errors.txt" ] && problems+=("error shown: $(paste -sd'|' "$OUT/$m-errors.txt")")
  if [ "$m" = ok ]; then
    cat "$OUT/ok-6s.txt" "$OUT/ok-end.txt" | grep -qxF "$WITNESS" || problems+=("the online row never came")
  else
    cat "$OUT/$m-6s.txt" "$OUT/$m-end.txt" | grep -qxF "$WITNESS" \
      && problems+=("an online row came (late or failed answer shown)")
    cmp -s "$OUT/$m-3s.txt" "$OUT/$m-6s.txt" || problems+=("rows moved between 3 s and 6 s")
  fi
  [ "$local_6s" = "$(cat "$OUT/off-6s.txt")" ] || problems+=("local rows differ from the online search off")
  if [ ${#problems[@]} = 0 ]; then log "PASS online $m"
  else log "FAIL online $m: $(IFS=';'; echo "${problems[*]}")"; fail=1; fi
done
grep -c POST "$OUT/mock.log" | xargs -I{} echo "requests seen by the fake service: {}" >> "$VOLT_OUT/summary.txt"
exit $fail
