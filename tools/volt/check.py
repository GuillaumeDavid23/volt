#!/usr/bin/env python3
"""Checks a change in the time it deserves. Same tests everywhere: only the choice changes.

  check.py quick   [FILE ...]        while writing: files not committed yet, the tests that name them, style, screens
  check.py feature [--since COMMIT]  a whole feature: every test of the modules it reaches, C++ and Python included
  check.py release                   everything, then the trips on the emulator when this computer has one

The tests are chosen from the code (modules.py), never from a list kept by hand. A test that passed is not played again
while nothing it depends on changed: --fresh forgets that. Anything left out is written at the end, with the reason.
Screens drawn by the tests go to android/build/volt-checks/screens, those that moved to screens-changed.
Method and measures: docs/volt/CHECKS.md. Python 3.9+, standard library (Pillow to compare the screens).
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path, PurePosixPath

import modules
import run_python_tests

ROOT = modules.ROOT
WORK = ROOT / "android/build/volt-checks"
STORE = Path(os.environ.get("VOLT_CHECKS_STORE", Path.home() / ".cache/volt-checks/passed.json"))
ENGINE = Path(os.environ.get("BUILD", next((str(p.parent) for p in sorted(ROOT.glob("build*/build.ninja"))),
                                          str(ROOT / "build/engine-tests"))))
CANDIDATE = "origin/claude/voltnav-611-candidate"
QUICK_TEST_S = 20  # time of tests that quick accepts to play, by their last known duration
PROJECTS = {  # Gradle project: (folder, test task)
    ":app": ("android/app", "testGoogleDebugUnitTest"),
    ":libs:ev": ("android/libs/ev", "testDebugUnitTest"),
    ":libs:car": ("android/libs/car", "testDebugUnitTest"),
    ":sdk": ("android/sdk", "testDebugUnitTest"),
    **{":" + f.replace("/", ":"): (f"android/{f}", "testDebugUnitTest") for f in (
        "libs/googleassistant", "libs/wear-protocol-gms", "sdk/car", "sdk/location/gms/google", "sdk/wear/core",
        "sdk/wear/gms", "sdk/widgets/speedlimit")},
    ":wear": ("android/wear", "testGoogleDebugUnitTest"),
}
STYLED = (":app", ":libs:ev")
BUILD_FILES = re.compile(r"^android/(.*\.gradle|gradle\.properties|gradle/.*|gradlew)$")
NOISE = re.compile(r"\s*$|Picked up|OpenJDK|=====|-----|\* Try:|> (Run with|Get more help)|Version|Build(ing|ing for) |Create separate|"
                   r"The release signing")
TEST = re.compile(r"@(?:Parameterized)?Test\b")


class Files:
    """The tracked files and those not committed yet, with a fingerprint of their contents."""

    def __init__(self):
        self.hash = {}
        for line in modules.git("ls-files", "-s", "-z").split("\0")[:-1]:
            meta, path = line.split("\t", 1)
            self.hash[path] = meta.split()[1]
        self.pending = []
        fields = iter(modules.git("status", "--porcelain", "-z", "--untracked-files=all", "--ignore-submodules=dirty").split("\0")[:-1])
        for entry in fields:
            state, path = entry[:2], entry[3:]
            if "R" in state:
                self.touch(next(fields))
            self.touch(path)

    def touch(self, path):
        self.pending.append(path)
        full = ROOT / path
        if full.is_file():
            self.hash[path] = hashlib.sha1(full.read_bytes()).hexdigest()
        else:
            self.hash.pop(path, None)

    def print_of(self, paths):
        h = hashlib.sha256()
        for p in sorted(paths):
            h.update(f"{p} {self.hash.get(p, '-')}\n".encode())
        return h.hexdigest()


class Passed:
    """What passed, and the fingerprint of everything it depended on at that time."""

    def __init__(self, fresh):
        try:
            self.data = json.loads(STORE.read_text())
        except (FileNotFoundError, ValueError):
            self.data = {}
        self.fresh = fresh

    def holds(self, name, fingerprint):
        return not self.fresh and self.data.get(name, {}).get("on", {}).get(fingerprint) is not None

    def seconds(self, name):
        return self.data.get(name, {}).get("seconds", 30 if "Screenshots" in name else 1)

    def add(self, name, fingerprint, seconds):
        one = self.data.setdefault(name, {"on": {}})
        one["seconds"] = round(seconds, 2)
        one["on"].pop(fingerprint, None)
        one["on"][fingerprint] = time.strftime("%Y-%m-%d")
        for old in list(one["on"])[:-20]:  # the last states: going back to a branch keeps its results
            del one["on"][old]

    def save(self):
        STORE.parent.mkdir(parents=True, exist_ok=True)
        part = STORE.with_suffix(f".{os.getpid()}")
        part.write_text(json.dumps(self.data))
        part.replace(STORE)


class Plan:
    def __init__(self, files, map_, used_by):
        self.files, self.map, self.used_by = files, map_, used_by
        self.uses = defaultdict(set)
        for g, fs in used_by.items():
            for f in fs:
                self.uses[f].add(g)
        self.jvm = {}  # (project, class) -> file
        for f in map_.files:
            c = modules.command(f) if modules.is_test(f) and f.startswith("android/") else None
            if c and c[0].startswith("jvm ") and c[0][4:] in PROJECTS and TEST.search(modules.read(f)):
                self.jvm[c[0][4:], c[1]] = f
        self.classes = set(self.jvm.values())
        self.shared = {}

    def closure(self, file):
        seen, todo = {file}, [file]
        while todo:
            for g in self.uses[todo.pop()] - seen:
                seen.add(g)
                todo.append(g)
        return seen

    def read_by_path(self, texts):
        """Files that a test opens by their path ("../../../tools/volt/x.py"): every tracked file under it."""
        found = set()
        for text in texts:
            for path in re.findall(r'"([\w./-]+/[\w./-]*)', text):
                path = re.sub(r"^(\.\./)+", "", path)
                for full in (path, f"android/{path}"):
                    if len(full.strip("/").split("/")) > 2 or full.startswith("data/"):
                        found |= {f for f in self.files.hash if f == full or f.startswith(full.rstrip("/") + "/")} \
                            if full.split("/")[0] in ("tools", "data", "docs", "android") else set()
        return found

    def jvm_print(self, project, name):
        """Everything that can change the result of a test class. When in doubt, more rather than less."""
        file = self.jvm[project, name]
        needs = self.closure(file)
        if project not in self.shared:
            folder = PROJECTS[project][0]
            other = {f for f in self.files.hash if BUILD_FILES.match(f)}
            if project == ":libs:ev":
                other |= {f for f in self.files.hash if f.startswith(f"{folder}/src/") and not f.endswith((".kt", ".java"))}
            else:
                # Android code opens classes through layouts and manifests: all the code and resources of the app count.
                other |= {f for f in self.files.hash if f.startswith("android/") and not modules.is_test(f)
                          and "/src/" in f and not f.startswith("android/sdk/src/main/cpp/")}
                other |= {f for f in self.files.hash if f.startswith(f"{folder}/src/test/resources/")}
            self.shared[project] = self.files.print_of(other)
        needs |= self.read_by_path(modules.read(f) for f in needs if modules.is_test(f))
        return self.shared[project] + self.files.print_of(needs)

    def python_print(self, path):
        folder = str(PurePosixPath(path).parent)
        near = {f for f in self.files.hash if f.startswith(folder + "/")} | self.read_by_path([modules.read(path)])
        return self.files.print_of(near)

    def engine_print(self):
        return self.files.print_of(f for f in self.files.hash if modules.NATIVE.match(f)
                                   or f == "tools/volt/engine_tests.sh")

    def emulator_print(self):
        """The app, its engine and its data, then the trips themselves."""
        return self.files.print_of(f for f in self.files.hash if not modules.DOC.search(f) and (
            modules.NATIVE.match(f) or f.startswith("tools/volt-e2e/")
            or f.startswith("android/") and "/src/test/" not in f))


class Clock:
    def __init__(self):
        self.start, self.steps = time.time(), []

    def step(self, name, seconds, ok, detail=""):
        self.steps.append((name, seconds, ok, detail))
        print(f"  {'ok  ' if ok else 'FAIL'} {seconds:6.1f} s  {name}{': ' + detail if detail else ''}", flush=True)

    def failed(self):
        return [s for s in self.steps if not s[2]]


def java_env():
    """Robolectric reads its Android from Google's copy of Maven Central, which refuses fewer calls (see the CI)."""
    env = dict(os.environ)
    if "robolectric.dependency" not in env.get("JAVA_TOOL_OPTIONS", ""):
        env["JAVA_TOOL_OPTIONS"] = (env.get("JAVA_TOOL_OPTIONS", "") + " -Drobolectric.dependency.repo.url="
                                    "https://maven-central.storage-download.googleapis.com/maven2 "
                                    "-Drobolectric.dependency.repo.id=gcs-maven-central").strip()
    return env


