#!/bin/sh
# READ-ONLY audit of what the VoltNav server really keeps (Alpha 6 privacy work). Run as root on the VPS:
#   sh audit_retention.sh > retention-$(date +%Y%m%d).txt
# It changes nothing: no restart, no deletion, no container recreation. It only looks at VoltNav containers
# (name contains "voltnav") and at Caddy log directives; other projects are listed by name only.
# The output contains paths and sizes, no telemetry content and no secret (env values are not printed).
set -u
echo "== date"; date -u
echo "== containers (names only)"; docker ps -a --format '{{.Names}}\t{{.Image}}\t{{.Status}}'
for c in $(docker ps -a --format '{{.Names}}' | grep -i voltnav); do
  echo "== $c: log driver and limits"
  docker inspect --format '{{.HostConfig.LogConfig.Type}} {{json .HostConfig.LogConfig.Config}}' "$c"
  echo "== $c: current docker log size"
  du -h "$(docker inspect --format '{{.LogPath}}' "$c")" 2>/dev/null
  echo "== $c: volumes"
  docker inspect --format '{{range .Mounts}}{{.Source}} -> {{.Destination}} {{.Mode}}{{println}}{{end}}' "$c"
  echo "== $c: RETENTION_DAYS"
  docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$c" | grep '^RETENTION_DAYS=' || echo "(default 30)"
done
echo "== telemetry databases and copies on disk (path, size, modified)"
find / -xdev \( -name 'telemetry*.db*' -o -name '*telemetrie*.db*' -o -name '*telemetry*.sqlite*' \) \
  -not -path '/proc/*' -printf '%p\t%s\t%TY-%Tm-%Td %TH:%TM\n' 2>/dev/null
for c in $(docker ps --format '{{.Names}}' | grep -i voltnav); do
  if docker exec "$c" test -f /data/telemetry.db 2>/dev/null; then
    echo "== $c: database figures (opened read-only)"
    docker exec -i "$c" python3 - <<'PY'
import sqlite3, time
db = sqlite3.connect("file:/data/telemetry.db?mode=ro", uri=True)
q = lambda s: db.execute(s).fetchone()
now = time.time() * 1000
for t in ("events", "sessions", "trips", "crash_reports"):
    try:
        n, oldest = q("SELECT COUNT(*), MIN(received_ms) FROM %s" % t)
        print(t, n, "oldest_days=%s" % (round((now - oldest) / 864e5, 1) if oldest else "-"))
    except sqlite3.Error as e:
        print(t, "n/a", e)
print("clients", q("SELECT COUNT(*) FROM clients")[0])
print("page_count", q("PRAGMA page_count")[0], "freelist_count", q("PRAGMA freelist_count")[0])
print("auto_vacuum", q("PRAGMA auto_vacuum")[0], "secure_delete", q("PRAGMA secure_delete")[0])
print("journal_mode", q("PRAGMA journal_mode")[0])
PY
  fi
done
echo "== Caddy log directives (VoltNav site files and main Caddyfile)"
for f in /opt/caddy-sites/*.caddy $(find / -xdev -name 'Caddyfile*' -not -path '/proc/*' 2>/dev/null); do
  echo "-- $f"; grep -n -A3 '\blog\b' "$f" 2>/dev/null || echo "(no log directive)"
done
echo "== scheduled jobs that may copy data (cron, timers)"
crontab -l 2>/dev/null; ls -la /etc/cron.d /etc/cron.daily 2>/dev/null
systemctl list-timers --all --no-pager 2>/dev/null | head -40
echo "== docker daemon default log options"; cat /etc/docker/daemon.json 2>/dev/null || echo "(no daemon.json)"
echo "== end (IONOS snapshots/backups are only visible in the IONOS console)"
