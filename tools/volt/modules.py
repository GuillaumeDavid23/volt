#!/usr/bin/env python3
"""Which parts of VoltNav a change can break, and which tests prove that it did not.

modules.json gives each file to one module (the most precise path wins). Links between modules are read from the code
(Kotlin and Java names, C++ includes); "consumers" adds the few links that code cannot show (JNI, server, data files).

  modules.py impact [FILE ... | --since COMMIT] [--text]   modules changed, modules that use them, tests to run (JSON)
  modules.py ci [FILE ...]        same question for the CI: GitHub outputs (C++ suites, server tests). No file: everything
  modules.py check                every file has a module, every path exists, every link between modules is declared
  modules.py links --write        declares the links found in the code (to review in the diff)

Paths: "ev:" and "app:" are the VoltNav packages of libs/ev and of the app, in every source set (code and tests).
Method: docs/volt/METHODE.md. Python 3.9+, standard library, a few seconds.
"""

import argparse
import json
import re
import subprocess
import sys
from collections import defaultdict
from functools import lru_cache
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[2]
MAP = ROOT / "tools/volt/modules.json"
SHORT = {
    "ev:": "android/libs/ev/src/*/java/fr/hexoria/volt/ev/",
    "app:": "android/app/src/*/java/fr/hexoria/volt/app/",
}
DOC = re.compile(r"^docs/|\.md$|^LICENSE|^NOTICE|^CONTRIBUTORS|^\.(agents|claude|gemini)/")
NATIVE = re.compile(r"(libs|3party|cmake|data|generator|tools/kothic|CMake)")
TYPE = re.compile(r"^(?:[\w@(][\w@()\".,= ]*\s)?(?:class|interface|object|enum|@interface|record|typealias)\s+([A-Z]\w*)", re.M)
FUNCTION = re.compile(r"^(?:[a-z]+ )*(?:fun|val|var|const val)\s+(?:<[^>]*>\s*)?(?:[\w.<>?*, ]+\.)?(\w+)", re.M)
IMPORT = re.compile(r"^import\s+(?:static\s+)?([\w.]+?)(\.\*)?(?:\s+as\s+\w+)?;?\s*$", re.M)
COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
RESOURCE = re.compile(r"\bR\.([a-z]+)\.(\w+)|@(?:\+)?([a-z]+)/(\w+)")
INCLUDE = re.compile(r'^\s*#\s*include\s+"([^"]+)"', re.M)
# Not pass/fail unit tests: need the network, whole maps, a screen, or are benchmarks (same list as the upstream CI).
NOT_IN_CI = {
    "drape_tests", "drape_frontend_tests", "shaders_tests", "generator_integration_tests", "map_integration_tests",
    "routing_integration_tests", "routing_quality_tests", "routing_consistency_tests", "search_integration_tests",
    "search_quality_tests", "storage_integration_tests",
}


def git(*args):
    return subprocess.run(["git", "-C", str(ROOT), *args], check=True, capture_output=True, text=True).stdout


def regex(path):
    for short, full in SHORT.items():
        if path.startswith(short):
            path = full + path[len(short):]
    out = "".join({"**": ".*", "*": "[^/]*"}.get(p, re.escape(p)) for p in re.split(r"(\*\*|\*)", path))
    return re.compile(out + r"\Z")


def is_test(path):
    parts = PurePosixPath(path).parts
    name = parts[-1]
    return (
        any(p in ("test", "testDebug", "androidTest", "tests") or p.endswith(("_tests", "_tests_support")) for p in parts[:-1])
        or bool(re.search(r"_test\.py$|^test_.*\.(py|sh)$", name))
        or path.startswith("tools/volt-e2e/flows/")
    )


class Modules:
    def __init__(self, data, files):
        self.data = data
        self.ids = [m["id"] for m in data["modules"]]
        self.by_id = {m["id"]: m for m in data["modules"]}
        self.rules = sorted(
            ((len(p.replace("*", "")) + len(SHORT.get(p.split(":")[0] + ":", "")), p, regex(p), m["id"])
             for m in data["modules"] for p in m["paths"]),
            key=lambda r: -r[0],
        )
        self.files = [f for f in files if not DOC.search(f)]

    @lru_cache(maxsize=None)
    def of(self, path):
        if DOC.search(path):
            return None
        return next((module for _, _, rule, module in self.rules if rule.match(path)), None)


