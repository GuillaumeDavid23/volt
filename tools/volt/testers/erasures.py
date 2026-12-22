"""What was withdrawn or erased, kept outside the database and applied again on every start.

A database restored from a backup would bring back what a tester had erased since. This file is never restored: it holds
random ids and dates only, for longer than any backup is kept. The two services have the same copy (separate images).
"""

import fcntl
import json
import os

KEEP_MS = 60 * 86400000  # backups are kept 14 days


class Erasures:
    def __init__(self, db_path):
        self.path = db_path + ".erasures"

    def _locked(self):
        f = open(self.path + ".lock", "a", encoding="utf-8")
        fcntl.flock(f, fcntl.LOCK_EX)
        return f

    def add(self, t, act, **what):
        """Written before the deletion itself: if the service stops in between, the next start finishes the job."""
        with self._locked():
            new = not os.path.exists(self.path)
            with open(self.path, "a", encoding="utf-8") as f:
                f.write(json.dumps({"t": t, "act": act, **what}) + "\n")
                f.flush()
                os.fsync(f.fileno())
            if new:
                os.chmod(self.path, 0o600)

    def read(self):
        if not os.path.exists(self.path):
            return []
        with open(self.path, encoding="utf-8") as f:
            return [json.loads(line) for line in f if line.endswith("\n")]  # a torn last line was never acted on

    def trim(self, now):
        with self._locked():
            entries = self.read()
            kept = [e for e in entries if e["t"] >= now - KEEP_MS]
            if len(kept) == len(entries):
                return
            with open(self.path + ".new", "w", encoding="utf-8") as f:
                f.writelines(json.dumps(e) + "\n" for e in kept)
                f.flush()
                os.fsync(f.fileno())
            os.chmod(self.path + ".new", 0o600)
            os.replace(self.path + ".new", self.path)
