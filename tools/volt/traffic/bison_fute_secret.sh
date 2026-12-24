#!/bin/bash
# Bison Futé restricted feeds access (Action B and Action C share one login), on Guillaume's PC only. The login and
# password are typed by him, stored encrypted by Windows DPAPI for the current Windows user
# (%USERPROFILE%\voltnav-keys\bison-fute\acces.dpapi)
# and never written in clear, never in Git, a log, the chat or the APK. They are decrypted into a pipe only.
#
#   bison_fute_secret.sh store   asks the login and the password (hidden), stores them; refuses to overwrite
#   bison_fute_secret.sh check   HTTPS request to the Action B and C folders: prints only the HTTP statuses
# Runs in WSL; needs curl and powershell.exe.
set -euo pipefail
umask 077
PS="powershell.exe -NoProfile -NonInteractive -Command"
BASE=https://tipi.bison-fute.gouv.fr/bison-fute-restreint/publications-restreintes/grt
path="\$env:USERPROFILE + '\\voltnav-keys\\bison-fute\\acces.dpapi'"

case ${1:-} in
  store)
    read -rp "Identifiant Bison Futé : " user < /dev/tty
    read -rsp "Mot de passe (masqué) : " pass < /dev/tty; echo >&2
    [ -n "$user" ] && [ -n "$pass" ] || { echo "identifiant ou mot de passe vide" >&2; exit 2; }
    # printf is a shell builtin: the secret never appears in a command line.
    printf '%s:%s' "$user" "$pass" | $PS "Add-Type -AssemblyName System.Security; \$p = $path;
      if (Test-Path \$p) { [Console]::Error.WriteLine('existe déjà : ' + \$p); exit 3 }
      New-Item -ItemType Directory -Force -Path (Split-Path \$p) | Out-Null;
      \$ms = New-Object IO.MemoryStream; [Console]::OpenStandardInput().CopyTo(\$ms);
      [IO.File]::WriteAllBytes(\$p, [Security.Cryptography.ProtectedData]::Protect(\$ms.ToArray(), \$null, 'CurrentUser'));
      [Console]::Error.WriteLine('enregistré : ' + \$p)"
    unset user pass ;;
  check)
    for feed in ACTION-B ACTION-C; do
      # curl reads « user = "login:password" » from stdin (--config -): nothing in its command line.
      $PS "Add-Type -AssemblyName System.Security; \$p = $path;
        \$b = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes(\$p), \$null, 'CurrentUser');
        \$o = [Console]::OpenStandardOutput(); \$o.Write(\$b, 0, \$b.Length); \$o.Flush()" | tr -d '\r' \
        | sed 's/\\/\\\\/g; s/"/\\"/g; s/^/user = "/; s/$/"/' \
        | curl -s -o /dev/null -w "$feed : HTTP %{http_code}\n" --proto =https --max-time 30 --config - "$BASE/$feed/"
    done ;;
  *) sed -n 2,9p "$0"; exit 2 ;;
esac
