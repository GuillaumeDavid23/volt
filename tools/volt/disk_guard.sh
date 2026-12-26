#!/usr/bin/env bash
# Keeps VoltNav's footprint on a developer PC (WSL) under a cap, and refuses to start a build or a
# campaign when the cap or the free space of the Windows drive would be crossed.
#   disk_guard.sh check   measure; above VOLT_DISK_CAP_GB clean first; exit 1 only under VOLT_MIN_FREE_GB free on C:
#   disk_guard.sh clean   remove what a later build or campaign remakes, then measure
#   disk_guard.sh report  measure only, one line per place
# Never removes: .git, a tracked or untracked source file, a key, an APK listed in VOLT_KEEP, a folder of
# another project. Only build outputs, old APKs, compressed old logs and capped caches.
# Called by tools/volt-e2e/env.sh and by the Gradle init script ~/.gradle/init.d/volt-disk-guard.gradle
# (installed by `disk_guard.sh install`), so every build and campaign checks it.
set -uo pipefail

# Measured 25/12: SDK 12 GB + two AVDs 21 + objects clone 7.5 + OSM extracts 7.5 + one build copy 12 = ~60 GB; campaigns and kept builds add 20 to 25.
CAP_GB="${VOLT_DISK_CAP_GB:-90}"
MIN_FREE_GB="${VOLT_MIN_FREE_GB:-40}"
# APKs to keep whatever their age: delivered builds, the candidate, the reference APKs, rotation test keys and tools.
KEEP_RE="${VOLT_KEEP:-alpha5-reference|f399f2ac|e4f7c0c1|c45e0730|1eaee4c3|rotation-|/tools/}"
APK_MAX_AGE_DAYS="${VOLT_APK_MAX_AGE_DAYS:-2}"
LOG_GZIP_AGE_DAYS="${VOLT_LOG_GZIP_AGE_DAYS:-3}"
CLONE_IDLE_DAYS="${VOLT_CLONE_IDLE_DAYS:-2}"
CCACHE_MAX="${VOLT_CCACHE_MAX:-8G}"

PLACES=(
  "$HOME/voltnav-nuit"
  "$HOME/voltnav-test"
  "$HOME/project/VoltNav"
  "${ANDROID_AVD_HOME:-$HOME/.android/avd}"
  "${ANDROID_HOME:-$HOME/Android/Sdk}"
  "$HOME/.gradle"
  "${CCACHE_DIR:-$HOME/.cache/ccache}"
)

gb() { awk -v k="$1" 'BEGIN { printf "%.1f", k / 1048576 }'; }

used_kb() {
  local total=0 kb p
  for p in "${PLACES[@]}"; do
    [ -e "$p" ] || continue
    kb=$(du -sk "$p" 2>/dev/null | cut -f1)
    total=$((total + ${kb:-0}))
  done
  echo "$total"
}

free_c_kb() {
  if [ -d /mnt/c ]; then df -k --output=avail /mnt/c | tail -1 | tr -d ' '; else echo 999999999; fi
}

report() {
  local p
  for p in "${PLACES[@]}"; do
    [ -e "$p" ] && printf '%8s GB  %s\n' "$(gb "$(du -sk "$p" 2>/dev/null | cut -f1)")" "$p"
  done
  printf 'VoltNav %s GB (cap %s GB), C: %s GB free (minimum %s GB)\n' \
    "$(gb "$(used_kb)")" "$CAP_GB" "$(gb "$(free_c_kb)")" "$MIN_FREE_GB"
}

check() {
  local used free
  free=$(free_c_kb)
  if [ "$free" -lt $((MIN_FREE_GB * 1048576)) ]; then
    echo "disk_guard: C: has $(gb "$free") GB free, under $MIN_FREE_GB GB: run tools/volt/disk_guard.sh clean" >&2
    return 1
  fi
  used=$(used_kb)
  # A build or a campaign may go over the cap while it runs (Guillaume, 25/12): what the last one left is
  # cleaned before the next one starts, and only a C: drive under its minimum stops it.
  if [ "$used" -gt $((CAP_GB * 1048576)) ]; then
    echo "disk_guard: VoltNav uses $(gb "$used") GB, over the $CAP_GB GB cap: cleaning first" >&2
    clean >/dev/null
    used=$(used_kb)
    [ "$used" -gt $((CAP_GB * 1048576)) ] &&
      echo "disk_guard: still $(gb "$used") GB after cleaning: what is left needs a decision (disk_guard.sh report)" >&2
  fi
  echo "disk_guard: VoltNav $(gb "$used") GB of $CAP_GB, C: $(gb "$(free_c_kb)") GB free"
}