def read(path):
    try:
        return (ROOT / path).read_text(errors="replace")
    except (FileNotFoundError, IsADirectoryError):
        return ""


def drawn_by(files, sources, used_by):
    """Layouts, drawings and other resource files: the code that opens them, directly or through another resource."""
    named = defaultdict(set)  # (layout, volt_home) -> its files, one per screen size, theme or language
    for f in files:
        kind = re.match(r"android/.*/res/([a-z]+)(?:-[^/]*)?/(\w+)\.\w+$", f)
        if kind and kind[1] != "values":
            named[kind[1], kind[2]].add(f)
    binding = {"".join(w.title() for w in name.split("_")) + "Binding": key for key in named for kind, name in [key]
               if kind == "layout"}
    inside = defaultdict(set)
    for f, text in [(f, read(f)) for fs in named.values() for f in fs if f.endswith(".xml")]:
        for _, _, kind, name in RESOURCE.findall(text):
            inside[kind, name].add(f)
    opened = defaultdict(set)
    for f, (_, text) in sources.items():
        for kind, name, _, _ in RESOURCE.findall(text):
            opened[kind, name].add(f)
        for word in set(re.findall(r"\b[A-Z]\w+Binding\b", text)) & binding.keys():
            opened[binding[word]].add(f)
    key_of = {f: key for key, fs in named.items() for f in fs}
    for key, fs in named.items():
        seen, todo, code = {key}, [key], set()
        while todo:
            one = todo.pop()
            code |= opened.get(one, set())
            above = {key_of[f] for f in inside.get(one, ())} - seen
            seen |= above
            todo += above
        for f in fs:
            used_by[f] |= code


def users(files):
    """{file: files that name something it declares}, for Kotlin and Java, their resources, then for C++ includes."""
    used_by = defaultdict(set)
    names, packages, sources = {}, defaultdict(dict), {}
    for f in files:
        if f.startswith("android/") and f.endswith((".kt", ".java")):
            text = COMMENT.sub(" ", read(f))
            package = re.search(r"^package\s+([\w.]+)", text, re.M)
            if not package:
                continue
            package = package[1]
            sources[f] = (package, text)
            declared = set(TYPE.findall(text)) if f.endswith(".kt") else {PurePosixPath(f).stem}
            if f.endswith(".kt"):
                declared |= {n for line in text.splitlines() if line[:1].strip() for n in FUNCTION.findall(line)}
            for n in declared:
                names[f"{package}.{n}"] = f
                packages[package][n] = f
    for f, (package, text) in sources.items():
        words = set(re.findall(r"\w+", re.sub(r"^(import|package).*$", "", text, flags=re.M)))
        found = {packages[package][n] for n in words & packages[package].keys()}
        for name, star in IMPORT.findall(text):
            if star:
                found |= {packages[name][n] for n in words & packages.get(name, {}).keys()}
            while name and name not in names:
                name = name.rpartition(".")[0]
            if name:
                found.add(names[name])
        for g in found - {f}:
            used_by[g].add(f)
    drawn_by(files, sources, used_by)

    cpp = {f for f in files if f.endswith((".hpp", ".cpp", ".h", ".mm", ".inl", ".cc"))}
    for f in cpp:
        if f.startswith("3party/"):
            continue
        for inc in INCLUDE.findall(read(f)):
            for g in (f"libs/{inc}", inc, str(PurePosixPath(f).parent / inc), f"android/sdk/src/main/cpp/{inc}"):
                if g in cpp:
                    used_by[g].add(f)
                    body = str(PurePosixPath(g).with_suffix(".cpp"))
                    if body in cpp and body != f:
                        used_by[body].add(f)
                    break
    return used_by


