#!/usr/bin/env python3
"""VoltNav map distribution, server side (the VPS). Standard library + the openssl CLI.

The PC uploads a release with rsync into releases/<version>.partial/, then calls `activate`.
Nothing is ever served before it is verified:

  activate <version>  verify the signed manifest and every file (size + SHA-256), then switch
                      "current" atomically; if the switch can't be verified, go back to the
                      previous valid release
  rollback            switch "current" back to the newest valid release older than it
  verify [<version>]  re-check a release (default: current); exit 1 if it is broken
  list                releases, marks valid/broken/current
  prune               keep the newest N valid releases (default 3), never the current one

Layout under ROOT (default /srv/voltmaps/publish, served read-only by the web server):

  releases/<version>/            *.mwm, countries.json, manifest.json, manifest.json.sig
  releases/<version>/.valid      written by activate after verification (not served)
  current -> releases/<version>  the only path clients use
  current.json                   {version, activated, previous}: small file for clients and the dashboard
  data_version.json              [{"0": <version>}], the format the app's map storage checks
  state/events.jsonl             what happened, for the dashboard

The public key (PEM, Ed25519) is given with --pubkey or VOLTMAPS_PUBKEY. The private key never
leaves the PC.
"""

import argparse
import datetime as dt
import fcntl
import hashlib
import json
import os
import shutil
import subprocess
import sys

DEFAULT_ROOT = "/srv/voltmaps/publish"


def now_iso():
    return dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_signature(manifest, signature, pubkey):
    """Ed25519 signature of the manifest bytes, checked with openssl (no Python dependency)."""
    r = subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-inkey", pubkey, "-rawin",
                        "-in", manifest, "-sigfile", signature], capture_output=True, text=True)
    return r.returncode == 0


def verify_release(rel_dir, pubkey):
    """Returns a list of problems; empty = the release can be served."""
    man = os.path.join(rel_dir, "manifest.json")
    sig = man + ".sig"
    if not os.path.exists(man) or not os.path.exists(sig):
        return ["manifest.json or its signature missing"]
    if not verify_signature(man, sig, pubkey):
        return ["bad manifest signature"]
    with open(man) as f:
        m = json.load(f)
    problems = []
    if m.get("version") != os.path.basename(os.path.realpath(rel_dir)).replace(".partial", ""):
        problems.append(f"manifest version {m.get('version')} != directory")
    listed = set(m.get("files", {}))
    for name, meta in m.get("files", {}).items():
        if "/" in name or name.startswith("."):
            problems.append(f"{name}: invalid name")
            continue
        path = os.path.join(rel_dir, name)
        if not os.path.exists(path):
            problems.append(f"{name}: missing")
        elif os.path.getsize(path) != meta["size"]:
            problems.append(f"{name}: size {os.path.getsize(path)} != {meta['size']}")
        elif sha256(path) != meta["sha256"]:
            problems.append(f"{name}: sha256 mismatch")
    extra = {f for f in os.listdir(rel_dir) if not f.startswith(".")} - listed - {"manifest.json", "manifest.json.sig"}
    problems += [f"{f}: not in the manifest" for f in sorted(extra)]
    return problems