def gradle(plan, passed, clock, tests, style, mode):
    """Runs the chosen test classes and style checks in one call. tests: {(project, class): fingerprint}."""
    chosen = WORK / "select"
    shutil.rmtree(chosen, ignore_errors=True)
    chosen.mkdir(parents=True)
    by_project = defaultdict(list)
    for project, name in tests:
        by_project[project].append(name)
    for project, names in by_project.items():
        full = [re.search(r"^package\s+([\w.]+)", modules.read(plan.jvm[project, n]), re.M)[1] + "." + n for n in names]
        (chosen / f"{project[1:].replace(':', '-')}.tests").write_text("\n".join(sorted(full)) + "\n")
    for project, files in style.items():
        (chosen / f"{project[1:].replace(':', '-')}.kt").write_text("\n".join(files) + "\n")
    env = java_env()
    screens = WORK / "screens"
    shutil.rmtree(WORK / "screens-now", ignore_errors=True)
    if any("Screenshots" in name for _, name in tests):
        # A feature draws every screen once, in the sweep. The older, wider capture tests are for a release.
        env["VOLT_SWEEP_DIR" if mode == "feature" else "VOLT_SCREENSHOTS_DIR"] = str(WORK / "screens-now")
        if mode == "quick":
            env["VOLT_SWEEP_QUICK"] = "1"
    # Always the same list of tasks: Gradle then starts from its saved configuration. Those without a choice are skipped.
    tasks = [f"{p}:{task}" for p, (_, task) in PROJECTS.items()]
    tasks += [f"{p}:{t}" for p in STYLED for t in ("ktlintCheck", "detektCheck")]
    command = ["./gradlew", "-q", "-Parm64", "-Pvolt.checks", "-Pvolt.select", "--configuration-cache", "--continue", *tasks]
    t0 = time.time()
    r = subprocess.run(command, cwd=ROOT / "android", env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    (WORK / "gradle.log").write_text(r.stdout)
    seconds, ran, broken = time.time() - t0, 0, []
    for (project, name), fingerprint in tests.items():
        folder, task = PROJECTS[project]
        found = [f for f in (ROOT / folder / "build/test-results" / task).glob(f"TEST-*.{name}.xml")
                 if r.returncode == 0 or f.stat().st_mtime > t0]
        if not found:
            broken.append(f"{name} did not run")
            continue
        suite = ET.parse(found[0]).getroot()
        ran += int(suite.get("tests")) - int(suite.get("skipped"))
        bad = [c.get("name") for c in suite.iter("testcase") if c.find("failure") is not None or c.find("error") is not None]
        if bad:
            broken.append(f"{name}: {', '.join(bad)}")
        else:
            passed.add(f"{project} {name}", fingerprint, float(suite.get("time")))
    styled = ", style of " + ("all files" if ["*"] in style.values() else f"{sum(map(len, style.values()))} files") if style else ""
    ok = r.returncode == 0 and not broken
    clock.step("Kotlin and Java", seconds, ok, f"{ran} tests in {len(tests)} classes{styled}")
    for b in broken[:20]:
        print("       ", b)
    if r.returncode and not any("did not run" not in b for b in broken):
        print("\n".join(line for line in r.stdout.splitlines() if not NOISE.match(line))[:3000])
    if r.returncode:
        print(f"        Full log: {WORK / 'gradle.log'}")
    now = WORK / "screens-now"
    if now.exists():
        compare(clock, screens, now)


def compare(clock, before, now):
    """Shows the screens that moved since the last time they were drawn, then keeps the new ones."""
    t0, drawn = time.time(), [p.relative_to(now) for p in now.rglob("*.png")]
    old = WORK / "screens-old"
    shutil.rmtree(old, ignore_errors=True)
    for p in drawn:
        if (before / p).exists():
            (old / p).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(before / p, old / p)
    changed = WORK / "screens-changed"
    shutil.rmtree(changed, ignore_errors=True)
    detail = f"{len(drawn)} drawn, first time: nothing to compare with"
    if old.exists():
        r = subprocess.run([sys.executable, str(ROOT / "tools/volt/compare_screens.py"), str(old), str(now), "--out", str(changed)],
                           capture_output=True, text=True)
        moved = len(list(changed.rglob("*.png"))) if changed.exists() else 0
        detail = f"{len(drawn)} drawn, {moved} moved" + (f": {changed}" if moved else "")
        if r.returncode:
            detail = f"{len(drawn)} drawn, not compared: {(r.stderr or r.stdout).strip().splitlines()[-1]}"
    for p in drawn:
        (before / p).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(now / p, before / p)
    clock.step("Screens", time.time() - t0, True, detail)


def python(passed, clock, tests):
    t0, failed, count = time.time(), [], 0
    with ThreadPoolExecutor(os.cpu_count()) as pool:
        for path, ok, n, _, r in pool.map(run_python_tests.run, tests):
            count += n or 0
            if ok:
                passed.add(f"python {path}", tests[path], 0)
            else:
                failed.append(path + "\n" + (r.stdout + r.stderr)[-2000:])
    clock.step("Python", time.time() - t0, not failed, f"{count} tests in {len(tests)} files")
    print(*failed, sep="\n", end="\n" if failed else "")


def engine_quick(plan, clock, suites, changed):
    """Builds the test programs of the changed libraries, then plays the tests of the files that include the change."""
    t0, log = time.time(), WORK / "engine.log"
    r = subprocess.run(["cmake", "--build", str(ENGINE), "--target", *suites], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    log.write_text(r.stdout)
    bad, count, near = r.returncode, 0, set()
    for f in changed:
        both = {f, str(PurePosixPath(f).with_suffix(".hpp")), str(PurePosixPath(f).with_suffix(".cpp"))}
        near |= {t for one in both for t in plan.used_by.get(one, set()) | {one} if t.endswith("_tests.cpp")}
    for suite in suites if not bad else []:
        names = [n for t in sorted(near) if f"/{suite}/" in t
                 for n in re.findall(r"^UNIT_(?:CLASS_)?TEST\((?:\w+,\s*)?(\w+)\)", modules.read(t), re.M)]
        data = ROOT / "data"
        r = subprocess.run([str(ENGINE / suite), f"--data_path={data}", f"--user_resource_path={data}",
                            f"--writable_path={ENGINE / 'test_writable' / suite}", *([f"--filter=({'|'.join(names)})$"] if names else [])],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
        ran = len(re.findall(r"^Running ", r.stdout, re.M))
        count += ran
        log.write_text(log.read_text() + r.stdout)
        bad = bad or r.returncode or not ran
    clock.step("C++", time.time() - t0, not bad, f"{count} tests in {', '.join(suites)}")
    if bad:
        print("\n".join(log.read_text().splitlines()[-30:]))


def engine(passed, clock, suites, fingerprint):
    t0 = time.time()
    log = WORK / "engine.log"
    with open(log, "w") as out:
        r = subprocess.run([str(ROOT / "tools/volt/engine_tests.sh"), *suites], stdout=out, stderr=subprocess.STDOUT,
                           env={**os.environ, "BUILD": str(ENGINE)})
    clock.step("C++", time.time() - t0, r.returncode == 0, f"{len(suites)} suites")
    if r.returncode:
        print("\n".join(log.read_text(errors="replace").splitlines()[-30:]))
    # The suites that passed stay proved when another one failed.
    report = ENGINE / "junit.xml"
    if not report.exists() or report.stat().st_mtime < t0:
        return
    cases = [(re.sub(r"_part\d$", "", c.get("name")), c.get("status")) for c in ET.parse(report).getroot().iter("testcase")]
    for s in suites:
        played = [status for name, status in cases if name == s]
        if played and set(played) == {"run"}:
            passed.add(f"c++ {s}", fingerprint, 0)


def emulator(passed, clock, fingerprint):
    """The trips on this computer's emulator, on an APK built from this very state."""
    r = subprocess.run([str(ROOT / "tools/volt-e2e/campaign.sh")])
    clock.step("Emulator", 0, r.returncode == 0, "smoke, flows, routes, interruptions: see its own times above")
    if r.returncode == 0:
        passed.add("emulator", fingerprint, 0)


def choose_quick(plan, passed, changed, prints):
    """Tests that name a changed file, the closest first, within the time of a quick check. The rest is for feature."""
    near = defaultdict(int)
    for f in changed:
        stem = PurePosixPath(f).stem
        for t in {f} | plan.used_by.get(f, set()):
            near[t] = max(near[t], 3 if t == f else 2 if PurePosixPath(t).stem.startswith(stem) else 1)
        if not any(t in near for t in plan.used_by.get(f, set()) | {f} if t in plan.classes):
            # No test names this file: those of the code that uses it.
            for t in {t for u in plan.used_by.get(f, ()) for t in plan.used_by.get(u, ())}:
                near[t] = max(near[t], 0)
    picked, later, budget = {}, [], QUICK_TEST_S
    ranked = sorted(((near[f], key) for key, f in plan.jvm.items() if f in near),
                    key=lambda x: (-x[0], passed.seconds(" ".join(x[1])), x[1]))
    for rank, key in ranked:
        seconds = passed.seconds(" ".join(key))
        if "Sweep" in key[1] or (rank < 3 and budget < seconds):
            later.append(key[1])
            continue
        budget -= seconds
        picked[key] = prints(key)
    return picked, later


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("level", choices=("quick", "feature", "release"))
    p.add_argument("files", nargs="*", help="quick: these files rather than those not committed")
    p.add_argument("--since", help=f"feature: compare with this commit (default: {CANDIDATE})")
    p.add_argument("--fresh", action="store_true", help="play again the tests already passed")
    p.add_argument("--plan", action="store_true", help="only say what would run")
    a = p.parse_args()
    clock = Clock()
    WORK.mkdir(parents=True, exist_ok=True)

    files, map_ = Files(), modules.load()
    map_.files = [f for f in files.hash if not modules.DOC.search(f)]
    used_by = modules.users(map_.files)
    plan, passed = Plan(files, map_, used_by), Passed(a.fresh)
    changed = set(a.files or files.pending)
    if a.level == "feature":
        changed |= set(modules.git("diff", "--name-only", f"{a.since or CANDIDATE}...HEAD").split())
    elif a.level == "quick" and not changed:
        changed = set(modules.git("diff", "--name-only", "HEAD^", "HEAD").split())
        print("Nothing left to commit: checking the last commit")
    changed = {f for f in changed if not modules.DOC.search(f)}
    todo = []  # what this run does not prove

    prints = lambda key: plan.jvm_print(*key)
    kotlin = {pr: sorted(f[len(folder) + 1:] for f in changed if f.endswith(".kt") and f.startswith(folder + "/src/") and f in files.hash)
              for pr, (folder, _) in PROJECTS.items() if pr in STYLED}
    kotlin = {k: v for k, v in kotlin.items() if v}
    if a.level == "release":
        jvm = {key: prints(key) for key in plan.jvm}
        py = modules.python_tests(map_.files)
        suites = modules.cpp_suites(map_.files, used_by, None)
        kotlin = {pr: ["*"] for pr in STYLED}
    else:
        r = modules.impact(map_, sorted(changed), used_by)
        print(f"{len(changed)} files changed, modules: {', '.join(r['changed']) or 'none'}"
              + (f"; used by {', '.join(r['dependents'])}" if r["dependents"] else ""))
        py = sorted(set(r["tests"].get("python", [])) & set(modules.python_tests(map_.files)))
        suites = r["tests"].get("c++", [])
        if a.level == "quick":
            jvm, later = choose_quick(plan, passed, changed, prints)
            bare = [PurePosixPath(f).name for f in changed if f.startswith("android/") and "/src/main/" in f and f.endswith((".kt", ".java"))
                    and not any(t in plan.classes for t in used_by.get(f, ()))]
            if bare:
                todo.append("no test names these files: " + ", ".join(sorted(bare)))
            if later:
                todo.append(f"feature plays {len(later)} more classes that use these files: {', '.join(sorted(later)[:6])}"
                            + ("…" if len(later) > 6 else ""))
            py = [t for t in py if any(str(PurePosixPath(t).parent) == str(PurePosixPath(f).parent) for f in changed)
                  and (t in changed or any(PurePosixPath(f).stem in modules.read(t) for f in changed))]
            own = {PurePosixPath(f).parts[1] + "_tests" for f in changed if f.startswith("libs/")}
            left = [s for s in suites if s not in own]
            suites = [s for s in suites if s in own]
            if left:
                todo.append(f"feature plays {len(left)} more C++ suites")
        else:
            wide = any(BUILD_FILES.match(f) for f in changed)
            names = {(k[4:], n) for k, v in r["tests"].items() if k.startswith("jvm ") for n in v}
            jvm = {key: prints(key) for key in plan.jvm if wide or key in names}
            kotlin = {pr: ["*"] for pr in STYLED} if wide else kotlin
            if r["tests"].get("emulator"):
                todo.append("on an emulator, before delivery: " + ", ".join(r["tests"]["emulator"]))
        todo += [f"by hand, {m}: {t}" for m, t in r["by_hand"].items()] if a.level == "feature" else []

    known = [k for k, v in jvm.items() if passed.holds(" ".join(k), v)]
    jvm = {k: v for k, v in jvm.items() if k not in known}
    py = {t: plan.python_print(t) for t in py}
    known_py = [t for t, v in py.items() if passed.holds(f"python {t}", v)]
    py = {t: v for t, v in py.items() if t not in known_py}
    native = plan.engine_print() if suites else None
    known_cpp = [s for s in suites if passed.holds(f"c++ {s}", native)]
    suites = [s for s in suites if s not in known_cpp]
    if known or known_py or known_cpp:
        print(f"Already proved on the same code: {len(known)} Kotlin and Java classes, {len(known_py)} Python files, "
              f"{len(known_cpp)} C++ suites")
    clock.step("Choice of the tests", time.time() - clock.start, True,
               f"{len(jvm)} Kotlin and Java classes, {len(py)} Python files, {len(suites)} C++ suites")
    if a.plan:
        print("\n".join([" ".join(k) for k in sorted(jvm)] + sorted(py) + suites))
        return 0

    try:
        if a.level != "quick":
            t0 = time.time()
            errors, _ = modules.check(map_, used_by)
            r = subprocess.run([sys.executable, str(ROOT / "tools/volt/trip_privacy_check.py")], capture_output=True, text=True)
            clock.step("Modules, no real trip", time.time() - t0, not errors and r.returncode == 0)
            print(*errors, r.stdout if r.returncode else "", sep="\n", end="")
        with ThreadPoolExecutor(1) as beside:
            scripts = beside.submit(python, passed, clock, py) if py else None
            if jvm or kotlin:
                gradle(plan, passed, clock, jvm, kotlin, a.level)
            if scripts:
                scripts.result()
        if suites and a.level == "quick" and (ENGINE / "build.ninja").exists():
            engine_quick(plan, clock, suites, changed)
        elif suites and (ENGINE / "build.ninja").exists() or suites and a.level == "release":
            engine(passed, clock, suites, native)
        elif suites:
            todo.append(f"C++ ({', '.join(suites[:8])}): no build here yet, run tools/volt/engine_tests.sh once, or let the CI do it")
        if a.level == "release":
            on = plan.emulator_print()
            if passed.holds("emulator", on):
                print("Already proved on the same code: trips on the emulator")
            elif os.access("/dev/kvm", os.W_OK) and shutil.which("adb") and not clock.failed():
                emulator(passed, clock, on)
            else:
                todo.append("trips on the emulator: none on this computer, or a step above failed. Labels e2e and bundle on the "
                            "pull request play them in the CI")
    finally:
        passed.save()

    for t in todo:
        print("  left  ", t)
    total, bad = time.time() - clock.start, clock.failed()
    print(f"{a.level}: {'FAILED, ' + ', '.join(s[0] for s in bad) if bad else 'passed'} in {total:.1f} s")
    with open(WORK / "timings.tsv", "a") as out:
        for name, seconds, ok, detail in [*clock.steps, ("total", total, not bad, "")]:
            out.write(f"{time.strftime('%Y-%m-%dT%H:%M:%S')}\t{a.level}\t{name}\t{seconds:.1f}\t{'pass' if ok else 'fail'}\t{detail}\n")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
