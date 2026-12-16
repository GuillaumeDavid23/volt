#!/usr/bin/env bash
# routing.sh [--runs N]: car route calculation times on the Somme map, as a reference for the routing
# engine. The app and the map must already be on the device (e2e.sh does it). Each route opens through
# an om://route link, then the core log gives the time ("Route found, elapsed seconds") and the length.
# Writes $VOLT_OUT/routing-bench.tsv and compares the medians with routing-baseline.tsv (WARN, not FAIL:
# the times depend on the machine).
set -uo pipefail
. "$(dirname "$0")/env.sh"
RUNS=3
[ "${1:-}" = --runs ] && RUNS="$2"
mkdir -p "$VOLT_OUT"
OUT="$VOLT_OUT/routing-bench.tsv"
BASE="$(dirname "$0")/routing-baseline.tsv"
adb() { timeout "${VOLT_ADB_TIMEOUT_S:-120}" adb "$@"; }

# name  kind  from(lat,lon)  to(lat,lon)
ROUTES=(
  "amiens-gare-chu|urban|49.8906,2.3080|49.8697,2.2588"
  "abbeville-gare-hopital|urban|50.1028,1.8246|50.1180,1.8480"
  "abbeville-boufflers|rural, departmental roads|50.1054,1.8350|50.2578,2.0195"
  "amiens-abbeville|motorway A16|49.8941,2.2957|50.1054,1.8350"
  "amiens-peronne|motorway A29|49.8941,2.2957|49.9322,2.9363"
  "boufflers-amiens|rural then main roads|50.2578,2.0195|49.8941,2.2957"
)

[ "${VOLT_SKIP_BENCH:-0}" = 1 ] && ROUTES=()
ms() { awk -v s="$1" 'BEGIN { printf "%d", s * 1000 }'; }
printf 'route\tkind\trun\tcalc_ms\tlength_m\teta_s\n' > "$OUT"
fail=0
for r in "${ROUTES[@]}"; do
  IFS='|' read -r name kind from to <<< "$r"
  for run in $(seq 1 "$RUNS"); do
    adb logcat -c
    adb shell am start -a android.intent.action.VIEW \
      -d "'om://route?sll=$from&saddr=A&dll=$to&daddr=B&type=vehicle'" > /dev/null
    line=""
    for _ in $(seq 1 200); do   # 60 s at most
      line=$(adb logcat -d -s OMcore:I | grep -m1 -E "LogCode\(\): Route (found|has warnings)|LogCode\(\): .*(error|NoRoute|not found)" || true)
      [ -n "$line" ] && break
      sleep 0.3
    done
    if ! grep -q "Route found\|Route has warnings" <<< "$line"; then
      echo "FAIL $name run $run: ${line:-no route after 60 s}" | tee -a "$VOLT_OUT/summary.txt"; fail=1; continue
    fi
    sec=$(sed -n 's/.*elapsed seconds: *\([0-9.]*\).*/\1/p' <<< "$line")
    len=$(adb logcat -d -s OMcore:I | sed -n 's/.*Route length: \([0-9.]*\) meters. ETA: \([0-9.]*\) seconds.*/\1 \2/p' | head -1)
    printf '%s\t%s\t%s\t%s\t%.0f\t%.0f\n' "$name" "$kind" "$run" "$(ms "$sec")" ${len:-0 0} >> "$OUT"
  done
done
adb shell input keyevent KEYCODE_BACK

# Median of the runs per route; run 1 includes loading the routing sections, so the median skips it
# when there are 3 runs or more.
python3 -I - "$OUT" "$BASE" "$RUNS" << 'EOF' | tee -a "$VOLT_OUT/summary.txt"
import csv, statistics, sys
out, base, runs = sys.argv[1], sys.argv[2], int(sys.argv[3])
rows = list(csv.DictReader(open(out), delimiter="\t"))
baseline = {}
try:
    baseline = {r["route"]: int(r["median_ms"]) for r in csv.DictReader((l for l in open(base) if not l.startswith("#")), delimiter="\t")}
except FileNotFoundError:
    pass
for name in dict.fromkeys(r["route"] for r in rows):
    rs = [r for r in rows if r["route"] == name]
    warm = [int(r["calc_ms"]) for r in rs if runs < 3 or r["run"] != "1"] or [int(r["calc_ms"]) for r in rs]
    med = int(statistics.median(warm))
    ref = baseline.get(name)
    verdict = "" if ref is None else (" WARN slower than baseline %d ms" % ref if med > 1.5 * ref else " (baseline %d ms)" % ref)
    print("ROUTE %-24s %6.1f km  first %5d ms  median %5d ms%s" % (
        name, int(rs[0]["length_m"]) / 1000, int(rs[0]["calc_ms"]), med, verdict))
EOF
# Reroute: navigation Amiens - Abbeville, then the GPS drives 3 km off the route to the south-east.
# The core must compute a new route starting from the detour (latitude below 49.889).
DIR=$(cd "$(dirname "$0")" && pwd)
MAESTRO=(maestro)
[ -n "${ANDROID_SERIAL:-}" ] && MAESTRO+=(--device "$ANDROID_SERIAL")
if [ "${VOLT_SKIP_REROUTE:-0}" != 1 ]; then
  "$DIR/gps.sh" start 49.8941 2.2957
  if timeout --kill-after=15 300 "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/maestro-reroute" "$DIR/flows/nav-start.yaml" > "$VOLT_OUT/reroute.log" 2>&1; then
    adb logcat -c
    # One fix a second, 40 m apart (about 140 km/h): the core needs more than 10 fixes moving away from
    # the route before it rebuilds (routing_session.cpp, kOnRouteMissedCount).
    for i in $(seq 1 40); do
      "$DIR/gps.sh" set "$(awk -v i="$i" 'BEGIN { printf "%.5f %.5f", 49.8941 - i * 0.00029, 2.2957 + i * 0.00024 }')"
      sleep 1
    done
    rebuilt=""
    for _ in $(seq 1 60); do
      rebuilt=$(adb logcat -d -s OMcore:I | grep -m1 -E "CalculateRoute\(\): Calculating.*Checkpoints\(ms::LatLon\(49\.(8[0-8])" || true)
      [ -n "$rebuilt" ] && break
      sleep 0.5
    done
    if [ -n "$rebuilt" ]; then
      echo "PASS reroute: new route from the detour ($(sed -n 's/.*Checkpoints(ms::LatLon(\([^)]*\)).*/\1/p' <<< "$rebuilt"))" | tee -a "$VOLT_OUT/summary.txt"
    else
      echo "FAIL reroute: no route rebuilt from the detour" | tee -a "$VOLT_OUT/summary.txt"; fail=1
    fi
    timeout --kill-after=15 120 "${MAESTRO[@]}" test --test-output-dir "$VOLT_OUT/maestro-reroute" "$DIR/flows/nav-check.yaml" >> "$VOLT_OUT/reroute.log" 2>&1 \
      || { echo "FAIL reroute: navigation screen lost after the detour" | tee -a "$VOLT_OUT/summary.txt"; fail=1; }
  else
    echo "FAIL reroute: navigation did not start (reroute.log)" | tee -a "$VOLT_OUT/summary.txt"; fail=1
  fi
  "$DIR/gps.sh" set 49.8941 2.2957
fi
echo "ROUTING RESULT $([ $fail = 0 ] && echo PASS || echo FAIL)" | tee -a "$VOLT_OUT/summary.txt"
exit $fail
