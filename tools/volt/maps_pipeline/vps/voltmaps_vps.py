#!/usr/bin/env python3
"""VoltNav map distribution, server side (the VPS). Standard library + the openssl CLI.

The PC uploads a release with rsync into releases/<version>.partial/, then calls `activate`.
Nothing is ever served before it is verified:

  activate <version>  verify the signed manifest and every file (size + SHA-256), then switch
                      "current" atomically; if the switch can't be verified, go back to the
                      previous valid release
  deposit <version>   verify like activate and serve the files under maps/<version>/, WITHOUT switching
                      "current" (data_version.json, zones.json): for builds that embed their countries.json
                      (Google Play, France only), while the apps that follow "current" stay where they are
  rollback            switch "current" back to the newest valid release older than it
  verify [<version>]  re-check a release (default: current); exit 1 if it is broken
  list                releases, marks valid/broken/current
  prune               keep the newest N valid releases (default 3), never the current one
  activate-packs CC ID  verify packs/CC/releases/ID[.partial]/manifest.json (signature, every file listed,
                      size + SHA-256, URL inside packs/CC/) then switch packs/CC/current; prune files
                      that no kept manifest lists
  activate-catalog ID verify catalog/releases/ID[.partial]/catalog.json and that everything it points to
                      is what is served now (current maps, zones.json, current manifest of each country)
  rollback-packs CC | rollback-catalog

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


# ------------------------------------------------------------------ packs and catalogue (DATA_CONTRACT.md)
# packs/<CC>/<kind>/<file>              immutable files, name = content + version, uploaded once (no duplicate)
# packs/<CC>/releases/<id>/manifest.json(.sig)   one signed manifest per publication
# packs/<CC>/current -> releases/<id>   served as /packs/<CC>/manifest.json(.sig)
# catalog/releases/<id>/catalog.json(.sig), catalog/current   served as /catalog.json(.sig)
# <id> = 14 digits (YYYYMMDDhhmmss of issued_at). A catalogue is only activated when everything it points
# to is what clients read right now: current maps version, zones.json, current manifest of each country.

def signature_problems(path, pubkey):
    if not os.path.exists(path) or not os.path.exists(path + ".sig"):
        return [os.path.basename(path) + " or its signature missing"]
    return [] if verify_signature(path, path + ".sig", pubkey) else ["bad signature of " + os.path.basename(path)]


def url_to_path(root, base_url, url):
    """Local file behind one of our URLs, None when the URL is not ours or escapes the tree."""
    if not url.startswith(base_url):
        return None
    rel = url[len(base_url):]
    if not rel or rel.startswith("/") or ".." in rel.split("/") or "\\" in rel:
        return None
    if rel.startswith("maps/"):  # served from releases/ by the web server (voltnav-data.Caddyfile)
        rel = "releases/" + rel[len("maps/"):]
    elif rel == "zones.json":
        rel = "current/zones.json"
    elif rel.startswith("packs/") and rel.endswith("/manifest.json") and rel.count("/") == 2:
        rel = rel[: -len("manifest.json")] + "current/manifest.json"
    return os.path.join(root, rel)


def verify_packs(root, country, rel_dir, pubkey, base_url):
    man = os.path.join(rel_dir, "manifest.json")
    problems = signature_problems(man, pubkey)
    if problems:
        return problems
    m = json.load(open(man))
    if m.get("schema") != 2 or m.get("country") != country:
        return [f"manifest schema/country {m.get('schema')}/{m.get('country')}"]
    seen = set()
    for f in m.get("files", []):
        fid, url = f.get("id"), f.get("url", "")
        if fid in seen:
            problems.append(f"{fid}: duplicate id")
        seen.add(fid)
        path = url_to_path(root, base_url, url)
        if not path or not path.startswith(os.path.join(root, "packs", country) + os.sep) or "/releases/" in path:
            problems.append(f"{fid}: url outside packs/{country}/")
        elif not os.path.isfile(path):
            problems.append(f"{fid}: file missing")
        elif os.path.getsize(path) != f.get("size") or sha256(path) != f.get("sha256"):
            problems.append(f"{fid}: size or sha256 mismatch")
    return problems


def verify_catalog(root, rel_dir, pubkey, base_url):
    cat = os.path.join(rel_dir, "catalog.json")
    problems = signature_problems(cat, pubkey)
    if problems:
        return problems
    c = json.load(open(cat))
    if c.get("schema") != 2:
        return [f"catalog schema {c.get('schema')}"]
    current = os.path.join(root, "current")
    cur = os.path.basename(os.readlink(current)) if os.path.islink(current) else None
    maps = c.get("maps") or {}
    if str(maps.get("version")) != str(cur):
        problems.append(f"maps version {maps.get('version')} is not the current one ({cur})")
    refs = [("maps countries", (maps.get("countries") or {}))] + [("zones", c.get("zones") or {})]
    refs += [("packs " + str(p.get("country")), p) for p in c.get("packs", [])]
    for what, ref in refs:
        path = url_to_path(root, base_url, ref.get("url", ""))
        if not path or not os.path.isfile(path):
            problems.append(f"{what}: {ref.get('url')} not served")
        elif sha256(path) != ref.get("sha256") or ("size" in ref and os.path.getsize(path) != ref["size"]):
            problems.append(f"{what}: sha256 or size differs from what is served")
    return problems


class Channel:
    """Signed documents with releases/<id>/ + an atomic "current" link (packs of a country, catalogue)."""

    def __init__(self, srv, path, doc, verify):
        self.srv, self.path, self.doc, self.verify = srv, path, doc, verify
        self.releases = os.path.join(path, "releases")

    def current(self):
        link = os.path.join(self.path, "current")
        return os.path.basename(os.readlink(link)) if os.path.islink(link) else None

    def switch(self, rid):
        tmp = os.path.join(self.path, ".current.tmp")
        if os.path.lexists(tmp):
            os.remove(tmp)
        os.symlink(os.path.join("releases", rid), tmp)
        os.replace(tmp, os.path.join(self.path, "current"))

    def activate(self, rid, label):
        partial, final = os.path.join(self.releases, rid + ".partial"), os.path.join(self.releases, rid)
        src = partial if os.path.isdir(partial) else final
        if not os.path.isdir(src):
            self.srv.event("activate_refused", what=label, id=rid, problems=["not uploaded"])
            return 2
        problems = self.verify(src)
        if problems:
            self.srv.event("activate_refused", what=label, id=rid, problems=problems[:20])
            return 3
        if src == partial:
            if os.path.isdir(final):
                shutil.rmtree(final)
            os.rename(partial, final)
        previous = self.current()
        self.switch(rid)
        self.srv.event("activated", what=label, id=rid, previous=previous)
        self.prune(label)
        return 0

    def rollback(self, label):
        cur = self.current()
        for rid in sorted((r for r in os.listdir(self.releases) if not r.endswith(".partial") and r < (cur or "")),
                          reverse=True):
            if not self.verify(os.path.join(self.releases, rid)):
                self.switch(rid)
                self.srv.event("rolled_back", what=label, id=rid, from_id=cur)
                return 0
        self.srv.event("rollback_impossible", what=label, current=cur)
        return 5

    def kept(self):
        rels = sorted(r for r in os.listdir(self.releases) if not r.endswith(".partial"))
        keep = set(rels[-self.srv.keep:])
        if self.current():
            keep.add(self.current())
        return rels, keep

    def prune(self, label):
        rels, keep = self.kept()
        for r in rels:
            if r not in keep:
                shutil.rmtree(os.path.join(self.releases, r), ignore_errors=True)
                self.srv.event("pruned", what=label, id=r)


class Server:
    def __init__(self, root, pubkey, keep, base_url="https://volt.hexoria.fr/"):
        self.root, self.pubkey, self.keep, self.base_url = root, pubkey, keep, base_url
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
        # maps/<version>/countries.json and the regions under maps/<version>/ (see voltnav-data.Caddyfile).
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

    def deposit(self, version):
        """Verified files under releases/<version>/ (served as maps/<version>/), "current" unchanged."""
        partial = os.path.join(self.releases, version + ".partial")
        final = os.path.join(self.releases, version)
        src = partial if os.path.isdir(partial) else final
        if not os.path.isdir(src):
            self.event("deposit_refused", version=version, problems=["release not uploaded"])
            return 2
        problems = verify_release(src, self.pubkey)
        if problems:
            self.event("deposit_refused", version=version, problems=problems[:20])
            return 3
        if src == partial:
            if os.path.isdir(final):
                shutil.rmtree(final)
            os.rename(partial, final)
        # No .valid: rollback and prune only consider activated releases, so neither switches to it nor drops it.
        self.event("deposited", version=version, current=self.current())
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

    def packs(self, country):
        path = os.path.join(self.root, "packs", country)
        os.makedirs(os.path.join(path, "releases"), exist_ok=True)
        return Channel(self, path, "manifest.json",
                       lambda d: verify_packs(self.root, country, d, self.pubkey, self.base_url))

    def catalog(self):
        path = os.path.join(self.root, "catalog")
        os.makedirs(os.path.join(path, "releases"), exist_ok=True)
        return Channel(self, path, "catalog.json", lambda d: verify_catalog(self.root, d, self.pubkey, self.base_url))

    def prune_pack_files(self, country):
        """Files of a country no kept manifest lists any more (kept = the last N publications)."""
        ch = self.packs(country)
        _, keep = ch.kept()
        used = set()
        for r in keep:
            m = json.load(open(os.path.join(ch.releases, r, "manifest.json")))
            used.update(url_to_path(self.root, self.base_url, f["url"]) for f in m.get("files", []))
        for dirpath, dirnames, files in os.walk(ch.path):
            dirnames[:] = [x for x in dirnames if x != "releases"]
            for f in files:
                p = os.path.join(dirpath, f)
                if p not in used and not f.startswith("."):
                    os.remove(p)
                    self.event("pruned_file", country=country, file=os.path.relpath(p, ch.path))
        return 0

    def list(self):
        cur = self.current()
        for v in sorted(os.listdir(self.releases)):
            mark = "valid" if os.path.exists(os.path.join(self.releases, v, ".valid")) else "unverified"
            print(v, mark, "<- current" if v == cur else "")
        return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("command", choices=["activate", "deposit", "rollback", "verify", "list", "prune", "activate-packs",
                                        "rollback-packs", "activate-catalog", "rollback-catalog"])
    ap.add_argument("version", nargs="?", help="YYMMDD for maps; country code for packs; id for the catalogue")
    ap.add_argument("id", nargs="?", help="activate-packs: publication id (14 digits)")
    ap.add_argument("--root", default=os.environ.get("VOLTMAPS_ROOT", DEFAULT_ROOT))
    ap.add_argument("--pubkey", default=os.environ.get("VOLTMAPS_PUBKEY", "/etc/voltmaps/release_ed25519.pub"))
    ap.add_argument("--keep", type=int, default=int(os.environ.get("VOLTMAPS_KEEP", "3")))
    ap.add_argument("--base-url", default=os.environ.get("VOLTMAPS_BASE_URL", "https://volt.hexoria.fr/"))
    args = ap.parse_args(argv)
    rid_ok = lambda v: bool(v) and v.isdigit() and len(v) == 14  # noqa: E731
    if args.command in ("activate", "deposit", "verify") and args.version and (not args.version.isdigit() or len(args.version) != 6):
        sys.exit("version must be YYMMDD")
    if args.command.endswith("-packs") and not (args.version and len(args.version) == 2 and args.version.isupper()):
        sys.exit("packs need a country code (FR)")
    if args.command == "activate-packs" and not rid_ok(args.id):
        sys.exit("activate-packs needs an id of 14 digits")
    if args.command == "activate-catalog" and not rid_ok(args.version):
        sys.exit("activate-catalog needs an id of 14 digits")
    srv = Server(args.root, args.pubkey, args.keep, args.base_url)
    with open(os.path.join(srv.state, "lock"), "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if args.command == "deposit":
            if not args.version:
                sys.exit("deposit needs a version")
            return srv.deposit(args.version)
        if args.command == "activate":
            if not args.version:
                sys.exit("activate needs a version")
            return srv.activate(args.version)
        if args.command == "activate-packs":
            rc = srv.packs(args.version).activate(args.id, "packs " + args.version)
            return rc or srv.prune_pack_files(args.version)
        if args.command == "rollback-packs":
            return srv.packs(args.version).rollback("packs " + args.version)
        if args.command == "activate-catalog":
            return srv.catalog().activate(args.version, "catalog")
        if args.command == "rollback-catalog":
            return srv.catalog().rollback("catalog")
        if args.command == "rollback":
            return srv.rollback()
        if args.command == "verify":
            return srv.verify(args.version)
        if args.command == "prune":
            return srv.prune()
        return srv.list()


if __name__ == "__main__":
    sys.exit(main())
