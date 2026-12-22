#!/usr/bin/env python3
"""Records what is needed to read a crash of a delivered build (Android Vitals, our own crash reports).

Usage: symbols_record.py <apk> <unstripped liborganicmaps.so> <commit> [mapping.txt]
Writes <apk>.symbols.json next to the APK: commit, ABIs, native GNU Build ID, SHA-256 of the
unstripped library and of the R8 mapping when the build is minified. Play matches native crashes by Build ID.
"""
import hashlib
import json
import struct
import sys
import zipfile


def build_id(path):
    """GNU Build ID of an ELF file (hex), from its PT_NOTE/section notes; None if absent."""
    data = open(path, "rb").read()
    if data[:4] != b"\x7fELF":
        raise ValueError("%s is not ELF" % path)
    i = 0
    while True:
        i = data.find(b"GNU\x00", i)
        if i < 0:
            return None
        namesz, descsz, ntype = struct.unpack_from("<III", data, i - 12)
        if namesz == 4 and ntype == 3 and 0 < descsz <= 64:
            return data[i + 4:i + 4 + descsz].hex()
        i += 4


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def apk_abis(apk):
    """ABIs of the native libraries inside the APK."""
    with zipfile.ZipFile(apk) as z:
        abis = sorted({n.split("/")[1] for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")})
    return abis


def main(apk, so, commit, mapping=None):
    record = {
        "apk": apk.rsplit("/", 1)[-1],
        "apk_sha256": sha256(apk),
        "commit": commit,
        "abis": apk_abis(apk),
        "native": {"file": so.rsplit("/", 1)[-1], "build_id": build_id(so), "sha256": sha256(so)},
        "r8_mapping": {"file": mapping.rsplit("/", 1)[-1], "sha256": sha256(mapping)} if mapping else None,
    }
    with open(apk + ".symbols.json", "w") as f:
        json.dump(record, f, indent=1)
    print(json.dumps(record))


if __name__ == "__main__":
    main(*sys.argv[1:5])
