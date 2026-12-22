#!/usr/bin/env python3
"""Checks the data files really packed in an APK, not the sources: the Android Gradle plugin rewrites some of them.

It gunzips `.gz` assets and drops the extension, so `volt/places-index-FR.sqlite.gz` of the sources is
`assets/volt/places-index-FR.sqlite` in the APK: the app opened the `.gz` name and never installed the national
index (emulator campaign of 22/12/2026). Three checks:

  1. Every file under android/app/src/main/assets/volt is in the APK, under its name or without `.gz`, with the same
     bytes (gunzipped when the extension was dropped).
  2. Every file the app opens (tools/volt/apk_assets.tsv: APK path, then what it must be) is in the APK under that
     exact name and is what it says: sqlite (SQLite header), json (parses), gzip, text or any (not empty).
  3. A new asset in the sources that the list does not name is reported, so the list follows the app.
  4. In the app code, a "volt/…" asset name with `.gz` must go through PackedAsset (plain name first): opened
     directly, it fails in the APK whatever the list says. This is the check the 22/12 bug needed.

Usage: apk_assets_check.py <apk> [--repo <root>]   exit 0 when everything passes, 1 otherwise.
"""
import argparse
import gzip
import json
import os
import sys
import zipfile

SQLITE_HEADER = b"SQLite format 3\0"
GZIP_MAGIC = b"\x1f\x8b"


def expected_list(path):
    """[(apk path, kind)] from the TSV, '#' comments allowed."""
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.split("#", 1)[0].strip()
            if line:
                name, kind = line.split("\t")[:2]
                rows.append((name.strip(), kind.strip()))
    return rows


def is_kind(data, kind):
    if not data:
        return False
    if kind == "sqlite":
        return data.startswith(SQLITE_HEADER)
    if kind == "gzip":
        return data.startswith(GZIP_MAGIC)
    if kind == "json":
        try:
            json.loads(data.decode("utf-8"))
            return True
        except (UnicodeDecodeError, ValueError):
            return False
    if kind == "text":
        try:
            data.decode("utf-8")
            return True
        except UnicodeDecodeError:
            return False
    return kind == "any"


def check(apk_names, read, sources, expected):
    """Problems found. apk_names: entries of the APK; read(name) -> bytes; sources: {rel path under assets/: bytes}."""
    problems = []
    listed = {name for name, _ in expected}
    for rel, data in sorted(sources.items()):
        exact = "assets/" + rel
        plain = exact[:-3] if rel.endswith(".gz") else None
        if exact in apk_names:
            if read(exact) != data:
                problems.append("%s : contenu différent des sources" % exact)
            shipped = exact
        elif plain and plain in apk_names:
            if read(plain) != gzip.decompress(data):
                problems.append("%s : ne correspond pas à %s décompressé" % (plain, rel))
            shipped = plain
        else:
            problems.append("%s absent de l'APK (ni %s)" % (exact, plain or "autre nom"))
            continue
        if shipped not in listed and not rel.endswith(("LICENSES.txt", "README.md")):
            problems.append("%s n'est pas dans apk_assets.tsv : ajouter le nom que l'app ouvre" % shipped)
    for name, kind in expected:
        if name not in apk_names:
            problems.append("%s : l'app l'ouvre mais l'APK ne l'a pas" % name)
        elif not is_kind(read(name), kind):
            problems.append("%s : n'est pas un fichier %s valide" % (name, kind))
    return problems


def code_problems(code_files, sources):
    """{path: text} of the app code -> literal asset names ending in .gz that are opened without PackedAsset."""
    problems = []
    gz_assets = {rel for rel in sources if rel.endswith(".gz")}
    for path, text in sorted(code_files.items()):
        for rel in sorted(gz_assets):
            if '"%s"' % rel in text and "PackedAsset." not in text:
                problems.append("%s : ouvre %s sans PackedAsset, absent de l'APK sous ce nom" % (path, rel))
    return problems


def read_code(root):
    base = os.path.join(root, "android", "app", "src", "main", "java")
    res = {}
    for d, _, files in os.walk(base):
        for f in files:
            if f.endswith((".kt", ".java")):
                with open(os.path.join(d, f), encoding="utf-8") as fh:
                    res[os.path.relpath(os.path.join(d, f), root)] = fh.read()
    return res


def read_sources(root):
    base = os.path.join(root, "android", "app", "src", "main", "assets")
    res = {}
    for d, _, files in os.walk(os.path.join(base, "volt")):
        for f in files:
            p = os.path.join(d, f)
            with open(p, "rb") as fh:
                res[os.path.relpath(p, base).replace(os.sep, "/")] = fh.read()
    return res


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--repo", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
    args = ap.parse_args(argv)
    expected = expected_list(os.path.join(args.repo, "tools", "volt", "apk_assets.tsv"))
    with zipfile.ZipFile(args.apk) as z:
        names = set(z.namelist())
        sources = read_sources(args.repo)
        problems = check(names, z.read, sources, expected) + code_problems(read_code(args.repo), sources)
        if "assets/countries.json" in names:
            print("catalogue des cartes embarqué : v%s" % json.loads(z.read("assets/countries.json")).get("v"))
    for p in problems:
        print("ÉCHEC " + p)
    print("%d fichiers attendus, %d problème(s)" % (len(expected), len(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
