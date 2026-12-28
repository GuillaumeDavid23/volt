#!/usr/bin/env python3
"""Finds a text on the screen of the car, in the output of `uiautomator dump` read from stdin.

car_ui.py find <regex>   prints "x y", the centre of the first element with this text; exit code 1 without any
car_ui.py result <regex> the same, without the fields the driver types in
car_ui.py texts          prints every text on the screen, one per line
"""
import re
import sys
import xml.etree.ElementTree as ElementTree


def elements(dump, typed=True):
    """(text, (x, y)) of everything written on the screen, in the order of the dump."""
    end = dump.rfind("</hierarchy>")
    if end < 0:
        return []
    root = ElementTree.fromstring(dump[dump.find("<hierarchy") : end + len("</hierarchy>")])
    found = []
    for node in root.iter("node"):
        if not typed and node.get("class", "").endswith("EditText"):
            continue
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds", "[0,0][0,0]")))
        for text in (node.get("text"), node.get("content-desc")):
            if text and x2 > x1 and y2 > y1:
                found.append((text, ((x1 + x2) // 2, (y1 + y2) // 2)))
    return found


def find(dump, pattern, typed=True):
    return next((at for text, at in elements(dump, typed) if re.search(pattern, text)), None)


def main(args):
    dump = sys.stdin.read()
    if args[:1] == ["texts"]:
        print("\n".join(text for text, _ in elements(dump)))
        return 0
    if len(args) == 2 and args[0] in ("find", "result"):
        at = find(dump, args[1], typed=args[0] == "find")
        if at:
            print(*at)
        return 0 if at else 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
