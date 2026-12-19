#!/bin/bash
# Called once a day (systemd timer, cron or the Windows Task Scheduler through wsl.exe).
# Starts the monthly release only when one is due, so a PC that was off on the 1st of the month
# catches up at its next start, and an interrupted release is resumed where it stopped.
# Settings: ~/.config/voltmaps.env (VOLTMAPS_DIR, VOLTMAPS_CPUS, VOLTMAPS_MEM, ...).
set -u
[ -f "$HOME/.config/voltmaps.env" ] && . "$HOME/.config/voltmaps.env"
DIR=${VOLTMAPS_DIR:-$HOME/volt/tools/volt/maps_pipeline}
LOG=${VOLTMAPS_WORK:-/srv/voltmaps/work}/state/scheduler.log
mkdir -p "$(dirname "$LOG")"
compose=(docker compose -f "$DIR/compose.yaml")
log() { echo "$(date -u +%FT%TZ) $*" >> "$LOG"; }

# Docker may still be starting after a boot (WSL2 + systemd, Docker Desktop).
for i in $(seq 30); do docker info >/dev/null 2>&1 && break; sleep 10; done
docker info >/dev/null 2>&1 || { log "docker unavailable"; exit 1; }

if ! "${compose[@]}" run --rm -T voltmaps due >/dev/null 2>&1; then
  log "nothing due"
  exit 0
fi
# Optional: don't start on battery (laptops); the run resumes later anyway.
if [ -r /sys/class/power_supply/AC/online ] && [ "$(cat /sys/class/power_supply/AC/online)" = 0 ]; then
  log "on battery, postponed"; exit 0
fi
log "release due, starting"
"${compose[@]}" run --rm -T voltmaps run >> "$LOG" 2>&1
rc=$?
log "run finished rc=$rc"
exit $rc