def cpp_suites(files, used_by, changed):
    """C++ unit test programs that link a changed library: ["*"] when the change can reach them all."""
    suites = {}
    for f in files:
        if f.endswith("_tests/CMakeLists.txt") and "omim_add_test" in read(f):
            name = PurePosixPath(f).parent.name
            if name not in NOT_IN_CI:
                suites[name] = str(PurePosixPath(f).parent)
    if changed is None:
        return sorted(suites)
    if any(f in ("tools/volt/engine_tests.sh", ".github/workflows/volt-android.yaml", ".gitmodules") for f in changed):
        return sorted(suites)
    native = [f for f in changed if NATIVE.match(f)]
    if not native:
        return []
    lib = lambda f: PurePosixPath(f).parts[1] if f.startswith("libs/") else PurePosixPath(f).parts[0]
    wide = [f for f in native if f.startswith("libs/testing/") or
            not f.startswith(("libs/", "generator/", "data/strings/", "data/styles/"))]
    if wide:
        return sorted(suites)
    uses = defaultdict(set)
    for g, fs in used_by.items():
        for f in fs:
            if g.startswith(("libs/", "generator/")) and f.startswith(("libs/", "generator/")) and not is_test(f):
                uses[lib(f)].add(lib(g))
    uses["testing"].clear()  # the test runner itself
    # A test program reaches the libraries of its folder and of its own includes, then theirs.
    reach = {}
    for name, folder in suites.items():
        todo = {lib(folder + "/x")} | {lib(g) for g, fs in used_by.items() if g.startswith(("libs/", "generator/"))
                                       and any(f.startswith(folder + "/") for f in fs)}
        seen = set()
        while todo:
            one = todo.pop()
            seen.add(one)
            todo |= uses[one] - seen
        reach[name] = seen
    hit = set()
    for f in native:
        if f.startswith("data/"):
            hit |= {s for s in suites if {"indexer", "platform"} & reach[s]} if "styles" in f else set()
        elif is_test(f):
            hit |= {s for s, folder in suites.items() if f.startswith(folder + "/")} or \
                   {s for s in suites if lib(f) in reach[s]}
        else:
            hit |= {s for s in suites if lib(f) in reach[s]}
    return sorted(hit)


def python_tests(files):
    return sorted(f for f in files if re.match(r"tools/volt(-e2e)?/", f) and
                  re.search(r"_test\.py$|/test_[^/]*\.py$", f) and "def test_" in read(f))


def command(path):
    """How a test file is run: (suite, name)."""
    p = PurePosixPath(path)
    if path.startswith("android/"):
        project = {"android/app": ":app", "android/sdk": ":sdk"}.get("/".join(p.parts[:2])) or ":" + ":".join(p.parts[1:3])
        return ("emulator" if "androidTest" in p.parts else f"jvm {project}", p.stem) if p.suffix in (".kt", ".java") else None
    if path.startswith("tools/volt-e2e/flows/"):
        return ("emulator", p.name)
    if p.suffix == ".py":
        return ("python", path)
    if p.suffix in (".cpp", ".mm"):
        suite = next((x for x in p.parts if x.endswith("_tests")), None)
        return ("c++", suite) if suite else None
    if path.startswith("website/"):
        return ("site", p.name)
    return None


def impact(modules, changed, used_by):
    changed = [f for f in changed if not DOC.search(f)]
    direct = {modules.of(f) for f in changed} - {None}
    near = set()
    for f in changed:
        near |= used_by.get(f, set())
    hidden = {c for f in changed if not f.endswith((".kt", ".java")) and not is_test(f)
              for c in modules.by_id.get(modules.of(f), {}).get("consumers", [])}
    dependents = ({modules.of(f) for f in near if not is_test(f)} | hidden) - direct - {None}
    # A changed resource, script or C++ file has no Kotlin user: its module's own tests answer for it.
    tests = {f for f in modules.files if is_test(f) and modules.of(f) in direct}
    code = {f for f in near if not is_test(f)}
    tests |= {f for f in near if is_test(f)} | {t for f in code for t in used_by.get(f, ()) if is_test(t)}
    tests |= {f for f in modules.files if is_test(f) and modules.of(f) in hidden}
    runs = defaultdict(set)
    for f in tests:
        c = command(f)
        if c:
            runs[c[0]].add(c[1])
    suites = cpp_suites(modules.files, used_by, changed)
    if suites:
        runs["c++"] = set(suites)
    else:
        runs.pop("c++", None)
    return {
        "files": len(changed),
        "changed": sorted(direct),
        "dependents": sorted(dependents),
        "tests": {k: sorted(v) for k, v in sorted(runs.items())},
        "by_hand": {m: modules.by_id[m]["by_hand"] for m in sorted(direct) if modules.by_id[m].get("by_hand")},
    }


