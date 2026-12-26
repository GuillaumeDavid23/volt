#!/bin/bash
# Overnight map run on the PC (WSL2 + Docker), detached and resumable, with a clean stop at a deadline.
#   night.sh start      launch in the background (returns at once)
#   night.sh status     what is done, what runs, last log lines
#   night.sh stop       stop now (the next start resumes)
# Steps, each skipped once done: image build, IGN altitude tiles (in parallel), France coasts (from the
# repository), config, France extract, France generation (maps_generator keeps per-region status, so a
# stopped zone resumes where it was). Everything lives under $VOLTMAPS_HOME (default ~/voltmaps).
# Env: DEADLINE_UTC=HH:MM or none (default 04:50), VOLTMAPS_VERSION (default 261220: keep it across nights so the
# run resumes instead of starting a new version), VOLTMAPS_CPUS / VOLTMAPS_MEM_GB (default: 12 / 20,
# capped by what WSL sees), GUARD_DIR / GUARD_MIN_GB (stop when that drive has
# less free space, default 15 GB), REQUIRE_MOUNT (refuse to start if not a mount point), PLANET=1 to also download the planet for World/WorldCoasts (needs 250 GB).
set -uo pipefail
ACTION=${1:-status}
HERE=$(cd "$(dirname "$0")/.." && pwd)          # tools/volt/maps_pipeline
REPO=$(cd "$HERE/../../.." && pwd)
BASE=${VOLTMAPS_HOME:-$HOME/voltmaps}
W=$BASE/work
N=$BASE/night
VERSION=${VOLTMAPS_VERSION:-261220}
DEADLINE=${DEADLINE_UTC:-04:50}
PLANET_URL=https://osm-planet-eu-central-1.s3.amazonaws.com/planet/pbf/2026/planet-261214.osm.pbf
ncpu=$(nproc); memg=$(awk '/MemTotal/ {print int($2/1048576)}' /proc/meminfo)
CPUS=${VOLTMAPS_CPUS:-12}; [ "$CPUS" -gt "$ncpu" ] && CPUS=$ncpu
MEMG=${VOLTMAPS_MEM_GB:-20}; [ "$MEMG" -gt $((memg - 3)) ] && MEMG=$((memg - 3))
export VOLTMAPS_DIR=$HERE VOLTMAPS_WORK=$W VOLTMAPS_PUBLISH=$BASE/publish VOLTMAPS_SECRETS=$BASE/secrets \
       VOLTMAPS_ARCHIVE=$BASE/archive VOLTMAPS_CPUS=$CPUS VOLTMAPS_MEM_GB=$MEMG
VM() { docker compose -f "$HERE/compose.yaml" run --rm --name voltmaps-night voltmaps "$@"; }
log() { echo "$(date -u +%FT%TZ) $*" | tee -a "$N/night.log"; }

deadline_epoch() {
  local d; d=$(date -u -d "$(date -u +%F) $DEADLINE" +%s)
  [ "$d" -le "$(date +%s)" ] && d=$((d + 86400))
  echo "$d"
}
past_deadline() { [ -f "$N/deadline.reached" ]; }

# step NAME CMD... : runs once (marker NAME.done), log in NAME.log, refuses to start after the deadline.
step() {
  local name=$1; shift
  [ -f "$N/$name.done" ] && { log "$name: already done"; return 0; }
  past_deadline && { log "$name: not started (deadline)"; return 1; }
  log "$name: start"
  local t0; t0=$(date +%s)
  "$@" >> "$N/$name.log" 2>&1
  local rc=$?
  if [ $rc -eq 0 ]; then date -u +%FT%TZ > "$N/$name.done"; fi
  log "$name: rc=$rc in $(( $(date +%s) - t0 )) s"
  return $rc
}

chown_work() {  # the image runs as uid 990; docker (not sudo) changes the owner
  docker run --rm -v "$BASE":/b mirror.gcr.io/library/busybox:latest chown -R 990:990 /b/work /b/publish /b/archive
}

s_image() {
  cd "$REPO" && git submodule update --init --depth 1 --recursive \
  && docker build -f tools/volt/maps_pipeline/Dockerfile --build-arg BASE=mirror.gcr.io/library/ubuntu:24.04 \
       -t voltmaps:latest -t "voltmaps:$(git rev-parse --short HEAD)" .
}

