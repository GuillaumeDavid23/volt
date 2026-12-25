#!/usr/bin/env python3
"""Saves the two VoltNav databases in their own restic repository, and proves that they can be restored. Root, on the VPS.

    nas_backup.py save      fresh copies of both databases and of their erasure lists, checked, then sent
    nas_backup.py verify    restores the latest backup in a temporary folder: same bytes as sent, databases sound
    nas_backup.py nightly   save, verify, then nas_retention.py apply (docs/volt/TESTERS.md §9)

Reads the usual restic variables (RESTIC_REPOSITORY, RESTIC_PASSWORD_FILE); never prints them.
"""
import hashlib
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile

import nas_retention as nas

SOURCES = {  # container: (database inside it, the same folder on the VPS)
    "voltnav-testers": ("/data/testers.db", "/opt/voltnav/testers/deploy/testers-data"),
    "voltnav-telemetry": ("/data/telemetry.db", "/opt/voltnav/telemetry/deploy/telemetry-data"),
}
STAGE = "/var/lib/voltnav-nas"  # always the same path in the backups
# In the container, so with the account that owns the data: root would leave files that the service cannot write.
COPY = "import sqlite3,sys; a=sqlite3.connect(sys.argv[1]); b=sqlite3.connect(sys.argv[2]); a.backup(b); b.close()"
PART = "nas-copy.part"


def in_container(container, code, *args):
    subprocess.run(["docker", "exec", container, "python3", "-c", code, *args], check=True, capture_output=True, timeout=600)


def sums(folder):
    out = {}
    for name in sorted(os.listdir(folder)):
        if name != "sums.json":
            with open(os.path.join(folder, name), "rb") as f:
                out[name] = hashlib.sha256(f.read()).hexdigest()
    return out


def sound(path):
    # immutable: reading must not add files next to the copy
    db = sqlite3.connect("file:%s?immutable=1" % path, uri=True)
    try:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise nas.Refused("%s is damaged" % os.path.basename(path))
        tables = [r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")]
        return {t: db.execute('SELECT count(*) FROM "%s"' % t).fetchone()[0] for t in sorted(tables)}
    finally:
        db.close()


def save():
    nas.snapshots()  # refuses a shared repository before anything is copied
    shutil.rmtree(STAGE, ignore_errors=True)
    os.makedirs(STAGE, mode=0o700)
    try:
        for container, (inside, folder) in SOURCES.items():
            name, part = os.path.basename(inside), os.path.join(folder, PART)
            try:
                in_container(container, COPY, inside, os.path.join(os.path.dirname(inside), PART))
                shutil.copyfile(part, os.path.join(STAGE, name))
            finally:
                if os.path.exists(part):
                    os.remove(part)
            # After the database: an erasure made in between is then in the list, and replayed by a restore.
            if os.path.exists(os.path.join(folder, name + ".erasures")):
                shutil.copyfile(os.path.join(folder, name + ".erasures"), os.path.join(STAGE, name + ".erasures"))
            sound(os.path.join(STAGE, name))
        with open(os.path.join(STAGE, "sums.json"), "w", encoding="utf-8") as f:
            json.dump(sums(STAGE), f)
        nas.restic("backup", "--tag", nas.TAG, STAGE)
    finally:
        shutil.rmtree(STAGE, ignore_errors=True)
    print("saved")


def verify():
    found = nas.snapshots()
    if not found:
        raise nas.Refused("no backup")
    latest = min(found, key=nas.age_days)
    with tempfile.TemporaryDirectory() as d:
        nas.restic("restore", latest["id"], "--target", d)
        folder = os.path.join(d, STAGE.lstrip("/"))
        with open(os.path.join(folder, "sums.json"), encoding="utf-8") as f:
            if json.load(f) != sums(folder):
                raise nas.Refused("the restored files differ from those sent")
        for inside, _ in SOURCES.values():
            rows = sound(os.path.join(folder, os.path.basename(inside)))
            print("  %s: sound, %s" % (os.path.basename(inside), ", ".join("%s %d" % r for r in rows.items())))
    print("restored: %s of %s, same bytes as sent" % (latest["short_id"], latest["time"][:16]))


def main(argv):
    action = argv[1] if len(argv) > 1 else ""
    if action not in ("save", "verify", "nightly"):
        sys.exit(__doc__)
    failed = 0
    for step in (save, verify) if action == "nightly" else ({"save": save, "verify": verify}[action],):
        try:
            step()
        except (nas.Refused, OSError, sqlite3.Error, subprocess.SubprocessError) as e:
            print("FAILED %s: %s" % (step.__name__, e))
            failed = 1
            break
    if action == "nightly":  # even when the backup fails: the 14 days hold all the same
        failed = nas.main(["", "apply"]) or failed
    return failed


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main(sys.argv))
