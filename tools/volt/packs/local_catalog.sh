#!/usr/bin/env bash
# Serves a test catalog to the Android emulator (http://10.0.2.2:PORT/catalog.json), for the grouped emulator
# campaign only: docs/volt/DATA_PACKS.md. Usage: local_catalog.sh ZONES_JSON PACK.sqlite.gz [...]
set -euo pipefail
PORT=${PORT:-8788}
ZONES=$1; shift
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(mktemp -d)
BASE="http://10.0.2.2:$PORT/"
mkdir -p "$ROOT/packs/FR"
for p in "$@"; do
  kind=$(python3 - "$p" <<'P'
import gzip, json, sqlite3, sys, tempfile
with tempfile.NamedTemporaryFile(suffix=".sqlite") as t:
    t.write(gzip.open(sys.argv[1]).read()); t.flush()
    meta = dict(sqlite3.connect(t.name).execute("SELECT key, value FROM meta"))
print(json.loads(meta.get("kind", '"places"')))
P
)
  mkdir -p "$ROOT/packs/FR/$kind"
  cp "$p" "$ROOT/packs/FR/$kind/"
done
python3 "$HERE/make_manifest.py" --country FR --zones "$ZONES" --base-url "${BASE}packs/FR/" \
  --out "$ROOT/packs/FR/manifest.json" "$@" > /dev/null
python3 "$HERE/make_catalog.py" --base-url "$BASE" --pack-manifest "FR:France=$ROOT/packs/FR/manifest.json" \
  --out "$ROOT/catalog.json" > /dev/null
echo "Catalog: ${BASE}catalog.json (files in $ROOT)"
cd "$ROOT" && exec python3 -m http.server "$PORT" --bind 127.0.0.1
