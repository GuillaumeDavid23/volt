#!/usr/bin/env python3
"""Says who proves each request of the 6.1 list that still waits for a trial: an automatic test, or a person.

  validations.py            counts, and what is wrong: a proof that no longer exists, a request sorted twice or not at all
  validations.py --table    the whole list in Markdown, one line per request
  validations.py --steps    the trials left for a person, each with the requests it answers for

An automatic proof never becomes « Validé sur téléphone » or « Validé en voiture » in the list.
"""
import sys
from collections import Counter, defaultdict
from pathlib import Path

import cahier

ROOT = Path(__file__).resolve().parents[2]
RULES = Path(__file__).with_name("validations.txt")
KINDS = ["automatique", "à écrire", "plus tard", "serveur", "téléphone", "voiture"]
PERSON = {"téléphone", "voiture"}
FOLDERS = ("android", "libs", "tools")
SKIP = {"build", ".gradle", ".cxx", "node_modules", "__pycache__"}


def rules(text):
    """{request: {who, step, proofs, note}} and the errors found while reading."""
    found, errors = {}, []
    for number, line in enumerate(text.splitlines(), 1):
        if line.startswith("#") or not line.strip():
            continue
        parts = [p.strip() for p in line.split("|")]
        if len(parts) not in (4, 5) or parts[1] not in KINDS:
            errors.append(f"line {number}: not a rule")
            continue
        ids, who, step, proofs, note = [*parts, ""][:5]
        if bool(step) != (who in PERSON):
            errors.append(f"line {number}: a step is for a trial by a person, and only for it")
        if who in ("automatique", "à écrire") and not proofs:
            errors.append(f"line {number}: no proof")
        for request in ids.split():
            if request in found:
                errors.append(f"{request}: sorted twice")
            found[request] = {
                "who": who, "step": step, "proofs": [p.strip() for p in proofs.split(",") if p.strip()], "note": note,
            }
    return found, errors


def test_names(root=ROOT):
    names, stack = set(), [root / f for f in FOLDERS]
    while stack:
        for path in stack.pop().iterdir():
            if path.is_dir() and not path.is_symlink():
                if path.name not in SKIP:
                    stack.append(path)
            elif path.suffix in (".kt", ".java", ".cpp", ".py"):
                names.add(path.stem)
    return names


def exists(proof, names, root=ROOT):
    if proof.startswith("flow:"):
        return (root / f"tools/volt-e2e/flows/{proof[5:]}.yaml").exists()
    if proof.startswith("scenario:"):
        return (root / f"tools/volt-e2e/scenarios/{proof[9:]}.sh").exists()
    return (root / proof).exists() if "/" in proof else proof in names


def check(found, names, root=ROOT):
    errors = []
    for request, rule in found.items():
        missing = [p for p in rule["proofs"] if not exists(p, names, root)]
        if rule["who"] == "à écrire":
            if not missing:
                errors.append(f"{request}: its scenario is written, now « automatique »")
            missing = [p for p in missing if not p.startswith("scenario:")]
        errors += [f"{request}: {p} does not exist" for p in missing]
    return errors


def main():
    found, errors = rules(RULES.read_text())
    items = {i["id"]: i for i in cahier.parse(cahier.LIST.read_text())[0]}
    waiting = [i for i in items.values() if i["next"].startswith("essai ")]
    errors += check(found, test_names()) + [f"{r}: not in the list" for r in found if r not in items]
    sorted_ones = [i for i in waiting if i["id"] in found]
    if "--table" in sys.argv[1:]:
        print(cahier.table(["N°", "Demande", "Suite du cahier", "Classement", "Étape", "Preuve automatique", "Note"], [
            (i["id"], i["text"], i["next"], r["who"], r["step"], ", ".join(r["proofs"]), r["note"])
            for i in sorted_ones for r in [found[i["id"]]]]))
    elif "--steps" in sys.argv[1:]:
        steps = defaultdict(list)
        for i in sorted_ones:
            if found[i["id"]]["step"]:
                steps[found[i["id"]]["step"]].append(i["id"])
        print("\n".join(f"{s}: {' '.join(steps[s])}" for s in sorted(steps)))
    else:
        for step in ("essai émulateur", "essai téléphone", "essai voiture"):
            who = Counter(found[i["id"]]["who"] for i in sorted_ones if i["next"] == step)
            print(f"{step}: " + ", ".join(f"{who[k]} {k}" for k in KINDS if who[k]))
        who = Counter(found[i["id"]]["who"] for i in sorted_ones)
        print(f"total {len(waiting)}: " + ", ".join(f"{who[k]} {k}" for k in KINDS))
        late = [i["id"] for i in waiting if i["id"] not in found]
        if late:
            print("not sorted yet: " + " ".join(late))
    if errors:
        print("\n".join(errors), file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
