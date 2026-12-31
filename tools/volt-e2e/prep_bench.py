#!/usr/bin/env python3
"""Compares several builds of the app on one emulator: how long a trip takes to prepare, and what its sheet says.

  prep_bench.py time [--weather] [--cycles 3] [--runs 2] NAME=APK ...
      installs each build in turn, NAME after NAME, cycle after cycle; the first pass over the trips warms the app up,
      the next ones count. Writes $VOLT_OUT/runs.jsonl and the medians in $VOLT_OUT/summary.txt.
  prep_bench.py say NAME=APK ...
      reads the whole sheet of each trip (cards, details, both routes), then goes from one route to the other quickly and
      back: the sheet must say the same as before, and the same in every build. Exit 1 when it does not.

Debug builds of the emulator, online maps not needed: the maps of TRIPS are taken from the Organic Maps CDN. The car is an
e-208, the profile the economic one, the smart planner on; the phone has no network. Clock times are left out of the
comparison: a build started a minute later arrives a minute later.
"""

import json
import os
import re
import statistics
import subprocess
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

PKG = os.environ.get("VOLT_PKG", "fr.hexoria.volt.debug")
OUT = Path(os.environ.get("VOLT_OUT", "bench-out"))
MAPS = Path.home() / "voltnav-test/maps/261110"
CAR = "openev2020:926efa33-4c55-43df-80f3-4b8d2d65a00a"  # e-208 2020
DATA = f"/data/data/{PKG}"
# name: from, to, battery at the start, seconds allowed
TRIPS = {
    "abbeville-boulogne": ("50.1054,1.8338", "50.7264,1.6147", 32, 90),
    "paris-lille": ("48.8566,2.3522", "50.6366,3.0635", 80, 150),
}
MAP_NAMES = (
    ["France_Picardy_" + n for n in ("Somme", "Oise", "Aisne")]
    + ["France_Nord-Pas-de-Calais_" + n for n in ("Pas-de-Calais", "Lille")]
    + ["France_Ile-de-France_" + n for n in ("Paris", "Hauts-de-Seine", "Seine-Saint-Denis", "Val-dOise", "Seine-et-Marne")]
)
QUIET_S = 7
CLOCK = re.compile(r"\b\d{1,2}[:h]\d{2}\b(\s?[AP]M)?", re.I)


def adb(*args, timeout=120, check=False, **kw):
    return subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=timeout, check=check, **kw)


def sh(command, **kw):
    return adb("shell", command, **kw).stdout.replace("\r", "")


def say(text):
    print(text, flush=True)
    with open(OUT / "summary.txt", "a") as f:
        f.write(text + "\n")


def push_maps():
    MAPS.mkdir(parents=True, exist_ok=True)
    folder = f"/sdcard/Android/data/{PKG}/files/261110"
    sh(f"mkdir -p {folder}")
    there = sh(f"ls {folder}")
    for name in MAP_NAMES:
        file = MAPS / f"{name}.mwm"
        if not file.exists():
            part = file.with_suffix(".part")
            urllib.request.urlretrieve(f"https://cdn.organicmaps.app/maps/261110/{urllib.parse.quote(name)}.mwm", part)
            part.rename(file)
        if file.name not in there:
            adb("push", str(file), folder + "/", timeout=300, check=True)
    uid = re.search(r"uid:(\d+)", sh(f"pm list packages -U {PKG}"))[1]
    sh(f"chown -R {uid}:ext_data_rw {folder}")


def write_file(path, text):
    """Keeps the owner of a file of the app; a new one takes that of its folder."""
    local = OUT / "pushed.tmp"
    local.write_text(text)
    adb("push", str(local), "/data/local/tmp/volt-pushed", check=True)
    sh(f"cat /data/local/tmp/volt-pushed > '{path}'; chown $(stat -c %u:%g '{Path(path).parent}') '{path}'; restorecon '{path}'")


