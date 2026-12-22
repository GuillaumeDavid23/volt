#!/bin/bash
# The VoltNav "data" signing key (Ed25519), on Guillaume's PC only. Independent of the APK keys (K1/M1).
# The private key is stored encrypted by Windows DPAPI for the current Windows user
# (%USERPROFILE%\voltnav-keys\data\<name>.dpapi): it is never written in clear on disk, never in Git,
# a log, the VPS or a container. It is decrypted into a pipe only for the time of one signature.
#
#   data_key.sh create [name]          new key (default name data-ed25519-1); refuses to overwrite
#   data_key.sh pubkey [name]          public key (PEM) on stdout: the only part to commit or copy
#   data_key.sh sign <manifest> [name] writes <manifest>.sig (raw Ed25519 of the file bytes) and checks it
#   data_key.sh backup <windows-path> [name]   passphrase-encrypted copy (AES-256, PBKDF2) e.g. on the NAS
#   data_key.sh restore <windows-path> [name]  backup -> DPAPI on this PC (recovery, new PC)
#   data_key.sh check [name]           the key decrypts and signs a test message
# Runs in WSL; needs openssl and powershell.exe (Windows PowerShell 5.1).
# Passphrases are read from the terminal (/dev/tty), never from a pipe or the command line, and reach openssl
# through the environment (-pass env:). VOLT_KEY_PASS already set skips the prompt: for pc/data_key_test.sh only.
set -euo pipefail
umask 077
PS="powershell.exe -NoProfile -NonInteractive -Command"
NAME_DEFAULT=data-ed25519-1

ps_path() {  # Windows path of the DPAPI file
  echo "\$env:USERPROFILE + '\\voltnav-keys\\data\\$1.dpapi'"
}

protect() {  # stdin (PEM) -> DPAPI file; refuses to overwrite
  $PS "Add-Type -AssemblyName System.Security; \$p = $(ps_path "$1");
    if (Test-Path \$p) { [Console]::Error.WriteLine('exists: ' + \$p); exit 3 }
    New-Item -ItemType Directory -Force -Path (Split-Path \$p) | Out-Null;
    \$ms = New-Object IO.MemoryStream; [Console]::OpenStandardInput().CopyTo(\$ms);
    \$b = [Security.Cryptography.ProtectedData]::Protect(\$ms.ToArray(), \$null, 'CurrentUser');
    [IO.File]::WriteAllBytes(\$p, \$b); [Console]::Error.WriteLine('saved: ' + \$p)"
}

unprotect() {  # DPAPI file -> stdout (PEM), only ever into a pipe
  $PS "Add-Type -AssemblyName System.Security; \$p = $(ps_path "$1");
    \$b = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes(\$p), \$null, 'CurrentUser');
    \$o = [Console]::OpenStandardOutput(); \$o.Write(\$b, 0, \$b.Length); \$o.Flush()" | tr -d '\r'
}

read_pass() {  # $1 prompt, $2 "confirm" -> exported VOLT_KEY_PASS (unset by the caller)
  [ -n "${VOLT_KEY_PASS:-}" ] && { export VOLT_KEY_PASS; return; }
  local p1 p2
  read -rs -p "$1 " p1 < /dev/tty; echo >&2
  if [ "${2:-}" = confirm ]; then
    read -rs -p "Confirmer la phrase de passe : " p2 < /dev/tty; echo >&2
    [ "$p1" = "$p2" ] || { echo "les deux phrases diffèrent, rien n'est écrit" >&2; exit 2; }
    [ ${#p1} -ge 12 ] || { echo "phrase trop courte (12 caractères minimum), rien n'est écrit" >&2; exit 2; }
  fi
  export VOLT_KEY_PASS=$p1
}

ps_read() {  # Windows file -> stdout
  $PS "\$o = [Console]::OpenStandardOutput(); \$b = [IO.File]::ReadAllBytes('$1'); \$o.Write(\$b, 0, \$b.Length)"
}

ENC="-aes-256-cbc -pbkdf2 -iter 600000"

cmd=${1:-}; shift || true
case "$cmd" in
  create)
    name=${1:-$NAME_DEFAULT}
    openssl genpkey -algorithm ed25519 2> /dev/null | protect "$name"
    unprotect "$name" | openssl pkey -pubout ;;
  pubkey)
    unprotect "${1:-$NAME_DEFAULT}" | openssl pkey -pubout ;;
  sign)
    man=$1; name=${2:-$NAME_DEFAULT}
    [ -f "$man" ] || { echo "no manifest $man" >&2; exit 2; }
    pub=$(mktemp); trap 'rm -f "$pub"' EXIT
    unprotect "$name" | openssl pkey -pubout -out "$pub"
    unprotect "$name" | openssl pkeyutl -sign -inkey /dev/stdin -rawin -in "$man" -out "$man.sig"
    openssl pkeyutl -verify -pubin -inkey "$pub" -rawin -in "$man" -sigfile "$man.sig" > /dev/null
    echo "signed $man ($name, $(sha256sum "$man" | cut -c1-16))" ;;
  backup)
    dest=$1; name=${2:-$NAME_DEFAULT}
    $PS "if (Test-Path '$dest') { [Console]::Error.WriteLine('exists: $dest'); exit 3 }" \
      || { echo "refused: $dest exists (choose another file name)" >&2; exit 3; }
    read_pass "Phrase de passe de la sauvegarde (à noter hors du PC) :" confirm
    # shellcheck disable=SC2086
    unprotect "$name" | openssl enc $ENC -salt -pass env:VOLT_KEY_PASS \
      | $PS "\$f = [IO.File]::Create('$dest'); [Console]::OpenStandardInput().CopyTo(\$f); \$f.Close()"
    # Read the backup back: it must decrypt with this passphrase to the same key.
    want=$(unprotect "$name" | openssl pkey -pubout)
    # shellcheck disable=SC2086
    got=$(ps_read "$dest" | openssl enc -d $ENC -pass env:VOLT_KEY_PASS 2> /dev/null | openssl pkey -pubout 2> /dev/null) || got=
    unset VOLT_KEY_PASS
    [ -n "$got" ] && [ "$got" = "$want" ] || { echo "backup check FAILED: $dest does not restore this key" >&2; exit 4; }
    echo "backup written and checked (same public key): $dest" >&2 ;;
  restore)
    src=$1; name=${2:-$NAME_DEFAULT}
    read_pass "Phrase de passe de la sauvegarde :"
    # The key stays in memory (never a file) and is stored only if it decrypts to a valid Ed25519 key.
    # shellcheck disable=SC2086
    key=$(ps_read "$src" | openssl enc -d $ENC -pass env:VOLT_KEY_PASS 2> /dev/null | openssl pkey 2> /dev/null) || key=
    unset VOLT_KEY_PASS
    [ -n "$key" ] || { echo "restore refused: wrong passphrase or damaged backup, nothing stored" >&2; exit 4; }
    printf '%s\n' "$key" | protect "$name"
    unset key
    unprotect "$name" | openssl pkey -pubout ;;
  check)
    name=${1:-$NAME_DEFAULT}
    t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
    echo "voltnav data key check $(date -u +%FT%TZ)" > "$t/m"
    unprotect "$name" | openssl pkey -pubout -out "$t/pub"
    unprotect "$name" | openssl pkeyutl -sign -inkey /dev/stdin -rawin -in "$t/m" -out "$t/m.sig"
    openssl pkeyutl -verify -pubin -inkey "$t/pub" -rawin -in "$t/m" -sigfile "$t/m.sig" ;;
  *) sed -n 2,14p "$0"; exit 2 ;;
esac
