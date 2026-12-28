#!/usr/bin/env bash
# Runs the search relay on this machine, for development (the server runs compose.yaml, see README.md).
# Usage: run.sh <port> ign                  the IGN Géoplateforme, text only
#        run.sh <port> ban-pack <pack>...   local BAN address packs
set -euo pipefail
PORT="${1:?port}"; PROVIDER="${2:?ign or ban-pack}"; shift 2
HERE="$(cd "$(dirname "$0")" && pwd)"
ARGS=(--host 127.0.0.1 --port "$PORT" --provider "$PROVIDER")
if [[ "$PROVIDER" == ban-pack ]]; then ARGS+=(--packs "$@"); fi
# 1 GB of address space (glibc reserves 64 MB per thread arena) and low priority. No CPU-time limit: RLIMIT_CPU
# counts the whole life of the process and would kill a relay that runs for days.
exec prlimit --as=1073741824 -- nice -n 10 python3 -I -u -B "$HERE/server.py" "${ARGS[@]}"