def configure(weather, smart=True):
    """The economic profile, the planner on or off, a made-up forecast or none. The app is stopped."""
    ini = sh(f"find {DATA} /sdcard/Android/data/{PKG} -name settings.ini 2>/dev/null").split()
    assert ini, "no settings.ini: the app never started"
    for path in ini:
        lines = [x for x in sh(f"cat '{path}'").splitlines() if x and not x.startswith("VoltNavigationProfile=")]
        write_file(path, "\n".join([*lines, "VoltNavigationProfile=economic"]) + "\n")
    prefs = f"{DATA}/shared_prefs/{PKG}_preferences.xml"
    xml = re.sub(r'\s*<boolean name="volt_smart_planner"[^>]*/>', "", sh(f"cat {prefs}"))
    write_file(prefs, xml.replace("</map>", f'<boolean name="volt_smart_planner" value="{str(smart).lower()}" />\n</map>'))
    now = int(sh("date +%s")) * 1000
    hour = 3_600_000
    rows = []
    if weather:
        for lat in range(486, 512, 2):
            for lon in range(12, 34, 2):
                for h in range(-2, 30):
                    # Colder, windier and wetter as the hours go by: leaving later changes the trip.
                    rows.append(f"{lat};{lon};{now // hour * hour + h * hour};{12 - h * 0.6:.1f};{3 + h * 0.4:.1f};340.0;{max(0, h - 3) * 0.1:.1f};{now}")
    write_file(f"{DATA}/files/volt_weather_cache.txt", "\n".join(rows) + "\n")


def start_app():
    sh(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {PKG}/app.organicmaps.DownloadResourcesActivity")
    for _ in range(120):
        if "MwmActivity" in sh("dumpsys activity activities | grep -m1 topResumedActivity"):
            break
        time.sleep(0.5)
    time.sleep(6)


def install(apk, first):
    sh(f"am force-stop {PKG}")
    done = adb("install", "-r", "-d", "-g", str(apk), timeout=300)
    assert "Success" in done.stdout, done.stdout + done.stderr
    if first:
        start_app()
        sh(f"am force-stop {PKG}")
        push_maps()
    # The same code for every build: compiled ahead, not half interpreted.
    sh(f"cmd package compile -m speed -f {PKG}", timeout=300)


def stamp(line):
    m = re.match(r"\s*(\d+\.\d+)", line)
    return float(m[1]) if m else None


def log():
    return adb("logcat", "-d", "-v", "epoch", "-b", "main,system,crash").stdout.splitlines()


def follow(limit):
    """The log of the app once the trip is ready and nothing is worked out any more."""
    end = time.time() + limit
    while time.time() < end:
        time.sleep(1.5)
        lines = log()
        marks = [x for x in lines if re.search(r"OMcore|VoltSmart|VoltTripPrep|request: \{", x) and not re.search(r"drape|df::", x)]
        ready = any("request: {" in x and "outcome=ready" in x for x in marks)
        others = any("VoltNav alternatives:" in x and "NoError" in x for x in marks)
        studied = any("VoltSmart" in x and "studies" in x for x in marks) or not follow.studies
        if ready and others and studied:
            last = max(stamp(x) for x in marks if re.search(r"studies|request: \{|VoltNav alternatives|Route found|ready \d+ms", x))
            if float(sh("date +%s.%N")) - last > QUIET_S:
                return lines, True
    return log(), False


follow.studies = True


def open_trip(name):
    start, finish, level, limit = TRIPS[name]
    lat, lon = start.split(",")
    subprocess.run([str(Path(__file__).with_name("gps.sh")), "set", lat, lon], capture_output=True)
    sh(f"am broadcast -n {PKG}/fr.hexoria.volt.app.VoltScenarioReceiver --es car '{CAR}' --ei level {level}")
    time.sleep(2)
    adb("logcat", "-b", "all", "-c")
    sh(f"am start -a android.intent.action.VIEW -d 'om://route?sll={start}&saddr=A&dll={finish}&daddr=B&type=vehicle'")
    return follow(limit)


def number(pattern, text):
    m = re.search(pattern, text)
    return float(m[1]) if m else None


def measure(lines, done):
    pid = sh(f"pidof {PKG}").strip()
    ours = [x for x in lines if re.match(rf"\s*[\d.]+\s+{pid}\s", x)]
    text = "\n".join(ours)
    begin = next((stamp(x) for x in ours if "Calculating the route of direct length" in x), None)
    request = next((x for x in ours if "request: {" in x and "outcome=ready" in x), "")
    studies = [x for x in ours if "VoltSmart" in x and "studies" in x]
    after = lambda x: round((stamp(x) - begin) * 1000) if begin and x else None  # noqa: E731
    alternatives = next((x for x in ours if "VoltNav alternatives:" in x and "NoError" in x), None)
    frames = [int(n) for n in re.findall(r"Skipped (\d+) frames", text)]
    gc = re.findall(r"GC freed ([\d.]+)(KB|MB)", text)
    pss = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {PKG}"))
    return {
        "done": done,
        "route_ms": number(r"route_ms=(\d+)", request),
        "start_ms": number(r"plan_ms=(\d+)", request),
        "variants_ms": number(r"variants_ms=(\d+)", request),
        "variants": number(r"variants=(\d+)", request),
        "alternatives_ms": round(1000 * (number(r"NoError in ([\d.]+) s", alternatives or "") or 0)) or None,
        "studies_work_ms": sum(int(n) for n in re.findall(r"studies in (\d+) ms", text)),
        "studies_rounds": len(re.findall(r"studies in (\d+) ms", text)),
        "end_ms": after(studies[-1]) if studies else None,
        "longest_pause_ms": round(max(frames, default=0) * 1000 / 60),
        "pauses_over_1s": sum(f >= 60 for f in frames),
        "busy_main": len(re.findall(r"VoltFreeze.*main busy", text)),
        "gc": len(gc),
        "gc_freed_mb": round(sum(float(n) / (1024 if u == "KB" else 1) for n, u in gc)),
        "pss_mb": round(int(pss[1]) / 1024) if pss else None,
        "crash": bool(re.search(r"FATAL EXCEPTION|Fatal signal", text)),
    }


def nodes():
    for _ in range(8):
        xml = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=60).stdout
        found = re.findall(r"<node [^>]*>", xml)
        if found:
            return found
        time.sleep(1)
    return []