s_alt() {
  # A previous run's container may still be working: wait for it instead of clashing on its name.
  if [ -n "$(docker ps -q -f name='^voltmaps-alt$')" ]; then
    echo "waiting for the running voltmaps-alt"
    local rc; rc=$(docker wait voltmaps-alt); echo "voltmaps-alt exited $rc"
    [ "$rc" = 0 ] && [ "$(ls "$W/alt/srtm" 2> /dev/null | wc -l)" -gt 0 ] || return 1
    docker run --rm -v "$W":/w mirror.gcr.io/library/busybox:latest chown -R 990:990 /w/alt; return 0
  fi
  docker run --rm --name voltmaps-alt --cpus "$CPUS" -v "$REPO":/repo:ro -v "$W":/w \
    ghcr.io/osgeo/gdal:ubuntu-small-latest bash -c \
    "apt-get update -qq && apt-get install -y -qq p7zip-full zip curl > /dev/null \
     && /repo/tools/volt/maps_pipeline/assets/build_altitudes.sh /w/alt && chown -R 990:990 /w/alt \
     && ls /w/alt/srtm | wc -l"
}

s_coasts() {
  mkdir -p "$N/coasts" && cd "$N/coasts" \
  && for f in latest_coasts.geom latest_coasts.rawgeom; do xz -dc "$HERE/assets/coasts-france/$f.xz" > "$f"; done \
  && sha256sum -c "$HERE/assets/coasts-france/SHA256SUMS" \
  && docker run --rm -v "$N/coasts":/c:ro -v "$W":/w mirror.gcr.io/library/busybox:latest \
       sh -c "mkdir -p /w/coasts && cp /c/latest_coasts.* /w/coasts/ && chown -R 990:990 /w/coasts"
}

s_config() {
  python3 - "$HERE/voltmaps.example.json" "$N/voltmaps.json" << 'EOF'
import json, sys
c = json.load(open(sys.argv[1]))
c["publish_remote"] = None          # nothing leaves the PC tonight
c["srtm_dir"] = "/work/alt/srtm"
c["keep_intermediate"] = False
json.dump(c, open(sys.argv[2], "w"), indent=1)
EOF
  docker run --rm -v "$N":/n:ro -v "$W":/w mirror.gcr.io/library/busybox:latest \
    sh -c "cp /n/voltmaps.json /w/voltmaps.json && chown 990:990 /w/voltmaps.json"
}

s_planet() {
  local free; free=$(df -BG --output=avail "$BASE" | tail -1 | tr -dc 0-9)
  [ "$free" -ge 250 ] || { echo "planet skipped: ${free} GB free < 250"; return 0; }
  mkdir -p "$BASE/planet" && curl -sSfL --retry 10 -C - -o "$BASE/planet/planet-261214.osm.pbf" "$PLANET_URL"
}

