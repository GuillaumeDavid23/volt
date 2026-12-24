#!/usr/bin/env python3
"""Removes the VoltNav backups of the NAS once they are 12 days old, and checks that they are really gone.

    nas_retention.py plan     what would be removed (changes nothing; the default)
    nas_retention.py apply    removes it, prunes, then runs the check
    nas_retention.py check    exit 1 if anything breaks the 14 days announced to the testers
    nas_retention.py trial    proves the removal with an empty snapshot dated 30 days ago

Reads the usual restic variables (RESTIC_REPOSITORY, RESTIC_PASSWORD_FILE); never prints them.

Why not `restic forget --keep-within 12d`: restic counts from the latest snapshot, per host and path, not from today. When
the backups stop, or when the folder saved changes name, old copies stay for ever. Here the age is counted from now.

The repository must hold VoltNav only (every snapshot tagged `voltnav-testers`), or nothing is done: `prune` works on a
whole repository, so it would also destroy what the other projects have forgotten but not pruned yet.
"""
import datetime
import json
import os
import re
import subprocess
import sys
import tempfile

TAG = "voltnav-testers"
REMOVE_DAYS = 12  # leaves two nights for a missed run
MAX_DAYS = 14  # announced to the testers
STALE_DAYS = 2  # no newer backup: something is broken
# A copy of a copy is already up to 14 days old, so it would last 28 days.
OLD_COPIES = re.compile(r"/backup/|before-testers|/testers-\d{8}")


class Refused(Exception):
    pass


def restic(*args):
    p = subprocess.run(["restic", *args], capture_output=True, text=True)
    if p.returncode:
        raise Refused("restic %s: %s" % (args[0], (p.stderr or p.stdout).strip()[-600:]))
    return p.stdout


def age_days(snapshot, now=None):
    # Go writes nanoseconds, which older Pythons cannot read.
    t = datetime.datetime.fromisoformat(re.sub(r"\.\d+", "", snapshot["time"]).replace("Z", "+00:00"))
    return ((now or datetime.datetime.now(datetime.timezone.utc)) - t).total_seconds() / 86400


def snapshots():
    found = json.loads(restic("snapshots", "--json") or "[]") or []
    others = [s for s in found if TAG not in (s.get("tags") or [])]
    if others:
        raise Refused("%d snapshot(s) without the tag %s: this repository is shared, nothing done" % (len(others), TAG))
    return found


def show(title, found):
    print("%s: %d" % (title, len(found)))
    for s in found:
        print("  %s  %s  %.1f days" % (s["short_id"], s["time"][:16], age_days(s)))


def due(found):
    return [s for s in found if age_days(s) >= REMOVE_DAYS]


def apply():
    old = due(snapshots())
    show("to remove", old)
    if old:
        restic("forget", *[s["id"] for s in old])
    # Also without anything to forget: an interrupted run may have left data. 0: by default restic keeps 5 % of it.
    restic("prune", "--max-unused", "0")


def check():
    problems = []
    found = snapshots()
    show("kept", found)
    if any(age_days(s) > MAX_DAYS for s in found):
        problems.append("a backup is older than %d days" % MAX_DAYS)
    if any(age_days(s) < -0.1 for s in found):
        problems.append("a backup is dated in the future, it would be kept too long")
    if not found or min(age_days(s) for s in found) > STALE_DAYS:
        problems.append("no backup for %d days" % STALE_DAYS)
    for s in found:
        if any(OLD_COPIES.search(line) for line in restic("ls", s["id"]).splitlines()):
            problems.append("%s holds older copies of the database" % s["short_id"])
    # Forgotten data must be gone from the disk too. `restic check --check-unused` is ignored by recent versions.
    left = re.search(r"total prune:\s+(\d+) blobs", restic("prune", "--dry-run", "--max-unused", "0"))
    if not left:
        problems.append("the answer of restic prune was not understood, look at it by hand")
    elif int(left.group(1)):
        problems.append("%s pieces of forgotten data are still on the disk" % left.group(1))
    for p in problems:
        print("PROBLEM " + p)
    print("result: " + ("NOT COMPLIANT" if problems else "compliant, nothing older than %d days" % MAX_DAYS))
    return not problems


def trial():
    snapshots()
    with tempfile.TemporaryDirectory() as d:
        with open(os.path.join(d, "trial.bin"), "wb") as f:
            f.write(os.urandom(200000))
        day = (datetime.datetime.now() - datetime.timedelta(days=30)).strftime("%Y-%m-%d %H:%M:%S")
        restic("backup", "--tag", TAG, "--time", day, d)
    added = [s["id"] for s in snapshots() if age_days(s) > 29]
    if not added:
        raise Refused("the trial snapshot was not found")
    apply()
    left = {s["id"] for s in snapshots()}
    if left.intersection(added):
        raise Refused("the trial snapshot is still there")
    print("trial: the snapshot dated 30 days ago was removed")


def main(argv):
    action = argv[1] if len(argv) > 1 else "plan"
    print("%s %s" % (datetime.datetime.now().astimezone().isoformat(timespec="seconds"), action))
    try:
        if action == "plan":
            found = snapshots()
            show("kept", [s for s in found if s not in due(found)])
            show("to remove", due(found))
            return 0
        if action in ("apply", "trial"):
            {"apply": apply, "trial": trial}[action]()
        elif action != "check":
            sys.exit(__doc__)
        return 0 if check() else 1
    except Refused as e:
        print("REFUSED " + str(e))
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
