#!/usr/bin/env python3
"""Finds a text on the screen of the car, in the output of `uiautomator dump` read from stdin.

car_ui.py find <regex>   prints "x y", the centre of the first element with this text; exit code 1 without any
car_ui.py result <regex> the same, without the fields the driver types in
car_ui.py button <n>     the same for the nth button of the header, from 0: they have no text to be found by
car_ui.py nth <n> <regex> the same for the nth text, from 0
car_ui.py texts          prints every text on the screen, one per line
"""
import re
import sys
import xml.etree.ElementTree as ElementTree


def parse(dump):
    end = dump.rfind("</hierarchy>")
    return ElementTree.fromstring(dump[dump.find("<hierarchy") : end + len("</hierarchy>")]) if end >= 0 else None


def bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds", "[0,0][0,0]"))))


def elements(dump, typed=True):
    """(text, (x, y)) of everything written on the screen, in the order of the dump."""
    root = parse(dump)
    if root is None:
        return []
    found = []
    for node in root.iter("node"):
        if not typed and node.get("class", "").endswith("EditText"):
            continue
        x1, y1, x2, y2 = bounds(node)
        for text in (node.get("text"), node.get("content-desc")):
            if text and x2 > x1 and y2 > y1:
                found.append((text, ((x1 + x2) // 2, (y1 + y2) // 2)))
    return found


def find(dump, pattern, typed=True):
    return next((at for text, at in elements(dump, typed) if re.search(pattern, text)), None)


def nth(dump, pattern, n):
    places = [at for text, at in elements(dump) if re.search(pattern, text)]
    return places[n] if n < len(places) else None


def header_button(dump, n):
    """The header of the card is on the left; the other buttons of the host are on the right of the map."""
    root = parse(dump)
    if root is None:
        return None
    screen = max((bounds(node)[2] for node in root.iter("node")), default=0)
    buttons = []
    for node in root.iter("node"):
        x1, y1, x2, y2 = bounds(node)
        if node.get("clickable") == "true" and 0 < y2 - y1 < 100 and y1 < 110 and x2 < screen * 0.7:
            buttons.append(((x1 + x2) // 2, (y1 + y2) // 2))
    return sorted(buttons)[n] if n < len(buttons) else None


def main(args):
    dump = sys.stdin.read()
    if args[:1] == ["texts"]:
        print("\n".join(text for text, _ in elements(dump)))
        return 0
    looks = {
        "find": lambda pattern: find(dump, pattern),
        "result": lambda pattern: find(dump, pattern, typed=False),
        "button": lambda n: header_button(dump, int(n)),
        "nth": lambda n, pattern: nth(dump, pattern, int(n)),
    }
    if args[:1] and args[0] in looks and len(args) == (3 if args[0] == "nth" else 2):
        at = looks[args[0]](*args[1:])
        if at:
            print(*at)
        return 0 if at else 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
