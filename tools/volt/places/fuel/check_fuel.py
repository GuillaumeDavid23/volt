#!/usr/bin/env python3
"""Watches the published fuel prices (FUEL_DATA.md §3.5): freshness, collection failures, files reachable.

    check_fuel.py --dir=DIR [--country=FR]                 on the server, reads the files
    check_fuel.py --url=https://…/packs/fuel/ [--country=FR] from outside, as an app would (HTTPS)

    check_fuel.py --dir=DIR --alert-state=FILE --notify-cmd='mail -s "VoltNav carburants" admin@…'
                                                       tells the administrator of a prolonged outage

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
import subprocess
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
# Administrator alerts: only a failure (an outage of 6 h or more) is sent, never a warning; then one reminder a day
# while it lasts, and one message when it ends.
REMIND_S = 24 * 3600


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


def alert(state: dict, reports: list[dict], now: int) -> tuple[str | None, dict]:
    """Message to send now (or None) and the new alert state. Pure: the caller sends, then saves the state."""
    failing = [r for r in reports if r["level"] == "fail"]
    if not failing:
        if state.get("since"):
            hours = (now - state["since"]) // 3600
            return f"Carburants : collecte rétablie après environ {hours} h de panne.", {}
        return None, {}
    since = state.get("since") or now
    if state.get("sent") and now - state["sent"] < REMIND_S:
        return None, dict(state, since=since)
    lines = ["Carburants : panne prolongée de la collecte" + (" (rappel)" if state.get("sent") else "") + "."]
    for r in failing:
        lines.append(f"{r['country']} : " + " ; ".join(r.get("problems", [])))
    return "\n".join(lines), {"since": since, "sent": now}


def _notify(cmd: str, message: str) -> bool:
    try:
        return subprocess.run(cmd, shell=True, input=message.encode("utf-8"), timeout=60).returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser()
    src = ap.add_mutually_exclusive_group(required=True)
    src.add_argument("--dir")
    src.add_argument("--url")
    ap.add_argument("--country", action="append", default=None)
    ap.add_argument("--alert-state", help="JSON file remembering the last alert (with --notify-cmd)")
    ap.add_argument("--notify-cmd", help="shell command reading the alert on stdin (mail, msmtp, a webhook…)")
    a = ap.parse_args(argv)
    if a.dir:
        def read(name):
            with open(os.path.join(a.dir, name), "rb") as f:
                return f.read()
    else:
        base = a.url if a.url.endswith("/") else a.url + "/"

        def read(name):
            return _get(base + name)
    worst, reports, now = 0, [], int(time.time())
    for country in a.country or ["FR"]:
        r = check(read, country, now)
        reports.append(r)
        print(json.dumps(r, ensure_ascii=False))
        worst = max(worst, {"ok": 0, "warn": 1, "fail": 2}[r["level"]])
    if a.notify_cmd and a.alert_state:
        try:
            with open(a.alert_state, encoding="utf-8") as f:
                state = json.load(f)
        except (OSError, ValueError):
            state = {}
        message, new_state = alert(state, reports, now)
        if message and not _notify(a.notify_cmd, message):
            # Not sent: keep the old state so that the next run tries again.
            print("alert not sent", file=sys.stderr)
            new_state = dict(state, since=new_state.get("since")) if new_state else state
        tmp = a.alert_state + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(new_state, f)
        os.replace(tmp, a.alert_state)
    return worst


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