def links(modules, used_by):
    """{module: {module it uses: an example}} in the code of the app and of libs/ev, tests aside."""
    found = defaultdict(dict)
    for g, fs in used_by.items():
        if "/res/" in g:
            continue
        for f in fs:
            a, b = modules.of(f), modules.of(g)
            volt = all("/fr/hexoria/volt/" in x or PurePosixPath(x).name.startswith(("Volt", "volt_")) for x in (f, g))
            if volt and a and b and a != b and not is_test(f) and not is_test(g):
                example = f"{PurePosixPath(f).name} -> {PurePosixPath(g).name}"
                found[a][b] = min(found[a].get(b, example), example)
    return found


def as_text(r):
    lines = [f"{r['files']} files", "Changed: " + (", ".join(r["changed"]) or "none"),
             "Use them: " + (", ".join(r["dependents"]) or "none")]
    for suite, names in r["tests"].items():
        lines.append(f"{suite} ({len(names)}): " + ", ".join(names))
    lines += [f"By hand, {m}: {t}" for m, t in r["by_hand"].items()]
    return "\n".join(lines)


def check(modules, used_by):
    errors, notes = [], []
    for f in modules.files:
        if modules.of(f) is None and f.startswith(("android/", "libs/", "tools/volt", "website/", "iphone/")):
            errors.append(f"{f}: no module (tools/volt/modules.json)")
    matched = defaultdict(int)
    for _, p, rule, _ in modules.rules:
        matched[p] += any(rule.match(f) for f in modules.files)
    errors += [f"{p}: matches no file any more" for p, n in matched.items() if not n]
    for m in modules.data["modules"]:
        errors += [f"{m['id']}: unknown module {c}" for c in [*m.get("consumers", []), *m.get("uses", [])]
                   if c not in modules.by_id]
    found = links(modules, used_by)
    for a in modules.ids:
        declared = set(modules.by_id[a].get("uses", []))
        for b in sorted(found[a].keys() - declared):
            notes.append(f"new link {a} -> {b} ({found[a][b]}): avoid it, or declare it with modules.py links --write")
        for b in sorted(declared - found[a].keys()):
            notes.append(f"link {a} -> {b} is gone: modules.py links --write")
    return errors, notes


def load():
    return Modules(json.loads(MAP.read_text()), git("ls-files", "-z").split("\0")[:-1])


def save(data):
    MAP.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="do", required=True)
    one = sub.add_parser("impact")
    one.add_argument("files", nargs="*")
    one.add_argument("--since")
    one.add_argument("--text", action="store_true")
    sub.add_parser("ci").add_argument("files", nargs="*")
    sub.add_parser("check").add_argument("--strict", action="store_true", help="an undeclared link is an error")
    sub.add_parser("links").add_argument("--write", action="store_true")
    a = p.parse_args()
    modules = load()
    used_by = users(modules.files)
    if a.do == "impact":
        files = a.files or git("diff", "--name-only", f"{a.since or 'origin/main'}...HEAD").split()
        r = impact(modules, files, used_by)
        print(as_text(r) if a.text else json.dumps(r, ensure_ascii=False, indent=1))
    elif a.do == "ci":
        r = impact(modules, a.files, used_by) if a.files else None
        suites = cpp_suites(modules.files, used_by, a.files or None)
        print("cpp=" + " ".join(suites))
        touched = set(r["changed"]) | set(r["dependents"]) if r else set(modules.ids)
        print("modules=" + " ".join(sorted(touched)))
        if r:
            print(as_text(r), file=sys.stderr)
    elif a.do == "links":
        found = links(modules, used_by)
        for m in modules.data["modules"]:
            m["uses"] = sorted(found[m["id"]])
            if not m["uses"]:
                del m["uses"]
        save(modules.data) if a.write else print(json.dumps({k: sorted(v) for k, v in found.items()}, indent=1))
    else:
        errors, notes = check(modules, used_by)
        for n in notes:
            print(f"::{'error' if a.strict else 'warning'} title=Modules::{n}")
        for e in errors:
            print(f"::error title=Modules::{e}")
        print(f"{len(modules.files)} files in {len(modules.ids)} modules, {len(errors)} errors, {len(notes)} notes")
        return 1 if errors or (a.strict and notes) else 0
    return 0


if __name__ == "__main__":
    sys.exit(main())