def attribute(node, name):
    m = re.search(rf' {name}="([^"]*)"', node)
    return m[1].replace("&#10;", " ").replace("&amp;", "&").replace("&#8239;", " ") if m else ""


def centre(node):
    a, b, c, d = map(int, re.findall(r"\d+", attribute(node, "bounds")))
    return (a + c) // 2, (b + d) // 2


def with_id(found, name):
    return [n for n in found if attribute(n, "resource-id").endswith(":id/" + name)]


def tap(x, y):
    sh(f"input tap {x} {y}")


def pass_questions():
    for _ in range(8):
        skip = with_id(nodes(), "volt_quick_skip")
        if not skip:
            return
        tap(*centre(skip[0]))
        time.sleep(2)


def texts(found=None):
    out = []
    for n in found or nodes():
        if PKG not in attribute(n, "package"):
            continue
        text = CLOCK.sub("HH:MM", attribute(n, "text")).strip()
        if text:
            out.append(attribute(n, "resource-id").split("/")[-1] + "=" + text)
    return out


def folded():
    for _ in range(4):
        if with_id(nodes(), "volt_smart_card_role") or any(attribute(n, "text") == "Details" for n in nodes()):
            return
        sh("input swipe 540 1100 540 2200 250")
        time.sleep(1.5)


def whole_sheet(shot):
    """Every text of the sheet, folded then opened, read from its top to its end."""
    said = texts()
    details = [n for n in nodes() if attribute(n, "text") == "Details"]
    if details:
        tap(*centre(details[0]))
        time.sleep(2)
        previous = None
        for i in range(14):
            seen = texts()
            if seen == previous:
                break
            for t in seen:
                if t not in said:
                    said.append(t)
            if i in (0, 3):
                adb("exec-out", "screencap", "-p")
                with open(OUT / f"{shot}-{i}.png", "wb") as f:
                    subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
            previous = seen
            sh("input swipe 540 1900 540 1100 500")
            time.sleep(1)
    return said


def quiet(limit=90):
    end = time.time() + limit
    while time.time() < end:
        time.sleep(1.5)
        marks = [stamp(x) for x in log() if re.search(r"studies|VoltTripPrep|Route found|VoltNav alternatives|CalculateRoute", x)]
        marks = [m for m in marks if m]
        if not marks or float(sh("date +%s.%N")) - max(marks) > QUIET_S:
            return


def back_and_forth(cards, taps):
    for i in taps:
        tap(*cards[i])
        time.sleep(0.25)
    quiet()


def say_everything(builds):
    said = {}
    for name, apk in builds:
        install(apk, first=not said)
        for mode, weather, smart in (("plain", False, True), ("weather", True, True), ("planner-off", False, False)):
            configure(weather, smart)
            start_app()
            for trip in TRIPS:
                follow.studies = smart
                key = f"{trip}/{mode}"
                lines, done = open_trip(trip)
                pass_questions()
                quiet()
                sheets = {}
                shot = f"{name}-{trip}-{mode}"
                cards = [centre(n) for n in with_id(nodes(), "volt_smart_card_role")]
                sheets["A"] = texts()
                if len(cards) > 1:
                    back_and_forth(cards, [1, 0, 1, 0])
                    pass_questions()
                    sheets["A after B, A, B, A"] = texts()
                    back_and_forth(cards, [1])
                    pass_questions()
                    quiet()
                    sheets["B"] = texts()
                    back_and_forth(cards, [0, 1, 0, 1])
                    sheets["B after A, B, A, B"] = texts()
                    sheets["B, all"] = whole_sheet(shot + "-B")
                    folded()
                    back_and_forth(cards, [0])
                    folded()
                sheets["A, all"] = whole_sheet(shot + "-A")
                m = measure(lines, done)
                said.setdefault(key, {})[name] = sheets
                say(f"READ {name} {key}: ready {done}, {len(cards)} cards, {sum(map(len, sheets.values()))} texts, crash {m['crash'] or 'FATAL EXCEPTION' in chr(10).join(log())}")
                (OUT / "said.json").write_text(json.dumps(said, indent=1, ensure_ascii=False))
                sh("input keyevent BACK")
            (OUT / f"log-{name}-{mode}.txt").write_text("\n".join(log()))
            sh(f"am force-stop {PKG}")
    return judge(said)


