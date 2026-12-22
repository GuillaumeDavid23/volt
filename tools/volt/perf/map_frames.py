#!/usr/bin/env python3
"""Times between the images of the map on a phone, from SurfaceFlinger's own statistics (adb needed, no root).

  python3 map_frames.py start            just before the scenario
  python3 map_frames.py stop [out.json]  just after: p50, p95, p99, pauses, memory, temperature
  python3 map_frames.py parse dump.txt   a saved "dumpsys SurfaceFlinger --timestats -dump"

`adb shell dumpsys gfxinfo` sees the Android views only, not the map. A map that stands still draws nothing: measure
while the car moves, or the pauses are not faults.
"""
import json
import re
import subprocess
import sys

PACKAGE = "fr.hexoria.volt"


def adb(*args):
    return subprocess.run(["adb", "shell", *args], check=True, capture_output=True, text=True).stdout


def percentile(histogram, share):
    total, seen = sum(histogram.values()), 0
    for ms in sorted(histogram):
        seen += histogram[ms]
        if seen >= share * total:
            return ms


def layers(dump):
    """Every layer of the app that has drawn at least a hundred images, the busiest first."""
    result = []
    for block in re.split(r"(?m)^\s*layerName = ", dump)[1:]:
        name = block.split("\n", 1)[0].strip()
        found = re.search(r"present2present histogram is as below:\s*\n([^\n]*)", block)
        if PACKAGE not in name or not found:
            continue
        histogram = {int(ms): int(n) for ms, n in re.findall(r"(\d+)ms=(\d+)", found[1]) if int(n)}
        images = sum(histogram.values())
        if images < 100:
            continue
        dropped = re.search(r"droppedFrames = (\d+)", block)
        result.append({
            "layer": name, "images": images,
            "p50_ms": percentile(histogram, .5), "p95_ms": percentile(histogram, .95),
            "p99_ms": percentile(histogram, .99),
            "over_34ms_percent": round(100 * sum(n for ms, n in histogram.items() if ms > 34) / images, 2),
            "pauses_over_100ms": sum(n for ms, n in histogram.items() if ms > 100),
            "dropped": int(dropped[1]) if dropped else None})
    return sorted(result, key=lambda layer: -layer["images"])


def device():
    battery = re.search(r"temperature: (\d+)", adb("dumpsys", "battery"))
    thermal = re.search(r"Thermal Status: (\d+)", adb("dumpsys", "thermalservice"))
    app = re.search(rf"package:({re.escape(PACKAGE)}\S*)", adb("pm", "list", "packages", PACKAGE))
    memory = re.search(r"TOTAL PSS:\s+(\d+)", adb("dumpsys", "meminfo", app[1])) if app else None
    return {"battery_celsius": int(battery[1]) / 10 if battery else None,
            "thermal_status": int(thermal[1]) if thermal else None,
            "memory_mb": int(memory[1]) // 1024 if memory else None}


def main(args):
    if args[:1] == ["start"]:
        adb("dumpsys", "SurfaceFlinger", "--timestats", "-clear", "-enable")
        print(json.dumps(device()))
    elif args[:1] == ["parse"]:
        print(json.dumps(layers(open(args[1]).read()), indent=2))
    elif args[:1] == ["stop"]:
        dump = adb("dumpsys", "SurfaceFlinger", "--timestats", "-dump")
        adb("dumpsys", "SurfaceFlinger", "--timestats", "-disable")
        result = {"layers": layers(dump), "device": device()}
        if not result["layers"]:
            print("No layer of the app has a hundred images. Raw dump kept in timestats.txt", file=sys.stderr)
            open("timestats.txt", "w").write(dump)
        text = json.dumps(result, indent=2)
        print(text)
        if len(args) > 1:
            open(args[1], "w").write(text)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
