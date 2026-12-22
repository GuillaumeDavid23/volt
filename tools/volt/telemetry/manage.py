"""Administration from the server's shell (docker compose exec telemetry python3 manage.py ...).

  add-device LABEL      token for one test phone (ingest + delete its own data)
  add-reader LABEL      read-only token (dashboard, development agents)
  add-admin LABEL       dashboard + deletions
  add-provisioner LABEL token of the tester programme (creates and ends device accesses, reads nothing)
  add-tests LABEL       token of the private energy test bench (GET /v1/corpus, nothing else)
  list                  clients (never the tokens: only their hash is stored)
  revoke ID             revoke a token at once
  delete-session SID    delete one session
  delete-device ID      delete everything a device sent
  purge                 apply the retention now
  vacuum                give disk space back after deletions
Tokens are printed once and cannot be shown again.
"""

import json
import os
import sys

from store import Store


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    st = Store(os.environ.get("DB_PATH", "/data/telemetry.db"), int(os.environ.get("RETENTION_DAYS", "30")))
    cmd, args = argv[1], argv[2:]
    if cmd in ("add-device", "add-reader", "add-admin", "add-provisioner", "add-tests") and args:
        cid, token = st.add_client(" ".join(args), cmd[4:])
        print("id:    %s\ntoken: %s\n(shown once; store it in a password manager)" % (cid, token))
    elif cmd == "list":
        print(json.dumps(st.clients(), indent=2))
    elif cmd == "revoke" and args:
        print("revoked" if st.revoke_client(args[0]) else "unknown or already revoked")
    elif cmd == "delete-session" and args:
        print("%d events deleted" % st.delete_session(args[0]))
    elif cmd == "delete-device" and args:
        print("%d events deleted" % st.delete_device_data(args[0]))
    elif cmd == "purge":
        print("%d events deleted" % st.purge())
    elif cmd == "vacuum":
        st.vacuum()
        print("done")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
