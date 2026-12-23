#!/usr/bin/env python3
"""Checks what is really inside a delivery of VoltNav, Android or iOS, before it is given to anyone.

  release_content.py <file.aab | file.apk | file.ipa | VoltNav.app>

The same rules for the two systems, on the built package and not on the sources:
  1. Origin and licence: every binary file is in release_content.tsv, with its sha256 when it is a fixed file. This
     refuses the files that the Organic Maps team makes (World, WorldCoasts, packed_polygons) and those without licence.
  2. Network: no code names a map, terrain or settings server of the Organic Maps team.
  3. Credits: copyright.html is there, with OpenStreetMap, Organic Maps (Apache-2.0), the altitudes (IGN, Copernicus)
     and each file that asks for it.
  4. Catalogue: countries.json describes the bundled world maps (size and version: a difference offers an update at once),
     countries.json, packed_polygons.bin and the two world maps are there, each region of the list has its borders in
     packed_polygons.bin (else no route finds it), and twm_grid.json offers no
     Organic Maps terrain.
Links to the sites of OpenStreetMap and Organic Maps are credits and are kept. An address built at run time or a
framework calling home is not seen here: only a network capture shows it. Exit 1 on a refusal. Python 3.9+.
"""

import argparse
import fnmatch
import hashlib
import json
import re
import struct
import sys
import time
import zipfile
from pathlib import Path

LIST = Path(__file__).with_name("release_content.tsv")
# Not organicmaps.app itself (credit link). The address is their map server, asked when their settings server is down.
SERVERS = re.compile(rb"(?:meta|cdn[\w-]*)\.(?:organicmaps|omaps)\.(?:app|com)|162\.55\.100\.169")
BINARY = (".mwm", ".twm", ".bin", ".dat", ".pack", ".sqlite", ".db", ".spv", ".onnx", ".zip", ".gz", ".mwm.diff", ".ttf", ".otf",
          ".car", ".metallib", ".mlmodel", ".mlmodelc")
MACH_O = (b"\xcf\xfa\xed\xfe", b"\xca\xfe\xba\xbe")
IOS_ROOT = re.compile(r"^(?:Payload/)?[^/]+\.app/")
IOS_PART = re.compile(r"^(.*?\.(?:framework|appex|bundle))/")
CREDITS = (b"https://www.openstreetmap.org/", b"ODbL", b"Organic Maps", b"Apache License", b"BD ALTI",
           b"Copernicus WorldDEM-30")
WORLD = ("World", "WorldCoasts")
MAPS = ("countries.json", "packed_polygons.bin", "World.mwm", "WorldCoasts.mwm")


class Folder:
    """An .app directory, read like an archive."""

    def __init__(self, path):
        self.path = Path(path)

    def namelist(self):
        return sorted("%s/%s" % (self.path.name, f.relative_to(self.path).as_posix()) for f in self.path.rglob("*") if f.is_file())

    def read(self, name):
        return (self.path.parent / name).read_bytes()


def origins(text=None):
    """[(path pattern, sha256 or *, words of copyright.html or -)] of the binary files VoltNav may ship."""
    lines = (LIST.read_text(encoding="utf-8") if text is None else text).splitlines()
    rows = [line.split("\t") for line in lines if line and not line.startswith("#")]
    return [(r[0], r[1], r[4] if len(r) > 4 else "-") for r in rows]


def data(names):
    """{path in the package's data: name in the archive}; empty when the package is of no known kind."""
    for root in ("base/assets/", "assets/"):
        found = {n[len(root):]: n for n in names if n.startswith(root)}
        if found:
            return found
    return {IOS_ROOT.sub("", n): n for n in names if IOS_ROOT.match(n)}


def code(name, content):
    return name.endswith((".dex", ".so")) or content[:4] in MACH_O


def map_version(mwm):
    """YYMMDD written inside a map, as MwmVersion::GetVersion reads it; None for what is not a map."""
    def number(at):
        value = shift = 0
        while True:
            value |= (mwm[at] & 127) << shift
            at, shift = at + 1, shift + 7
            if mwm[at - 1] < 128:
                return value, at

    try:
        count, at = number(struct.unpack_from("<Q", mwm)[0])
        for _ in range(count):
            size, at = number(at)
            tag, at = mwm[at:at + size], at + size
            offset, at = number(at)
            _, at = number(at)
            if tag == b"version" and mwm[offset:offset + 4] == b"MWM\0":
                _, seconds = number(offset + 4)  # the format comes first
                return int(time.strftime("%y%m%d", time.gmtime(number(seconds)[0])))
    except (IndexError, struct.error):
        pass
    return None


def varuint(buffer):
    def number(at):
        value = shift = 0
        while True:
            value |= (buffer[at] & 127) << shift
            at, shift = at + 1, shift + 7
            if buffer[at - 1] < 128:
                return value, at
    return number


def sections(container):
    """{tag: (offset, size)} of a FilesContainer: a map or the packed borders."""
    found, number = {}, varuint(container)
    count, at = number(struct.unpack_from("<Q", container)[0])
    for _ in range(count):
        size, at = number(at)
        tag, at = container[at:at + size], at + size
        offset, at = number(at)
        length, at = number(at)
        found[tag.decode()] = (offset, length)
    return found


