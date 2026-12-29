# Sourced by trip.sh: the states of the chargers our server gives, asked to a fake one (chargers_mock.py) the app was
# built for. VOLT_STORY=live: said without asking while the trip is prepared, the network cut 16 minutes, then every way
# the server can fail. VOLT_STORY=swap: the next charger breaks down during the guidance; it is replaced, or kept with
# VOLT_ANSWER=keep. VOLT_STORY=refresh: « refresh the state » plans the trip again only when one of its chargers broke
# down, or works again.
MODE="$VOLT_OUT/live-mode"
live() { echo "$*" > "$MODE"; }
relay_down() { kill "$RELAY" 2> /dev/null; }
live free
unzip -p "$APK" assets/volt/irve_stations.pack > "$VOLT_OUT/../stations.pack"
python3 "$DIR/chargers_mock.py" "$MODE" "$VOLT_OUT/../stations.pack" > "$VOLT_OUT/relay.log" 2>&1 & RELAY=$!
trap 'relay_down; finish' EXIT
state=scenarios/chargers-state.yaml press=scenarios/chargers-refresh.yaml
fresh='libres? sur .*dernier changement' old='trop ancien' unknown='isponibilité inconnue'
said() { # of this look only: a flow that failed before reading says nothing
  local text; text=$(sed -n '/> Flow /h;//!H;$!d;x;p' "$VOLT_OUT/maestro.log" | grep -aoE 'CHARGER .*' | grep -v copiedText | tail -1)
  local dir; dir=$(ls -d "$VOLT_OUT"/maestro/*/ | tail -1)
  say INFO "$1: ${text:-$(grep -rhaoE 'CHARGER [A-Z][^$]*' "$dir" | grep -v copiedText | head -1 | sed 's/\], insight.*//')}"
}
look() { # look <what it checks> <name> <expected>
  flow "$1" $state ASK=no NAME="$2" EXPECT="$3"; local status=$?
  said "$2"; return $status
}

if [ "$VOLT_STORY" = live ]; then
  flow "routes of the trip" trip/routes.yaml DEST="$DEST" START="${VOLT_START:-}" || exit
  look "state of the first charger said without asking, with its age" prepared "$fresh" || exit

  # The real sixteen minutes, the sheet left open: a « free » may not outlive its fifteen.
  online off; sleep 960
  look "sixteen minutes without a network, nothing touched: too old" cut "$old"
  adb shell input keyevent KEYCODE_HOME; sleep 5; open_app; sleep 5
  look "the app left and opened again, still no network: too old" cut-back "$old"
  online on; sleep 60
  look "the network is back: the state too, by itself" back "$fresh"

  # Both sources: without this the national file of the day would answer for our server.
  for t in iptables ip6tables; do adb shell "$t" -I OUTPUT -p tcp --dport 443 -j DROP; done
  adb shell iptables -S OUTPUT | grep -q "dport 443 -j DROP" || { say "FAIL the national service could not be silenced"; fail=1; exit; }
  live free; flow "asked: answered" $press NAME=press-free NEW=yes
  for mode in 503 hang drip garbage broken stale; do
    live $mode
    failures=$(grep -c "No statuses from the server" "$VOLT_OUT/logcat.txt")
    flow "server $mode: an answer within 45 s, the button usable again" $press NAME="press-$mode"
    if [ $mode != stale ] && [ "$(grep -c "No statuses from the server" "$VOLT_OUT/logcat.txt")" -le "$failures" ]; then
      say "FAIL the app saw no failure with $mode: nothing is proven"; fail=1
    fi
    look "what was known is kept with its age, or too old ($mode)" "after-$mode" "$fresh|$old"
  done
  live free; flow "the server answers again" $press NAME=press-again NEW=yes
  look "and its state is said" again "$fresh"
  live unmoved; flow "asked, states unchanged for three days" $press NAME=press-unmoved NEW=yes
  look "unchanged for three days: unknown, never free" unmoved "$unknown"
  live clash; flow "asked, states that contradict each other" $press NAME=press-clash NEW=yes
  look "made in the future, more free points than points: unknown, never free" clash "$unknown"
  say INFO "the relay was asked $(grep -c chargers-FR.json "$VOLT_OUT/relay.log") times"
  exit
fi

trip_stops() { # the charging stops of the trip prepared, « lat lon » each
  adb shell "am broadcast -n $VOLT_PKG/fr.hexoria.volt.app.VoltScenarioReceiver --es ask guidance" < /dev/null | python3 -c '
import json, re, sys
found = re.search(r"data=\"(\{.*\})\"", sys.stdin.read(), re.S)
for s in json.loads(found[1]).get("stops", []) if found else []: print(round(s["lat"], 5), round(s["lon"], 5))'
}
plans() { grep -ac "VoltTrip: stations along" "$VOLT_OUT/logcat.txt"; }
if [ "$VOLT_STORY" = refresh ]; then
  flow "routes of the trip" trip/routes.yaml DEST="$DEST" START="${VOLT_START:-}" || exit
  stops=$(trip_stops); first=$(head -1 <<< "$stops")
  [ -n "$first" ] || { say "FAIL no charging stop on the trip"; fail=1; exit; }
  same() { # same <what was asked>: 45 s later, nothing was planned again and the stops are the same
    sleep 45
    if [ "$(plans)" = "$before" ] && [ "$(trip_stops)" = "$stops" ]; then say "PASS $1: not planned again, the same $(grep -c . <<< "$stops") stops"
    else say "FAIL $1: $(($(plans) - before)) more plan(s), stops $(paste -sd';' <<< "$stops") then $(trip_stops | paste -sd';')"; fail=1; fi
  }
  before=$(plans)
  flow "asked, the same states: « Start » usable all along" $press NAME=refresh-same || fail=1
  same "the same states"
  live "busy $first"; before=$(plans)
  flow "asked, the first charger taken since: « Start » usable all along" $press NAME=refresh-busy || fail=1
  same "the first charger taken"
  look "it is said taken, for a few minutes" busy "aucune prise.*dernier changement il y a [2-9] min"
  live "out $first"; before=$(plans)
  flow "asked, the first charger out of service" $press NAME=refresh-out NEW=yes || fail=1
  sleep 10; now=$(trip_stops)
  if [ "$(plans)" -gt "$before" ] && [ -n "$now" ] && ! grep -qxF "$first" <<< "$now"; then say "PASS planned again without it: $(grep -c . <<< "$now") stops"
  else say "FAIL $(($(plans) - before)) more plan(s), stops $(paste -sd';' <<< "$now"), $first out of service"; fail=1; fi
  live free; before=$(plans)
  flow "asked, it works again" $press NAME=refresh-back NEW=yes || fail=1
  sleep 10
  if [ "$(plans)" -gt "$before" ]; then say "PASS planned again: stops $([ "$(trip_stops)" = "$stops" ] && echo "as at first" || echo "changed")"
  else say "FAIL it works again and nothing is planned again"; fail=1; fi
  exit
fi

flow "search, route, start" trip/start.yaml DEST="$DEST" TYPED="" PICK=A EAT="" START="${VOLT_START:-}" || exit
"$DIR/guidance_look.sh" || fail=1
drive plan && drive levels || exit
live out "$(python3 -c 'import json, sys; print(*json.load(open(sys.argv[1]))[0])' "$VOLT_OUT/stops-before.json")"
# The states are read every five minutes.
flow "the next charger is out of service: replace it?" scenarios/swap-asked.yaml || exit
drive plan kept || exit
if [ "${VOLT_ANSWER:-}" = keep ]; then
  flow "the charger is kept" scenarios/swap-answer.yaml ANSWER=Garder || exit
  drive plan kept || exit
  flow "the question does not come back, nor with newer states" scenarios/swap-silent.yaml
  drive plan kept && drive go 3
  exit
fi
flow "the charger is replaced" scenarios/swap-answer.yaml ANSWER=Remplacer || exit
drive replaced || exit
flow "nothing more is asked" scenarios/swap-silent.yaml
drive levels && drive charge 0
