#!/usr/bin/env python3
"""Makes a tester's enrolment link and QR code for the private updates (docs/volt/UPDATES.md §11), on Guillaume's PC.

  updates_invite.py <login> [--channel alpha|beta|stable] [--qr invitation.png] [--show-link]

The tester's password is read from VOLT_UPDATES_PASS or asked without echo; the same password is hashed (bcrypt) into
the Caddy basic_auth of /updates/ on the VPS. The link carries the access in its fragment, which browsers never send to
a server; scanning the QR code with the phone opens VoltNav, which asks once and then keeps the access.
The link is a secret: hand it over in person or through a private channel, never in a ticket, a chat log or GitHub.
Mirrors fr.hexoria.volt.ev.update.UpdateInvite (keep both in step).
"""

import argparse
import getpass
import os
import re
import sys
import urllib.parse

BASE = "https://volt.hexoria.fr/inscription-mises-a-jour"
LOGIN = re.compile(r"[a-z0-9][a-z0-9._-]{0,31}")
PRINTABLE = re.compile(r"[\x21-\x7e]{16,128}")


def link(login: str, password: str, channel: str | None) -> str:
    def enc(s: str) -> str:
        return urllib.parse.quote(s, safe="")

    out = f"{BASE}#v1&u={enc(login)}&p={enc(password)}"
    return out + (f"&c={channel}" if channel else "")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("login")
    ap.add_argument("--channel", choices=["alpha", "beta", "stable"])
    ap.add_argument("--qr", help="PNG file to write (needs: pip install qrcode[pil])")
    ap.add_argument("--show-link", action="store_true", help="print the link (it contains the password)")
    a = ap.parse_args()
    if not LOGIN.fullmatch(a.login):
        sys.exit("login: lowercase letters, digits, . _ - (32 max)")
    password = os.environ.get("VOLT_UPDATES_PASS") or getpass.getpass(f"Password of {a.login}: ")
    if not PRINTABLE.fullmatch(password):
        sys.exit("password: 16 to 128 printable ASCII characters, no space")
    url = link(a.login, password, a.channel)
    if a.qr:
        try:
            import qrcode  # type: ignore
        except ImportError:
            sys.exit("pip install qrcode[pil] first")
        qrcode.make(url, error_correction=qrcode.constants.ERROR_CORRECT_M).save(a.qr)
        print(f"QR code written to {a.qr} (it contains the password: delete it once scanned)")
    if a.show_link:
        print(url)
    if not a.qr and not a.show_link:
        print("Nothing written: pass --qr <file.png> and/or --show-link")
    return 0


if __name__ == "__main__":
    sys.exit(main())
