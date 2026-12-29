#!/usr/bin/env python3
"""Titles of the search result rows, in order, from a uiautomator dump on stdin (online.sh). One per line."""
import re
import sys
import xml.etree.ElementTree as ET


def titles(xml):
    xml = xml[xml.find("<?xml"):] if "<?xml" in xml else xml
    xml = xml[: xml.rfind(">") + 1]
    root = ET.fromstring(xml)
    return [n.get("text", "") for n in root.iter("node") if re.search(r":id/title$", n.get("resource-id", ""))
            and n.get("text")]


def errors(xml):
    """Texts that would tell the driver something went wrong: there must be none."""
    root = ET.fromstring(xml[xml.find("<?xml"):][: xml[xml.find("<?xml"):].rfind(">") + 1])
    words = re.compile(r"erreur|error|échec|failed|indisponible|unavailable|réessayer|retry", re.I)
    return [n.get("text") for n in root.iter("node") if n.get("text") and words.search(n.get("text"))]


if __name__ == "__main__":
    data = sys.stdin.read()
    out = errors(data) if sys.argv[1:] == ["errors"] else titles(data)
    # Nothing at all when there is no line: online.sh tests the file for emptiness.
    if out:
        print("\n".join(out))