run_all() {
  mkdir -p "$N" "$W" "$BASE"/{publish,secrets,archive}
  echo $$ > "$N/run.pid"
  # Whatever ends the run, stop its watchdog and disk guard.
  trap 'kill "$(cat "$N/watchdog.pid" 2> /dev/null)" "$(cat "$N/guard.pid" 2> /dev/null)" 2> /dev/null' EXIT
  rm -f "$N/deadline.reached"
  local de=0; [ "$DEADLINE" = none ] || de=$(deadline_epoch)
  log "run start: version $VERSION, deadline $([ "$DEADLINE" = none ] && echo none || date -u -d @"$de" +%FT%TZ), cpus $CPUS, mem $MEMG GB, $(df -h --output=avail "$BASE" | tail -1) free"
  # Watchdog: at the deadline, stop the containers (maps_generator resumes them next time).
  # DEADLINE_UTC=none: no watchdog (interrupting the leaps restarts them from zero for that region).
  [ "$DEADLINE" = none ] && sleep infinity &
  [ "$DEADLINE" = none ] || ( sleep $((de - $(date +%s))); touch "$N/deadline.reached"
    docker stop -t 300 voltmaps-night voltmaps-alt > /dev/null 2>&1; echo "$(date -u +%FT%TZ) deadline: stopped" >> "$N/night.log" ) &
  echo $! > "$N/watchdog.pid"
  # Disk guard: the dynamic VHDX never shrinks, so stop before the host drive fills (GUARD_DIR=/mnt/d).
  if [ -n "${GUARD_DIR:-}" ]; then
    ( while sleep 300; do
        local f; f=$(df -BG --output=avail "$GUARD_DIR" | tail -1 | tr -dc 0-9)
        if [ "$f" -lt "${GUARD_MIN_GB:-15}" ]; then
          touch "$N/deadline.reached"; docker stop -t 300 voltmaps-night voltmaps-alt > /dev/null 2>&1
          echo "$(date -u +%FT%TZ) disk guard: $GUARD_DIR ${f} GB free, stopped" >> "$N/night.log"; break
        fi
      done ) &
    echo $! > "$N/guard.pid"
  fi
  chown_work
  ( step alt s_alt ) &
  local alt_pid=$!
  step image s_image || { log "image failed, see $N/image.log"; wait $alt_pid; return 1; }
  step coasts s_coasts || return 1
  step config s_config || return 1
  step fetch VM fetch || return 1
  [ "${PLANET:-0}" = 1 ] && ( step planet s_planet ) &
  wait $alt_pid
  [ -f "$N/alt.done" ] || { log "altitudes missing, generation not started"; return 1; }
  chown_work
  # Not a step marker: generation resumes each night until every zone is done.
  past_deadline && { log "generate: not started (deadline)"; return 0; }
  log "generate: start (version $VERSION)"
  local t0; t0=$(date +%s)
  VM generate --version "$VERSION" >> "$N/generate.log" 2>&1
  local rc=$?
  log "generate: rc=$rc in $(( $(date +%s) - t0 )) s, $(ls "$W/staging/$VERSION"/*.mwm 2>/dev/null | wc -l) mwm staged"
  if [ $rc -eq 0 ] && ! past_deadline; then
    step validate VM validate --version "$VERSION"
    date -u +%FT%TZ > "$N/generate.done"
  fi
  kill "$(cat "$N/watchdog.pid")" "$(cat "$N/guard.pid" 2> /dev/null)" 2> /dev/null
  log "run end"
}

case $ACTION in
  start)
    if [ -n "${REQUIRE_MOUNT:-}" ] && ! mountpoint -q "$REQUIRE_MOUNT"; then echo "$REQUIRE_MOUNT not mounted"; exit 1; fi
    mkdir -p "$N"
    if [ -f "$N/run.pid" ] && kill -0 "$(cat "$N/run.pid")" 2> /dev/null; then echo "already running"; exit 0; fi
    setsid nohup "$0" _run > "$N/nohup.out" 2>&1 < /dev/null &
    sleep 2; tail -3 "$N/night.log" ;;
  _run) run_all ;;
  stop)
    touch "$N/deadline.reached"; docker stop -t 300 voltmaps-night voltmaps-alt 2> /dev/null
    kill "$(cat "$N/watchdog.pid" 2> /dev/null)" 2> /dev/null; echo stopped ;;
  status)
    echo "== night.log"; tail -15 "$N/night.log" 2> /dev/null
    echo "== done: $(cd "$N" 2> /dev/null && ls *.done 2> /dev/null | tr '\n' ' ')"
    echo "== containers"; docker ps --format '{{.Names}} {{.Status}}' | grep voltmaps
    echo "== altitudes: $(ls "$W/alt/ign/tif" 2> /dev/null | wc -l) departements IGN, $(ls "$W/alt/srtm" 2> /dev/null | wc -l) dalles"
    echo "== zones finies: $(ls "$W/state" 2> /dev/null | grep -c "\-$VERSION.done")/$(python3 -c "import json;print(len(json.load(open('$W/state/zones.json'))))" 2> /dev/null)"
    echo "== mwm: $(ls "$W/staging/$VERSION" 2> /dev/null | grep -c mwm)/87"
    echo "== status.json"; cat "$W/state/status.json" 2> /dev/null | head -c 1500; echo
    echo "== machine"; uptime; free -g | head -2; df -h "$BASE" | tail -1
    for f in generate alt fetch image; do [ -s "$N/$f.log" ] && { echo "== $f.log"; tail -4 "$N/$f.log"; }; done ;;
  *) echo "usage: $0 start|status|stop"; exit 2 ;;
esac
