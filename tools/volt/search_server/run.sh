#!/usr/bin/env bash
# Runs the search prototype as an isolated, resource-limited process on 127.0.0.1 (docs/volt/ONLINE_SEARCH.md).
# Usage: run.sh <port> <pack.sqlite>...   Not deployed anywhere: deployment needs Guillaume's approval.
set -euo pipefail
PORT="${1:?port}"; shift
HERE="$(cd "$(dirname "$0")" && pwd)"
# 512 MB of address space, 64 open files, 2 CPU-minutes per restart cycle, lowest priority.
exec prlimit --as=536870912 --nofile=64 --cpu=120 -- nice -n 10 \
  python3 -I "$HERE/server.py" --host 127.0.0.1 --port "$PORT" --provider ban-pack --packs "$@"
