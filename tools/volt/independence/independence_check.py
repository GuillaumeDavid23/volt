#!/usr/bin/env python3
"""Source checks for VoltNav's independence from Organic Maps servers (Alpha 6).

1. With VOLT_MAPS_BASE_URL, the default server list names no Organic Maps host (maps, terrain).
2. Routing and the energy model never read terrain files (.twm): turning contour lines off changes neither.
3. Map chunk downloads do not follow redirects in VoltNav builds (no silent fallback to another provider).

Run from the repository root: python3 tools/volt/independence/independence_check.py. Exit 1 on a failure.
The content of a built APK/AAB (embedded files, licences) is checked by the Play tooling, not here.
"""
import pathlib
import os
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[3]
FOREIGN = re.compile(r"organicmaps\.app|omaps\.app")
TERRAIN = re.compile(r'#include\s+"(terrain|map/isolines)|\bterrain::|\.twm\b|IsolinesManager')


def volt_branch(source, macro="VOLT_MAPS_BASE_URL"):
    """Lines compiled when `macro` is defined, for each `#ifdef macro ... #else/#endif` block."""
    out, inside = [], False
    for line in source.splitlines():
        s = line.strip()
        if s == "#ifdef " + macro:
            inside = True
        elif inside and (s.startswith("#else") or s.startswith("#endif")):
            inside = False
        elif inside:
            out.append(line)
    return out


def check_servers():
    src = (ROOT / "libs/platform/platform.cpp").read_text()
    lines = volt_branch(src)
    if not lines:
        return ["platform.cpp: no VOLT_MAPS_BASE_URL branch"]
    return ["platform.cpp (VoltNav branch): " + l.strip() for l in lines if FOREIGN.search(l)]


def check_terrain_isolation():
    errors = []
    roots = [ROOT / "libs/routing", ROOT / "android/libs/ev/src/main"]
    for root in roots:
        for f in root.rglob("*"):
            if f.suffix not in {".cpp", ".hpp", ".kt"} or "_tests" in f.parts:
                continue
            for n, line in enumerate(f.read_text(errors="replace").splitlines(), 1):
                if TERRAIN.search(line):
                    errors.append("%s:%d reads terrain: %s" % (f.relative_to(ROOT), n, line.strip()))
    return errors


def check_no_redirects():
    src = (ROOT / "libs/platform/http_request.cpp").read_text()
    m = re.search(r"#ifndef VOLT_MAPS_BASE_URL\s*\n(.*?)#endif", src, re.S)
    follows = [l for l in src.splitlines() if "SetFollowRedirects(true)" in l]
    if follows and not (m and "SetFollowRedirects(true)" in m.group(1)):
        return ["http_request.cpp: chunk downloads follow redirects in VoltNav builds"]
    return []


def check_no_terrain_grid():
    """The Organic Maps relief grid points at their terrain files: not shipped until we host our own."""
    asset = ROOT / "android/sdk/src/main/assets/twm_grid.json"
    return ["twm_grid.json is still packaged in the Android assets"] if os.path.lexists(asset) else []


def main():
    errors = check_servers() + check_terrain_isolation() + check_no_redirects() + check_no_terrain_grid()
    for e in errors:
        print("FAIL", e)
    print("independence: %s" % ("OK" if not errors else "%d problem(s)" % len(errors)))
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
