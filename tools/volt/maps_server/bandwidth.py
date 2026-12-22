#!/usr/bin/env python3
"""Daily bandwidth of the public map server, aggregated: no address, no path, no user agent.

Reads the access lines of nginx.conf (`<iso time> <status> <bytes> <class>`) on stdin, e.g. hourly from cron:
  docker logs --since 1h voltnav-maps 2>/dev/null | python3 bandwidth.py /srv/voltmaps/stats/bandwidth.json
and adds them to a JSON file {"YYYY-MM-DD": {"maps": {"bytes": n, "requests": n}, ..., "429": n}}.
"""
import json
import os
import re
import sys

LINE = re.compile(r"^(\d{4}-\d{2}-\d{2})T\S+ (\d{3}) (\d+) (maps|packs|meta)$")


def add(totals, lines):
    for raw in lines:
        m = LINE.match(raw.strip())
        if not m:
            continue
        day, status, size, cls = m.group(1), m.group(2), int(m.group(3)), m.group(4)
        d = totals.setdefault(day, {})
        c = d.setdefault(cls, {"bytes": 0, "requests": 0})
        c["bytes"] += size
        c["requests"] += 1
        if status == "429":
            d["429"] = d.get("429", 0) + 1
    return totals


def main(path):
    totals = json.load(open(path)) if os.path.exists(path) else {}
    add(totals, sys.stdin)
    tmp = path + ".tmp"
    with open(tmp, "w") as f:
        json.dump(totals, f, indent=1, sort_keys=True)
    os.replace(tmp, path)


if __name__ == "__main__":
    main(sys.argv[1])
