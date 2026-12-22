#!/usr/bin/env python3
"""Fills the CSV of the Google Play Data safety form (docs/volt/GOOGLE_PLAY_DATA_SAFETY.md).

  play_data_safety.py googlePlaytest --template <export of the Play Console>.csv -o voltnav-google-play-data-safety.csv

Keeps the rows, order, columns, labels and line ends of the template and only writes the "Response value" column. An answer
the template has no row for, or a row this script does not know, stops it: nothing is invented and nothing is dropped.
Without --template it uses data_safety/template.csv, built from Google's 2021 sample and from the rows added since.
Prints what the Console will still ask for. Sends nothing. Python 3.9+.
"""

import argparse
import csv
import io
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent / "data_safety"
COLUMNS = 5
USAGE = "PSL_DATA_USAGE_RESPONSES"
# Asked only of apps for children, of apps reviewed by a laboratory, or of payment apps in India: left empty.
UNANSWERED = {"PSL_DATA_COLLECTION_COMPLIES_FAMILY_POLICY", "PSL_INDEPENDENTLY_VALIDATED", "PSL_UPI_BADGE_OPT_IN",
              "PSL_OUTSIDE_APP_ACCOUNT_TYPES", "PSL_OUTSIDE_APP_ACCOUNT_TYPE_SPECIFY"}


def cells(a):
    """{(question, response): value} for one version."""
    out = {("PSL_DATA_COLLECTION_COLLECTS_PERSONAL_DATA", ""): bool(a["types"]),
           ("PSL_DATA_COLLECTION_ENCRYPTED_IN_TRANSIT", ""): a["encrypted"],
           ("PSL_ACM_SPECIFY", ""): a["account"]["describe"],
           ("PSL_ACCOUNT_DELETION_URL", ""): a["account"]["deletion_url"],
           ("PSL_SUPPORT_DATA_DELETION_BY_USER", a["deletion"]["answer"]): True,
           ("PSL_DATA_DELETION_URL", ""): a["deletion"]["url"],
           ("PSL_HAS_OUTSIDE_APP_ACCOUNTS", ""): a["outside_accounts"]}
    out.update({("PSL_SUPPORTED_ACCOUNT_CREATION_METHODS", m): True for m in a["account"]["methods"]})
    for kind, t in a["types"].items():
        q = "%s:%s:" % (USAGE, kind)
        out["type", kind] = True
        out[q + "PSL_DATA_USAGE_EPHEMERAL", ""] = t.get("ephemeral", False)
        out[q + "DATA_USAGE_USER_CONTROL", "PSL_DATA_USAGE_USER_CONTROL_" + ("OPTIONAL" if t["optional"] else "REQUIRED")] = True
        for how, answer, purpose in (("collected", "ONLY_COLLECTED", "COLLECTION"), ("shared", "ONLY_SHARED", "SHARING")):
            if t.get(how):
                out[q + "PSL_DATA_USAGE_COLLECTION_AND_SHARING", "PSL_DATA_USAGE_" + answer] = True
                out.update({(q + "DATA_USAGE_%s_PURPOSE" % purpose, p): True for p in t[how]})
    return out


def known(question):
    return question in UNANSWERED or question.startswith(("PSL_DATA_TYPES_", USAGE + ":")) or question in {
        "PSL_DATA_COLLECTION_COLLECTS_PERSONAL_DATA", "PSL_DATA_COLLECTION_ENCRYPTED_IN_TRANSIT", "PSL_ACM_SPECIFY",
        "PSL_ACCOUNT_DELETION_URL", "PSL_SUPPORT_DATA_DELETION_BY_USER", "PSL_DATA_DELETION_URL",
        "PSL_HAS_OUTSIDE_APP_ACCOUNTS", "PSL_SUPPORTED_ACCOUNT_CREATION_METHODS"}


def fill(template, answers):
    """The template (text) with the answers. ValueError when the two do not match."""
    rows = list(csv.reader(io.StringIO(template, newline="")))
    if not rows or any(len(r) != COLUMNS for r in rows) or "Response value" not in rows[0][2]:
        raise ValueError("not a Data safety CSV: five columns expected")
    todo = cells(answers)
    strange = sorted({r[0] for r in rows[1:] if not known(r[0])})
    if strange:
        raise ValueError("questions this script does not know, answer them first: " + ", ".join(strange))
    for r in rows[1:]:
        value = todo.pop(("type", r[1]) if r[0].startswith("PSL_DATA_TYPES_") else (r[0], r[1]), "")
        r[2] = value if isinstance(value, str) else str(value).lower()
    if todo:
        raise ValueError("no such row in the template: " + ", ".join(sorted(":".join(k) for k in todo)))
    out = io.StringIO(newline="")
    csv.writer(out, lineterminator="\r\n" if "\r\n" in template else "\n").writerows(rows)
    return out.getvalue()


def missing(a):
    """What the Console will ask before the form can be sent."""
    out = []
    if a["account"]["methods"] != ["PSL_ACM_NONE"] and not a["account"]["deletion_url"]:
        out.append("PSL_ACCOUNT_DELETION_URL: the web page to ask for deletion must be online first")
    if a["deletion"]["answer"] == "DATA_DELETION_YES" and not a["deletion"]["url"]:
        out.append("PSL_DATA_DELETION_URL")
    return out


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    versions = json.loads((HERE / "answers.json").read_text(encoding="utf-8"))
    p.add_argument("version", choices=[k for k in versions if k != "comment"])
    p.add_argument("--template", type=Path, default=HERE / "template.csv")
    p.add_argument("-o", "--output", type=Path, required=True)
    a = p.parse_args()
    raw = a.template.read_bytes()
    bom = raw.startswith(b"\xef\xbb\xbf")
    try:
        text = fill(raw.decode("utf-8-sig"), versions[a.version])
    except ValueError as e:
        sys.exit("REFUSED: %s" % e)
    a.output.write_bytes(text.encode("utf-8-sig" if bom else "utf-8"))
    print("%s: %d rows" % (a.output, len(list(csv.reader(io.StringIO(text)))) - 1))
    for m in missing(versions[a.version]):
        print("STILL MISSING: " + m)


if __name__ == "__main__":
    main()