def borders(packed):
    """Region ids of packed_polygons.bin in order, as CountryInfoReader reads its "info" section."""
    parts, number = sections(packed), varuint(packed)
    at = parts["info"][0]
    count, at = number(at)
    ids = []
    for i in range(count):
        size, at = number(at)
        ids.append(packed[at:at + size].decode())
        at = number(number(at + size)[1])[1]  # the two corners of the rectangle
        if str(i) not in parts:
            ids[-1] += " (no polygon)"
    return ids


def leaves(node):
    if "g" not in node:
        return [node["id"]]
    return [leaf for child in node["g"] for leaf in leaves(child)]


def catalogue(package, files, require_maps=True):
    """What the lists of maps and of terrain promise that this package does not hold."""
    wrong = []
    if "twm_grid.json" in files and json.loads(package.read(files["twm_grid.json"])).get("blocks"):
        wrong.append("twm_grid.json offers the terrain of Organic Maps")
    # Without them the app has no list of regions or no borders: nothing is found under a point, no route is built.
    if require_maps:
        wrong += ["no %s: the maps cannot work" % n for n in MAPS if n not in files]
    if "countries.json" in files:
        listed = json.loads(package.read(files["countries.json"]))
        top = {c["id"]: c.get("s") for c in listed["g"]}
        for world in WORLD:
            content = package.read(files[world + ".mwm"]) if world + ".mwm" in files else None
            if content is None:
                continue
            if top.get(world) != len(content):
                wrong.append("countries.json describes another %s.mwm" % world)
            version = map_version(content)
            if version not in (None, listed["v"]):
                wrong.append("%s.mwm is of %d, countries.json of %d: the app would offer an update at once" % (world, version, listed["v"]))
        # A region without borders is downloadable but never found under a point: no route starts or ends there.
        if "packed_polygons.bin" in files:
            try:
                drawn = borders(package.read(files["packed_polygons.bin"]))
            except (KeyError, IndexError, struct.error, UnicodeDecodeError):
                drawn = None
                wrong.append("packed_polygons.bin cannot be read")
            if drawn is not None:
                regions = set(leaves(listed)) - set(WORLD)
                broken = sorted(d for d in drawn if d.endswith("(no polygon)"))
                if broken:
                    wrong.append("packed_polygons.bin has regions without polygon: %s" % ", ".join(broken[:5]))
                if set(drawn) - set(broken) != regions:
                    missing, extra = sorted(regions - set(drawn)), sorted(set(drawn) - regions)
                    wrong.append("countries.json and packed_polygons.bin differ: %d without borders (%s), %d borders without map (%s)"
                                 % (len(missing), ", ".join(missing[:5]), len(extra), ", ".join(extra[:5])))
    return wrong


def problems(package, allowed=None, require_maps=True):
    """What must not leave in an open package: a zipfile.ZipFile or a Folder. require_maps=False only in tests of other rules."""
    allowed, names = origins() if allowed is None else allowed, package.namelist()
    files, wrong, credits = data(names), [], set()
    if not files:
        return ["neither an Android nor an iOS package"]
    binaries, parts = {}, set()
    for path, name in files.items():
        if path.endswith(BINARY):
            binaries[path] = name
        part = IOS_PART.match(path)
        if part and IOS_ROOT.match(name):
            parts.add(part.group(1))
        elif IOS_ROOT.match(name) and path.endswith(".dylib"):
            parts.add(path)
    for path in sorted(set(binaries) | parts):
        rows = [r for r in allowed if fnmatch.fnmatchcase(path, r[0])]
        sums = [r[1] for r in rows]
        if not rows:
            wrong.append("%s: origin and licence not in %s" % (path, LIST.name))
        elif "*" not in sums and hashlib.sha256(package.read(binaries[path])).hexdigest() not in sums:
            wrong.append("%s: not the file recorded in %s" % (path, LIST.name))
        credits.update(r[2] for r in rows if r[2] != "-")
    wrong += catalogue(package, files, require_maps)
    for name in names:
        if name.startswith("BUNDLE-METADATA/"):
            continue  # symbols for Google, not in the phone
        content = package.read(name) if name.endswith((".dex", ".so")) or IOS_ROOT.match(name) else b""
        if code(name, content):
            wrong += ["%s calls %s" % (name, h.decode()) for h in sorted(set(SERVERS.findall(content)))]
    page = package.read(files["copyright.html"]) if "copyright.html" in files else None
    if page is None:
        return wrong + ["no copyright.html: the licences must be shown"]
    return wrong + ["copyright.html does not mention %s" % w.decode()
                    for w in [*CREDITS, *sorted(c.encode() for c in credits)] if w not in page]


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("package", type=Path)
    path = p.parse_args().package
    if path.is_dir():
        wrong = problems(Folder(path))
    else:
        with zipfile.ZipFile(path) as z:
            wrong = problems(z)
        print(json.dumps({"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}))
    for w in wrong:
        print("REFUSED: " + w, file=sys.stderr)
    print("content: %s" % ("%d refusal(s)" % len(wrong) if wrong else "OK"))
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
