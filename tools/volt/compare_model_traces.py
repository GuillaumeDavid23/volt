#!/usr/bin/env python3
"""Compares the model results printed by android/libs/ev-kmp-poc on the JVM (Android) and on a native target (iOS).

Usage: compare_model_traces.py <jvm output> <native test report or output>

Texts (feasibility, chosen stations) must be identical. Numbers may differ by 1e-9 relative: both platforms use the
same IEEE 754 doubles, only sin, exp or pow may round their last bit differently, and errors add up along a route.
"""
import html
import pathlib
import sys

TOLERANCE = 1e-9


def read(path):
    rows = {}
    for line in html.unescape(pathlib.Path(path).read_text(encoding="utf-8")).splitlines():
        if "TRACE|" in line:
            _, case, *values = line[line.index("TRACE|"):].strip().split("|")
            rows[case] = [float(v) for v in values]
    return rows


def main():
    jvm, native = read(sys.argv[1]), read(sys.argv[2])
    if not jvm or not native:
        sys.exit("No trace found")
    problems = [f"only on one platform: {case}" for case in sorted(jvm.keys() ^ native.keys())]
    worst = 0.0
    numbers = identical = 0
    for case in sorted(jvm.keys() & native.keys()):
        for a, b in zip(jvm[case], native[case], strict=True):
            gap = abs(a - b) / max(abs(a), abs(b), 1.0)
            numbers += 1
            identical += a == b
            worst = max(worst, gap)
            if not gap <= TOLERANCE:
                problems.append(f"{case}: {a} on the JVM, {b} native")
    print(f"{len(jvm)} cases, {numbers} numbers, {identical} identical to the last bit, largest gap {worst:.1e}")
    if problems:
        sys.exit("\n".join(problems[:40]))


if __name__ == "__main__":
    main()
