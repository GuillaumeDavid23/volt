#!/bin/bash
# Round trip of data_key.sh without Windows: a fake powershell.exe keeps the "DPAPI" files in a temporary
# directory (plain bytes, test only). create -> backup -> restore under another name -> same public key;
# a wrong passphrase and an existing backup file are refused. On the PC, run the same round trip with the
# real powershell.exe and a throwaway key name (see PUBLICATION.md §1).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
mkdir -p "$t/bin" "$t/store"
cat > "$t/bin/powershell.exe" << 'PS'
#!/bin/bash
c=${*: -1}
key() { local n=${c##*\\data\\}; echo "${n%%.dpapi*}"; }
if [[ $c == *"ProtectedData]::Protect("* ]]; then
  f=$STORE/$(key).dpapi; [ -e "$f" ] && { echo "exists: $f" >&2; exit 3; }; cat > "$f"
elif [[ $c == *"ProtectedData]::Unprotect("* ]]; then cat "$STORE/$(key).dpapi"
elif [[ $c == *"[IO.File]::Create('"* ]]; then f=${c#*Create(\'}; cat > "${f%%\'*}"
elif [[ $c == *"ReadAllBytes('"* ]]; then f=${c#*ReadAllBytes(\'}; cat "${f%%\'*}"
elif [[ $c == *"Test-Path '"* ]]; then f=${c#*Test-Path \'}; [ ! -e "${f%%\'*}" ] || exit 3
else echo "fake powershell: unknown command" >&2; exit 9; fi
PS
chmod +x "$t/bin/powershell.exe"
export PATH="$t/bin:$PATH" STORE="$t/store"
k=$here/data_key.sh
fail() { echo "FAIL: $*"; exit 1; }

pub1=$("$k" create test-a 2> /dev/null)
VOLT_KEY_PASS='une phrase de test assez longue' "$k" backup "$t/backup.enc" test-a 2> /dev/null
head -c 8 "$t/backup.enc" | grep -q Salted__ || fail "backup is not an openssl salted file"
openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -pass pass:'une phrase de test assez longue' -in "$t/backup.enc" \
  | head -1 | grep -q -- '-----BEGIN PRIVATE KEY-----' || fail "first PEM line missing in the backup"
pub2=$(VOLT_KEY_PASS='une phrase de test assez longue' "$k" restore "$t/backup.enc" test-b 2> /dev/null)
[ "$pub1" = "$pub2" ] || fail "restored key differs"
if VOLT_KEY_PASS='mauvaise phrase de passe' "$k" restore "$t/backup.enc" test-c 2> /dev/null; then fail "wrong passphrase accepted"; fi
[ ! -e "$t/store/test-c.dpapi" ] || fail "wrong passphrase stored something"
if VOLT_KEY_PASS='une phrase de test assez longue' "$k" backup "$t/backup.enc" test-a 2> /dev/null; then
  fail "existing backup overwritten"; fi
echo 'voltnav' > "$t/m"; "$k" sign "$t/m" test-b > /dev/null
openssl pkeyutl -verify -pubin -inkey <(echo "$pub1") -rawin -in "$t/m" -sigfile "$t/m.sig" > /dev/null || fail "signature"
echo "data_key round trip OK"
