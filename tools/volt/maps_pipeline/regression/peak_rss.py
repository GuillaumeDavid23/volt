#!/usr/bin/env python3
"""Runs a command and writes its wall time and peak resident memory (children's maxrss) to a file.

  peak_rss.py OUT.txt cmd args...   (stdout/stderr of the command are inherited; exit code is the command's)"""
import resource
import subprocess
import sys
import time

t0 = time.time()
rc = subprocess.call(sys.argv[2:])
ru = resource.getrusage(resource.RUSAGE_CHILDREN)
with open(sys.argv[1], "w") as f:
    f.write(f"wall_s {time.time() - t0:.1f}\npeak_rss_mb {ru.ru_maxrss / 1024:.0f}\nuser_s {ru.ru_utime:.1f}\n")
sys.exit(rc)
