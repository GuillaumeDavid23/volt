#!/usr/bin/env python3
"""Watches the published fuel prices (FUEL_DATA.md §3.5): freshness, collection failures, files reachable.

    check_fuel.py --dir=DIR [--country=FR]                 on the server, reads the files
    check_fuel.py --url=https://…/packs/fuel/ [--country=FR] from outside, as an app would (HTTPS)

Basic auth for --url from the environment: VOLT_CHECK_USER and VOLT_CHECK_PASSWORD (never on the command line).
Prints one JSON line per country and exits 0 (ok), 1 (warning) or 2 (failure), for cron and the existing
endpoint checks. Python standard library only.
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import sys
import time
import urllib.request

# Collected hourly: a published file older than this means the job stopped or keeps failing.
WARN_FILE_AGE_S = 3 * 3600
FAIL_FILE_AGE_S = 12 * 3600
# The newest declared price lags the download by minutes when the source is alive (37 min on 22/12).
WARN_SOURCE_LAG_S = 6 * 3600
FAIL_SOURCE_LAG_S = 48 * 3600
WARN_FAILURES = 2
FAIL_FAILURES = 6


def _get(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "volt-fuel-check/1"})
    user, password = os.environ.get("VOLT_CHECK_USER"), os.environ.get("VOLT_CHECK_PASSWORD")
    if user and password:
        req.add_header("Authorization", "Basic " + base64.b64encode(f"{user}:{password}".encode()).decode())
    with urllib.request.urlopen(req, timeout=60) as resp:
        return resp.read()


def check(read, country: str, now: int) -> dict:
    """read(name) -> bytes, or raises OSError. Returns the report with its level."""
    problems, warnings = [], []
    report = {"country": country, "checked": now}
    try:
        index = json.loads(read(f"fuel-prices-{country}.json"))
    except (OSError, ValueError) as e:
        return dict(report, level="fail", problems=[f"index unreachable or unreadable: {e}"])
    report.update(file=index.get("file"), stations=index.get("stations"))
    file_age = now - int(index.get("fetched", 0))
    lag = int(index.get("fetched", 0)) - int(index.get("latest_price", 0))
    report.update(file_age_min=file_age // 60, source_lag_min=lag // 60)
    (problems if file_age > FAIL_FILE_AGE_S else warnings if file_age > WARN_FILE_AGE_S else []).append(
        f"published file is {file_age // 60} min old")
    (problems if lag > FAIL_SOURCE_LAG_S else warnings if lag > WARN_SOURCE_LAG_S else []).append(
        f"newest declared price is {lag // 60} min older than the download")
    try:
        data = read(index["file"])
        if len(data) != index.get("size") or hashlib.sha256(data).hexdigest() != index.get("sha256"):
            problems.append("published file does not match its index (size or SHA-256)")
    except (OSError, KeyError) as e:
        problems.append(f"published file unreachable: {e}")
    try:
        status = json.loads(read(f"fuel-prices-{country}.status.json"))
        failures = int(status.get("consecutive_failures", 0))
        report.update(consecutive_failures=failures, last_message=status.get("last_message"))
        if failures >= FAIL_FAILURES:
            problems.append(f"{failures} collections failed in a row")
        elif failures >= WARN_FAILURES:
            warnings.append(f"{failures} collections failed in a row")
    except (OSError, ValueError):
        warnings.append("no collection status (job never ran here, or not published)")
    level = "fail" if problems else "warn" if warnings else "ok"
    return dict(report, level=level, problems=problems, warnings=warnings)


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser()
    src = ap.add_mutually_exclusive_group(required=True)
    src.add_argument("--dir")
    src.add_argument("--url")
    ap.add_argument("--country", action="append", default=None)
    a = ap.parse_args(argv)
    if a.dir:
        def read(name):
            with open(os.path.join(a.dir, name), "rb") as f:
                return f.read()
    else:
        base = a.url if a.url.endswith("/") else a.url + "/"

        def read(name):
            return _get(base + name)
    worst = 0
    for country in a.country or ["FR"]:
        r = check(read, country, int(time.time()))
        print(json.dumps(r, ensure_ascii=False))
        worst = max(worst, {"ok": 0, "warn": 1, "fail": 2}[r["level"]])
    return worst


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
