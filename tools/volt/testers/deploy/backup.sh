#!/bin/sh
# Daily copy of the tester database, checked, kept 14 days on the VPS. Cron of the voltnav user:
#   20 3 * * * /opt/voltnav/testers/deploy/backup.sh
# Restore: stop the container, copy the file over testers-data/testers.db, delete testers.db-wal and -shm, start.
# Never restore or delete testers.db.erasures: on start it removes again what was erased since the copy (erasures.py).
# A deleted tester therefore leaves the last copy after 14 days (written in the privacy information).
set -eu
umask 077
cd "$(dirname "$0")"
mkdir -p testers-data/backup
name="testers-$(date +%Y%m%d-%H%M%S).db"
docker exec voltnav-testers python3 manage.py backup "/data/backup/$name" >/dev/null
find testers-data/backup -name 'testers-*.db' -mtime +14 -delete
