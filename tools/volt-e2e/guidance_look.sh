#!/usr/bin/env bash
# guidance_look.sh: the guidance has just started: its route is drawn and the car followed, within about 20 s. Exit 1 if not.
set -uo pipefail
. "$(dirname "$0")/env.sh"
for _ in $(seq 1 10); do
  said=$(adb exec-out screencap | python3 "$(dirname "$0")/guidance_look.py") && { echo "PASS guidance: $said" | tee -a "$VOLT_OUT/summary.txt"; exit; }
  sleep 2
done
echo "FAIL guidance: $said" | tee -a "$VOLT_OUT/summary.txt"
adb exec-out screencap -p > "$VOLT_OUT/guidance-look-$(date +%H%M%S).png"
exit 1