# Build outputs of a clone, only where Git ignores them: never a source file.
clean_clone_outputs() {
  local repo="$1" d
  [ -d "$repo/.git" ] || [ -f "$repo/.git" ] || return 0
  while IFS= read -r -d '' d; do
    git -C "$repo" check-ignore -q "${d#"$repo"/}" && rm -rf -- "$d" && echo "removed $d"
  done < <(find "$repo/android" -type d \( -name build -o -name .cxx \) -prune -print0 2>/dev/null)
}

clean() {
  local repo f
  # 1. Build outputs of clones not used for CLONE_IDLE_DAYS (the active clone keeps its incremental build).
  for repo in "$HOME"/project/VoltNav/* "$HOME"/voltnav-nuit/*; do
    [ -d "$repo/android" ] || continue
    if [ -z "$(find "$repo/android" -maxdepth 3 -newermt "$CLONE_IDLE_DAYS days ago" -print -quit 2>/dev/null)" ]; then
      clean_clone_outputs "$repo"
    fi
  done
  # 2. Old APKs and app bundles, except the ones to keep.
  while IFS= read -r -d '' f; do
    echo "$f" | grep -Eq "$KEEP_RE" && continue
    rm -f -- "$f" && echo "removed $f"
  done < <(find "$HOME/voltnav-nuit" "$HOME/voltnav-test" -type f \( -name '*.apk' -o -name '*.aab' \) \
             -mtime +"$APK_MAX_AGE_DAYS" -print0 2>/dev/null)
  # 2b. Unstripped native libraries kept next to delivered APKs (265 MB each): only the kept builds keep theirs,
  # compressed; the others are rebuilt from their pushed commit if ever needed.
  while IFS= read -r -d '' f; do
    if echo "$f" | grep -Eq "$KEEP_RE"; then gzip -9 -- "$f" && echo "compressed $f"; else rm -f -- "$f" && echo "removed $f"; fi
  done < <(find "$HOME/voltnav-nuit" "$HOME/voltnav-test" -path '*/apk-*' -type f -name '*.so' \
             -mtime +"$APK_MAX_AGE_DAYS" -print0 2>/dev/null)
  # 3. Old logs and logcats compressed, never deleted: they are the proofs of a campaign.
  find "$HOME/voltnav-nuit" "$HOME/voltnav-test" -type f \( -name '*.logcat' -o -name '*.log' -o -name 'logcat*.txt' \) \
    -mtime +"$LOG_GZIP_AGE_DAYS" -size +1M -exec gzip -9 {} \; 2>/dev/null
  # 4. Caches with a ceiling.
  command -v ccache >/dev/null 2>&1 && ccache -M "$CCACHE_MAX" >/dev/null && ccache -c >/dev/null
  rm -rf "$HOME"/.gradle/daemon/*/daemon-*.out.log 2>/dev/null
  report
}

install() {
  local dir="$HOME/.gradle/init.d" self
  self=$(cd "$(dirname "$0")" && pwd)/disk_guard.sh
  mkdir -p "$dir"
  cat > "$dir/volt-disk-guard.gradle" <<EOF
// Installed by tools/volt/disk_guard.sh install: every Gradle build checks VoltNav's disk cap first,
// and Gradle drops unused cache entries after 7 days instead of 30.
// Only VoltNav builds are checked: other projects on this PC are never blocked.
beforeSettings { settings ->
  if (!(settings.rootDir.absolutePath =~ /(?i)voltnav/)) return
  settings.caches {
    releasedWrappers.removeUnusedEntriesAfterDays = 7
    snapshotWrappers.removeUnusedEntriesAfterDays = 7
    downloadedResources.removeUnusedEntriesAfterDays = 14
    createdResources.removeUnusedEntriesAfterDays = 7
    buildCache.removeUnusedEntriesAfterDays = 7
  }
  def p = ['bash', '$self', 'check'].execute()
  p.waitForProcessOutput(System.out, System.err)
  if (p.exitValue() != 0) throw new GradleException('C: is nearly full: run tools/volt/disk_guard.sh clean')
}
EOF
  echo "installed $dir/volt-disk-guard.gradle"
}

case "${1:-check}" in
  check) check ;;
  clean) clean ;;
  report) report ;;
  install) install ;;
  *) echo "usage: disk_guard.sh check|clean|report|install" >&2; exit 2 ;;
esac