class Server:
    def __init__(self, root, pubkey, keep):
        self.root, self.pubkey, self.keep = root, pubkey, keep
        self.releases = os.path.join(root, "releases")
        self.state = os.path.join(root, "state")
        os.makedirs(self.releases, exist_ok=True)
        os.makedirs(self.state, exist_ok=True)

    def event(self, kind, **kw):
        line = json.dumps(dict(time=now_iso(), event=kind, **kw), ensure_ascii=False)
        with open(os.path.join(self.state, "events.jsonl"), "a") as f:
            f.write(line + "\n")
        print(line, flush=True)

    def current(self):
        link = os.path.join(self.root, "current")
        return os.path.basename(os.readlink(link)) if os.path.islink(link) else None

    def valid_versions(self):
        return sorted(v for v in os.listdir(self.releases)
                      if not v.endswith(".partial") and os.path.exists(os.path.join(self.releases, v, ".valid")))

    def switch(self, version, previous):
        tmp = os.path.join(self.root, ".current.tmp")
        if os.path.lexists(tmp):
            os.remove(tmp)
        os.symlink(os.path.join("releases", version), tmp)
        os.replace(tmp, os.path.join(self.root, "current"))  # rename(2): atomic for readers
        info = os.path.join(self.root, ".current.json.tmp")
        with open(info, "w") as f:
            json.dump({"version": version, "activated": now_iso(), "previous": previous}, f)
        os.replace(info, os.path.join(self.root, "current.json"))
        # What the app's Storage::RunCountriesCheckAsync reads (SERVER_DATAVERSION_FILE): then it fetches
        # maps/<version>/countries.json and the regions under maps/<version>/ (see voltmaps.caddy).
        dv = os.path.join(self.root, ".data_version.json.tmp")
        with open(dv, "w") as f:
            json.dump([{"0": int(version)}], f)
        os.replace(dv, os.path.join(self.root, "data_version.json"))

    def activate(self, version):
        partial = os.path.join(self.releases, version + ".partial")
        final = os.path.join(self.releases, version)
        src = partial if os.path.isdir(partial) else final
        if not os.path.isdir(src):
            self.event("activate_refused", version=version, problems=["release not uploaded"])
            return 2
        problems = verify_release(src, self.pubkey)
        if problems:
            self.event("activate_refused", version=version, problems=problems[:20])
            return 3
        if src == partial:
            if os.path.isdir(final):
                shutil.rmtree(final)
            os.rename(partial, final)
        open(os.path.join(final, ".valid"), "w").close()
        previous = self.current()
        self.switch(version, previous)
        # Check what clients will actually read through the new link; undo on any doubt.
        after = verify_release(os.path.join(self.root, "current"), self.pubkey) if self.current() == version else ["link"]
        if after:
            os.remove(os.path.join(final, ".valid"))
            self.event("activate_failed_rolled_back", version=version, problems=after[:20])
            if previous:
                self.switch(previous, None)
            return 4
        self.event("activated", version=version, previous=previous)
        self.prune()
        return 0

    def rollback(self):
        cur = self.current()
        older = [v for v in self.valid_versions() if cur is None or v < cur]
        for v in reversed(older):
            if not verify_release(os.path.join(self.releases, v), self.pubkey):
                self.switch(v, cur)
                self.event("rolled_back", version=v, from_version=cur)
                return 0
            os.remove(os.path.join(self.releases, v, ".valid"))
            self.event("rollback_skipped_broken", version=v)
        self.event("rollback_impossible", current=cur)
        return 5

    def prune(self):
        cur = self.current()
        valid = self.valid_versions()
        for v in valid[:-self.keep]:
            if v != cur:
                shutil.rmtree(os.path.join(self.releases, v), ignore_errors=True)
                self.event("pruned", version=v)
        # Leftover uploads older than the newest valid release are abandoned attempts.
        for p in os.listdir(self.releases):
            if p.endswith(".partial") and valid and p[:-8] < valid[-1]:
                shutil.rmtree(os.path.join(self.releases, p), ignore_errors=True)
        return 0

    def verify(self, version):
        path = os.path.join(self.releases, version) if version else os.path.join(self.root, "current")
        problems = verify_release(path, self.pubkey)
        self.event("verify", version=version or self.current(), problems=problems[:20])
        return 1 if problems else 0

    def list(self):
        cur = self.current()
        for v in sorted(os.listdir(self.releases)):
            mark = "valid" if os.path.exists(os.path.join(self.releases, v, ".valid")) else "unverified"
            print(v, mark, "<- current" if v == cur else "")
        return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("command", choices=["activate", "rollback", "verify", "list", "prune"])
    ap.add_argument("version", nargs="?")
    ap.add_argument("--root", default=os.environ.get("VOLTMAPS_ROOT", DEFAULT_ROOT))
    ap.add_argument("--pubkey", default=os.environ.get("VOLTMAPS_PUBKEY", "/etc/voltmaps/release_ed25519.pub"))
    ap.add_argument("--keep", type=int, default=int(os.environ.get("VOLTMAPS_KEEP", "3")))
    args = ap.parse_args(argv)
    if args.version and (not args.version.isdigit() or len(args.version) != 6):
        sys.exit("version must be YYMMDD")
    srv = Server(args.root, args.pubkey, args.keep)
    with open(os.path.join(srv.state, "lock"), "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if args.command == "activate":
            if not args.version:
                sys.exit("activate needs a version")
            return srv.activate(args.version)
        if args.command == "rollback":
            return srv.rollback()
        if args.command == "verify":
            return srv.verify(args.version)
        if args.command == "prune":
            return srv.prune()
        return srv.list()


if __name__ == "__main__":
    sys.exit(main())
