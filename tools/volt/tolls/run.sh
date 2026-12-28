#!/usr/bin/env bash
# Official grids -> toll_tariffs.json and its test routes. Sources, yearly update and checks: docs/volt/TOLLS.md.
# Usage: TOLL_WORK=/path/to/work tools/volt/tolls/run.sh OUT.json ROUTES.txt   (needs python3, pdfplumber, pdftotext)
set -euo pipefail
cd "$(dirname "$0")"
: "${TOLL_WORK:?folder holding dl/ (documents listed in TOLLS.md)}"
mkdir -p "$TOLL_WORK/v" "$TOLL_WORK/t"
py() { python3 -I "$@"; }

# 1. Documents -> prices. Each Vinci page is read on its own: they run side by side.
if [ ! -e "$TOLL_WORK/v/done" ]; then
  [ -e "$TOLL_WORK/v/aprr.json" ] || py aprr.py "$TOLL_WORK/v/aprr.json" "APRR:2026-02-01:$TOLL_WORK/dl/aprr.csv" "AREA:2026-02-01:$TOLL_WORK/dl/area.csv"
  pdftotext -layout "$TOLL_WORK/dl/cofiroute.pdf" "$TOLL_WORK/v/cofiroute.txt" 2> "$TOLL_WORK/v/cofiroute.log"
  py sanef.py > "$TOLL_WORK/v/sanef.log"
  export -f py
  { for p in {7..15}; do echo "asf-guide.pdf a $p 9"; done; echo "escota.pdf e 7 1"; } |
    xargs -P "$(nproc)" -L 1 bash -c 'py vinci_classes.py "$TOLL_WORK/dl/$0" "$@"' > "$TOLL_WORK/v/vinci.log"
  touch "$TOLL_WORK/v/done"
fi

# 2. Prices, points where a car pays, control on real routes, file for the app.
py prices.py | tee "$TOLL_WORK/t/prices.log" | grep -E "conflicts|disagree"
py gates.py > "$TOLL_WORK/t/gates.log"
py routes.py fetch
py gates_on_roads.py > "$TOLL_WORK/t/gates_on_roads.log"
py routes.py > "$TOLL_WORK/t/routes.log"
grep -c "km  " "$TOLL_WORK/t/routes.log" | sed 's/$/ routes fully priced/'
py emit.py "$1"
py fixture.py "$2"
