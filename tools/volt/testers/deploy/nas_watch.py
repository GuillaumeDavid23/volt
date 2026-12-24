#!/usr/bin/env python3
"""Warns when the nightly NAS backup of VoltNav has failed or has not run. Root, on the VPS, from its own cron line.

    nas_watch.py            checks, prints the result, warns if needed; exit 1 on a problem

Independent of the nightly job: the age of the latest backup is asked to restic itself, so a job that never starts
(cron removed, VPS off at 3h50, NAS down) is seen as well as one that writes FAILED. Three checks:
  1. the latest VoltNav backup in the repository is less than 26 hours old;
  2. the log of the nightly job was written in the last 26 hours;
  3. its last run holds no FAILED, REFUSED or NOT COMPLIANT.

Warning, by each way set in /root/.voltnav-restic.env, when the state turns bad, then once a day while it lasts, and
once when it is fixed:
  - VOLTNAV_ALERT_URL: one POST of plain text with the problems;
  - VOLTNAV_ALERT_EMAIL (recipient), VOLTNAV_ALERT_FROM (a sender verified in Brevo) and VOLTNAV_BREVO_KEY_FILE (a file
    of root only, mode 600, holding the key): one e-mail through Brevo. An API key (xkeysib-) goes to its HTTPS API, an
    SMTP key (xsmtpsib-) to smtp-relay.brevo.com:587 with STARTTLS and the login VOLTNAV_BREVO_SMTP_LOGIN. The VPS has no
    mail server and its port 25 is closed, so nothing is sent from the VPS itself.
A warning counts once one way took it: a warning not sent (no address yet, network down) is tried again at the next run. The text holds no path, password,
address or tester data. Without it, only the exit code and the state file tell. State: /var/lib/voltnav-nas-watch/state.json.
"""
import datetime
import json
import os
import re
import smtplib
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


BREVO_API = "https://api.brevo.com/v3/smtp/email"
BREVO_SMTP = ("smtp-relay.brevo.com", 587)
SUBJECT = "VoltNav backup"


def targets(env=None):
    """The ways to warn that are set: a URL, and an e-mail (recipient, sender, key file, SMTP login or None)."""
    env = os.environ if env is None else env
    found = []
    if env.get("VOLTNAV_ALERT_URL"):
        found.append(env["VOLTNAV_ALERT_URL"])
    mail = [env.get(k) for k in ("VOLTNAV_ALERT_EMAIL", "VOLTNAV_ALERT_FROM", "VOLTNAV_BREVO_KEY_FILE")]
    if all(mail):
        found.append(tuple(mail) + (env.get("VOLTNAV_BREVO_SMTP_LOGIN"),))
    elif any(mail):
        print("e-mail warning incomplete: VOLTNAV_ALERT_EMAIL, VOLTNAV_ALERT_FROM and VOLTNAV_BREVO_KEY_FILE are all needed")
    return found


def email(text, to, sender, key_file, login):
    with open(key_file, encoding="utf-8") as f:
        key = f.read().strip()
    if key.startswith("xsmtpsib-"):
        if not login:
            raise OSError("an SMTP key needs VOLTNAV_BREVO_SMTP_LOGIN")
        body = "From: %s\r\nTo: %s\r\nSubject: %s\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n%s" % (sender, to, SUBJECT, text)
        with smtplib.SMTP(*BREVO_SMTP, timeout=20) as smtp:
            smtp.starttls()
            smtp.login(login, key)
            smtp.sendmail(sender, [to], body.encode())
        return
    data = json.dumps({"sender": {"email": sender}, "to": [{"email": to}], "subject": SUBJECT, "textContent": text}).encode()
    req = urllib.request.Request(BREVO_API, data=data, headers={"api-key": key, "Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=20):
        pass


def warn(text, target):
    if isinstance(target, tuple):
        email(text, *target)
        return
    req = urllib.request.Request(target, data=text.encode(), headers={"Content-Type": "text/plain; charset=utf-8", "Title": SUBJECT})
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
    ways = targets()
    message = None
    if found and (told != "bad" or now - warned > REMIND_HOURS * 3600):
        message = "VoltNav: NAS backup in trouble\n- " + "\n- ".join(found)
    elif not found and told == "bad":
        message = "VoltNav: NAS backup working again"
    stamp = datetime.datetime.fromtimestamp(now, datetime.timezone.utc).isoformat(timespec="seconds")
    print("%s %s" % (stamp, "PROBLEM " + "; ".join(found) if found else "ok"))
    # Only a warning that left counts: otherwise the next run tries again.
    if message and not ways:
        print("no VOLTNAV_ALERT_URL nor e-mail: nobody was warned")
    elif message:
        for way in ways:
            try:
                send(message, way)
                state = {"told": "bad" if found else "ok", "warned": now}
            except (OSError, smtplib.SMTPException) as e:
                # The name only: the text of an HTTP or SMTP error can repeat the key.
                print("the warning by %s could not be sent: %s" % ("e-mail" if isinstance(way, tuple) else "URL", type(e).__name__))
    os.makedirs(os.path.dirname(state_path), mode=0o700, exist_ok=True)
    with open(state_path, "w", encoding="utf-8") as f:
        json.dump(state, f)
    return 1 if found else 0


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
