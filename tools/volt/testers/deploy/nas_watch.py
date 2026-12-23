#!/usr/bin/env python3
"""Warns when the nightly NAS backup of VoltNav has failed or has not run. Root, on the VPS, from its own cron line.

    nas_watch.py            checks, prints the result, warns if needed; exit 1 on a problem

Independent of the nightly job: the age of the latest backup is asked to restic itself, so a job that never starts
(cron removed, VPS off at 3h50, NAS down) is seen as well as one that writes FAILED. Three checks:
  1. the latest VoltNav backup in the repository is less than 26 hours old;
  2. the log of the nightly job was written in the last 26 hours;
  3. its last run holds no FAILED, REFUSED or NOT COMPLIANT.

Warning: VOLTNAV_ALERT_URL, when set (in /root/.voltnav-restic.env), receives one POST of plain text with the problems,
when the state turns bad, then once a day while it lasts, and once when it is fixed. Only a POST that succeeded counts:
a warning not sent (no address yet, network down) is tried again at the next run. The text holds no path, password,
address or tester data. Without it, only the exit code and the state file tell. State: /var/lib/voltnav-nas-watch/state.json.
"""
import datetime
import json
import os
import re
import sys
import time
import urllib.request

import nas_retention as nas

LOG = "/var/log/voltnav-nas.log"
STATE = "/var/lib/voltnav-nas-watch/state.json"
MAX_HOURS = 26  # one night plus margin
REMIND_HOURS = 24
BAD = re.compile(r"^(?:FAILED|REFUSED)\b.*$|^result: NOT COMPLIANT$", re.M)
END = re.compile(r"^result: .*$", re.M)


def problems(log=LOG, now=None):
    now = now or time.time()
    found = []
    try:
        backups = nas.snapshots()
        if not backups:
            found.append("no VoltNav backup in the repository")
        elif min(nas.age_days(s) for s in backups) * 24 > MAX_HOURS:
            found.append("no backup for %.0f hours" % (min(nas.age_days(s) for s in backups) * 24))
    except nas.Refused as e:
        found.append("the repository cannot be read (%s)" % str(e).split(":")[0])
    try:
        if (now - os.path.getmtime(log)) / 3600 > MAX_HOURS:
            found.append("the nightly job has written nothing for %.0f hours" % ((now - os.path.getmtime(log)) / 3600))
        with open(log, encoding="utf-8", errors="replace") as f:
            text = f.read()[-200000:]
        # Each night ends with the "result:" line of nas_retention; the last night starts after the one before.
        ends = [m.end() for m in END.finditer(text)]
        night = text[ends[-2]:] if len(ends) > 1 else text
        # Up to the first colon: what follows can name a path or the repository.
        for line in sorted({m.group(0).split(":")[0] if not m.group(0).startswith("result") else "NOT COMPLIANT" for m in BAD.finditer(night)}):
            found.append("the last run says " + line)
    except OSError:
        found.append("the log of the nightly job is missing")
    return found


def warn(text, url):
    req = urllib.request.Request(url, data=text.encode(), headers={"Content-Type": "text/plain; charset=utf-8", "Title": "VoltNav backup"})
    with urllib.request.urlopen(req, timeout=20):
        pass


def main(state_path=STATE, log=LOG, now=None, send=warn):
    now = now or time.time()
    found = problems(log, now)
    try:
        with open(state_path, encoding="utf-8") as f:
            state = json.load(f)
    except (OSError, ValueError):
        state = {}
    told, warned = state.get("told", "ok"), state.get("warned", 0)  # what was really sent, and when
    url = os.environ.get("VOLTNAV_ALERT_URL")
    message = None
    if found and (told != "bad" or now - warned > REMIND_HOURS * 3600):
        message = "VoltNav: NAS backup in trouble\n- " + "\n- ".join(found)
    elif not found and told == "bad":
        message = "VoltNav: NAS backup working again"
    stamp = datetime.datetime.fromtimestamp(now, datetime.timezone.utc).isoformat(timespec="seconds")
    print("%s %s" % (stamp, "PROBLEM " + "; ".join(found) if found else "ok"))
    # Only a warning that left counts: otherwise the next run tries again.
    if message and not url:
        print("no VOLTNAV_ALERT_URL: nobody was warned")
    elif message:
        try:
            send(message, url)
            state = {"told": "bad" if found else "ok", "warned": now}
        except OSError as e:
            print("the warning could not be sent: %s" % type(e).__name__)
    os.makedirs(os.path.dirname(state_path), mode=0o700, exist_ok=True)
    with open(state_path, "w", encoding="utf-8") as f:
        json.dump(state, f)
    return 1 if found else 0


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
