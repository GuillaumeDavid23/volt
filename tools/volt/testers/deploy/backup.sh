#!/bin/sh
# Daily copy of the tester database, checked, kept 14 days at most on the VPS. Cron:
#   20 3 * * * root /opt/voltnav/testers/deploy/backup.sh   (/etc/cron.d, written by switch.sh)
# Restore: stop the container, copy the file over testers-data/testers.db, delete testers.db-wal and -shm, start.
# Never restore or delete testers.db.erasures: on start it removes again what was erased since the copy (erasures.py).
# A deleted tester therefore leaves the last copy after 14 days (written in the privacy information).
set -eu
umask 077
cd "$(dirname "$0")"
# First, so that a failing copy never keeps the old ones. 12.5 days: the copy goes at the 13th night, and still within the
# 14 days announced if one night is missed (`-mtime +14` would have kept it for a 15th day and more).
mkdir -p testers-data/backup
chown --reference=testers-data testers-data/backup  # cron is root, the service that writes here is not
find testers-data/backup -name 'testers-*.db*' -mmin +18000 -delete
name="testers-$(date +%Y%m%d-%H%M%S).db"
docker exec voltnav-testers python3 manage.py backup "/data/backup/$name" >/dev/null
