# Sourced by trip.sh, VOLT_STORY=chargers: the state of the chargers without a network, with a
# service that never answers, for real, then hours later without a network. An old « free » is never said again.
unknown='isponibilité inconnue|vailability unknown'
said() { # the last look only
  local dir; dir=$(ls -d "$VOLT_OUT"/maestro/*/ | tail -1)
  say INFO "$1: $(grep -rhaoE 'CHARGER [A-Z][^$]*' "$dir" | head -1 | sed 's/\], insight.*//')"
}
silent() { local t; for t in iptables ip6tables; do adb shell "$t" "$1" OUTPUT -p tcp --dport 443 -j DROP; done; }
state=scenarios/chargers-state.yaml

# On the app about to be delivered: a list of the settings closed it (6.1.1).
flow "a list of the settings opens" scenarios/themes.yaml
# With a network the states come by themselves (6.2, live-chargers.sh): none has come yet.
online off
flow "routes of the trip" trip/routes.yaml DEST="$DEST" START="${VOLT_START:-}" || exit
flow "state of the chargers unknown without a network" $state ASK=no NAME=before EXPECT="$unknown" || exit
flow "asked without a network: unknown" $state NAME=offline EXPECT="$unknown" || exit
online on
silent -I
if adb shell iptables -S OUTPUT | grep -q "dport 443 -j DROP"; then
  flow "asked to a service that never answers: unknown" $state NAME=silent EXPECT="$unknown"
else say "FAIL the service could not be silenced"; fail=1; fi
# The app answers after 45 s; the connection it gave up says its failure later.
for _ in $(seq 1 12); do
  failures=$(grep -c "Availability not downloaded" "$VOLT_OUT/logcat.txt")
  [ "$failures" -ge 2 ] && break
  sleep 5
done
silent -D
if [ "$failures" -ge 2 ]; then say "PASS both failures seen by the app"
else say "FAIL $failures failure(s) in the log, 2 expected: nothing is proven"; fail=1; fi
flow "asked for real" $state NAME=real EXPECT=. || exit
said "answered"
answer=$(grep -aoE "Statuses of .*" "$VOLT_OUT/logcat.txt" | tail -1)
if [ -n "$answer" ]; then say "PASS $answer"
else say "FAIL the real service did not answer: what an old state becomes is not proven"; fail=1; exit; fi
# Three hours: past the two of an « out of service ».
online off
adb shell settings put global auto_time 0
adb shell "date @$(($(adb shell date +%s | tr -d '\r') + 10800))" > /dev/null
flow "asked again three hours later without a network" $state NAME=old EXPECT="$unknown|trop ancien|too old"
said "three hours later"
online on