def judge(said):
    ok = True
    for key, by_build in said.items():
        names = list(by_build)
        for name, sheets in by_build.items():
            for route in "AB":
                now, then = sheets.get(route), next((v for k, v in sheets.items() if k.startswith(route + " after")), None)
                if then is not None and sorted(set(now)) != sorted(set(then)):
                    ok = False
                    say(f"FAIL {name} {key}: route {route} after going back and forth: {sorted(set(now) ^ set(then))}")
            if name != names[0]:
                for sheet, seen in sheets.items():
                    first = by_build[names[0]].get(sheet)
                    if first is None or sorted(set(first)) != sorted(set(seen)):
                        ok = False
                        say(f"FAIL {name} against {names[0]}, {key}, {sheet}: {sorted(set(first or []) ^ set(seen))}")
    say(f"SAY RESULT {'PASS' if ok else 'FAIL'}")
    return ok


def time_everything(builds, cycles, runs, weather):
    rows = []
    for cycle in range(cycles):
        for name, apk in builds[cycle % len(builds):] + builds[: cycle % len(builds)]:
            install(apk, first=not rows)
            configure(weather)
            start_app()
            for run in range(runs + 1):
                for trip in TRIPS:
                    lines, done = open_trip(trip)
                    row = {"build": name, "trip": trip, "cycle": cycle, "warm": run > 0, **measure(lines, done)}
                    rows.append(row)
                    with open(OUT / "runs.jsonl", "a") as f:
                        f.write(json.dumps(row) + "\n")
                    print(row, flush=True)
                    if not done or cycle == 0 and run == 1:
                        (OUT / f"log-{name}-{trip}-{cycle}-{run}.txt").write_text("\n".join(lines))
                        with open(OUT / f"{name}-{trip}-{cycle}-{run}.png", "wb") as f:
                            subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
                    pass_questions()
            sh(f"am force-stop {PKG}")
    report(rows, [n for n, _ in builds])
    return all(r["done"] and not r["crash"] for r in rows)


def report(rows, names):
    fields = [k for k in rows[0] if k not in ("build", "trip", "cycle", "warm", "done", "crash")]
    for trip in TRIPS:
        say(f"\n{trip} (median / worst of the warm runs)\n" + f"{'':18}" + "".join(f"{n:>18}" for n in names))
        for field in fields:
            cells = []
            for name in names:
                values = [r[field] for r in rows if r["trip"] == trip and r["build"] == name and r["warm"] and r[field] is not None]
                cells.append(f"{statistics.median(values):.0f} / {max(values):.0f}" if values else "-")
            say(f"{field:18}" + "".join(f"{c:>18}" for c in cells))
    say(f"runs not finished: {sum(not r['done'] for r in rows)} of {len(rows)}, crashes: {sum(r['crash'] for r in rows)}")


def main(argv):
    options = {"--cycles": 3, "--runs": 2}
    weather, builds, mode = False, [], argv[0]
    args = iter(argv[1:])
    for a in args:
        if a == "--weather":
            weather = True
        elif a in options:
            options[a] = int(next(args))
        else:
            name, _, apk = a.partition("=")
            builds.append((name, Path(apk)))
    OUT.mkdir(parents=True, exist_ok=True)
    adb("root")
    time.sleep(2)
    adb("wait-for-device")
    adb("logcat", "-G", "16M")
    sh("cmd connectivity airplane-mode enable")
    subprocess.run([str(Path(__file__).with_name("gps.sh")), "start", *TRIPS["paris-lille"][0].split(",")])
    if mode == "say":
        return say_everything(builds)
    return time_everything(builds, options["--cycles"], options["--runs"], weather)


if __name__ == "__main__":
    sys.exit(0 if main(sys.argv[1:]) else 1)
