"""Tester programme administration, from the server's shell (docker exec -it voltnav-testers python3 manage.py ...).

  set-admin LOGIN              password (asked twice, 14 characters or more) and a new one-time code secret
  import-access LOGIN NAME     access already used by a phone (password asked): it keeps working after the switch
  release FILE.json [...]      registers versions, paused, from the signed manifest of update_manifest.py
  invite LABEL [GROUP]         one invitation, from the shell
  find EMAIL_OR_USER_NAME      who wrote to contact@hexoria.fr: the ids to erase, never on a user name alone (IDENTITY.md §6)
  erase ID                     that person, telemetry included, as if asked from the phone
  backup FILE                  copy of the live database (then checked)
  check FILE                   opens a backup and counts what it holds
  purge                        applies the retention now
  orphans                      telemetry whose phone is unknown here; what an erased person had left is erased at once
  orphans erase PHONE          erases that telemetry, once you know why it is there
"""

import getpass
import json
import os
import sqlite3
import sys

import codes
import server
from store import Refused, Store


def check(path):
    db = sqlite3.connect("file:%s?mode=ro" % path, uri=True)
    try:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            sys.exit("backup damaged: " + path)
        return {t: db.execute("SELECT count(*) FROM " + t).fetchone()[0]
                for t in ("testers", "devices", "invitations", "reports", "releases", "missions", "admins")}
    finally:
        db.close()


def register(store, manifest):
    """Versions of a signed manifest, paused: nobody gets one before it is opened in the back office."""
    done = []
    for r in manifest["releases"]:
        if store.release(r["version_code"]):
            continue
        notes = (r.get("notes") or {}).get("fr") or {}
        store.put_release({
            "version_code": r["version_code"], "name": r["version_name"], "channel": manifest["channel"], "state": "paused",
            "size": r["size"], "sha256": r["sha256"], "file": r["url"].rsplit("/", 1)[-1],
            "notes": "\n".join([notes.get("title", "")] + list(notes.get("highlights", []))).strip()})
        done.append(r["version_code"])
    return done


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd, args = argv[1], argv[2:]
    if cmd == "check" and args:
        return print(json.dumps(check(args[0])))
    st = Store(os.environ.get("DB_PATH", "/data/testers.db"))
    if cmd == "set-admin" and args:
        password = getpass.getpass("Password: ")
        if password != getpass.getpass("Again: "):
            sys.exit("the two differ")
        secret = st.set_admin(args[0], password)
        print("One-time code secret, to add to an authenticator app now (shown once):\n  %s\n"
              "  otpauth://totp/VoltNav:%s?secret=%s&issuer=VoltNav" % (secret, args[0], secret))
    elif cmd == "import-access" and len(args) == 2:
        st.import_access(args[0], getpass.getpass("Password already used by the phone: "), args[1])
        print("imported")
    elif cmd == "release" and args:
        for path in args:
            with open(path, encoding="utf-8") as f:
                print(path, register(st, json.load(f)))
    elif cmd == "invite" and args and not args[0].startswith("-"):  # "invite --help" asks for help, not for an invitation
        inv, code = st.create_invitation(args[0], *(args[1:2]))
        print("%s: %s/invitation#%s" % (codes.show_code(code), os.environ.get("PUBLIC_URL", "https://volt.hexoria.fr"), code))
    elif cmd == "find" and args:
        for t in st.find(args[0]):
            print(json.dumps(t, ensure_ascii=False))
    elif cmd == "erase" and len(args) == 1:
        if not st.one("SELECT 1 FROM testers WHERE id=?", args[0]):
            sys.exit("unknown id: " + args[0])
        server.Api(st, server.telemetry_link()).erase(args[0], "shell")
        print("erased")
    elif cmd == "backup" and args:
        if os.path.exists(args[0]):
            sys.exit("file exists: " + args[0])
        os.umask(0o077)
        st.backup(args[0])
        print(json.dumps(check(args[0])))
    elif cmd == "purge":
        print("%d reports deleted" % server.Api(st, server.telemetry_link()).purge())
    elif cmd == "orphans" and (not args or args[0] == "erase" and len(args) == 2):
        api = server.Api(st, server.telemetry_link())
        api.settle()
        left = api.orphans()
        if left is None:
            sys.exit("the telemetry service does not answer")
        if args:
            if args[1] not in {c["label"] for c in left}:
                sys.exit("not an orphan: " + args[1])
            if not api.telemetry.close({"id": args[1], "telemetry_client": None}, erase=True):
                sys.exit("not confirmed, try again")
            st.audit("shell", "orphan_erased", args[1])
            left = [c for c in left if c["label"] != args[1]]
        for c in left:
            print(json.dumps(c))
        print("%d left" % len(left))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    try:
        main(sys.argv)
    except Refused as e:
        sys.exit("refused: " + e.reason)
