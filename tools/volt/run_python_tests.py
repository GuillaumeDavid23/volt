#!/usr/bin/env python3
"""Runs every Python test of tools/volt and tools/volt-e2e, a few files at a time. Exit 1 if one fails or runs nothing."""

import os
import re
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import modules


def run(path):
    p = modules.ROOT / path
    r = subprocess.run([sys.executable, "-m", "unittest", p.stem], cwd=p.parent, capture_output=True, text=True,
                       env={**os.environ, "PYTHONDONTWRITEBYTECODE": "1"})
    count = re.search(r"^Ran (\d+) test", r.stderr, re.M)
    skipped = re.search(r"skipped=(\d+)", r.stderr)
    return path, r.returncode == 0 and count and int(count[1]) > 0, count and int(count[1]), skipped and skipped[1], r


def main():
    failed = False
    with ThreadPoolExecutor(os.cpu_count()) as pool:
        for path, ok, count, skipped, r in pool.map(run, modules.python_tests(modules.load().files)):
            print(f"{'ok  ' if ok else 'FAIL'} {path}: {count} tests" + (f", {skipped} skipped" if skipped else ""))
            if not ok:
                failed = True
                print(r.stdout + r.stderr)
    return failed


if __name__ == "__main__":
    os.chdir(Path(modules.ROOT))
    sys.exit(main())
