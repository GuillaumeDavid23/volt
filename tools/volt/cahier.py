#!/usr/bin/env python3
"""Checks the state of every request of the 6.1 list and rewrites the tables counted from it.

  cahier.py           rewrite the tables between the « cahier: » marks
  cahier.py --check   only say whether something is wrong or out of date
  cahier.py --review COMMIT
                      the requests already seen working that the changes since COMMIT may have touched

The modules of a request (« Modules : energy, charge. ») are those of tools/volt/modules.json.
"""

import json
import re
import sys
from collections import Counter
from pathlib import Path

DOCS = Path(__file__).resolve().parents[2] / "docs/volt"
LIST = DOCS / "CAHIER_DES_CHARGES_6.1.md"
BOARD = DOCS / "CONVERGENCE_6.1.md"
MODULES = Path(__file__).with_name("modules.json")

STATES = [
    "Non commencé", "En développement", "Codé mais non intégré", "Intégré", "Compilé", "Testé automatiquement",
    "Validé sur émulateur", "Validé sur téléphone", "Validé en voiture", "Bloqué", "Reporté", "En service",
    "Document livré",
]
NEXT = [
    "développement", "essai émulateur", "essai téléphone", "essai voiture", "geste ou décision de Guillaume",
    "dépendance externe", "après la 6.1", "rien",
]
# The merged states that still are not a proof, then what has been seen working.
SEEN = {"Validé sur émulateur", "Validé sur téléphone", "Validé en voiture", "En service"}
WORKSITES = [
    ("Navigation et itinéraires", (1, 2, 3, 18, 19, 20)),
    ("Énergie et véhicules", (4, 5, 9, 10, 11)),
    ("OBD2", (6,)),
    ("Recherche et lieux", (12, 13)),
    ("Recharge", (7, 8)),
    ("Design, carte et écrans", (15, 16, 17, 23)),
    ("Android Auto et voix", (21, 22)),
    ("Testeurs et données", (25, 26, 27, 28)),
    ("Google Play", (31,)),
    ("Serveurs, cartes et site", (14, 29, 30)),
    ("Tests et qualité", (32,)),
    ("iPhone et idées pour plus tard", (24, 33)),
]
ITEM = re.compile(r"^- \[([ x])\] \*\*(\d+)\.(\d+)\*\* (.+)\n  - (.+)$", re.M)


def parse(text):
    items, errors = [], []
    for m in ITEM.finditer(text):
        name, body = f"{m[2]}.{m[3]}", m[5]
        state = re.search(r"État : \*\*(.+?)\*\*", body)
        step = re.search(r"Suite : (.+?)\.(?: Nature| Modules|$)", body)
        kind = re.search(r"Nature : (.+?)\.(?: Modules|$)", body)
        modules = re.search(r"Modules : ([a-z, ]+)\.$", body)
        why = re.search(r"(?:Justification|Reste) : (.+?) Suite :", body)
        if not state or state[1] not in STATES:
            errors.append(f"{name}: unknown state")
        elif not step or step[1] not in NEXT:
            errors.append(f"{name}: unknown next step")
        elif not modules:
            errors.append(f"{name}: no module")
        else:
            if state[1] == "Reporté" and "Justification : " not in body:
                errors.append(f"{name}: put off without a reason")
            items.append({
                "id": name, "section": int(m[2]), "done": m[1] == "x", "text": m[4], "state": state[1],
                "next": step[1], "kind": kind[1] if kind else "", "why": why[1] if why else "",
                "modules": modules[1].split(", "),
            })
    ids = [i["id"] for i in items]
    errors += [f"{i}: twice" for i, n in Counter(ids).items() if n > 1]
    if MODULES.exists():
        known = {m["id"] for m in json.loads(MODULES.read_text())["modules"]}
        errors += [f"{i['id']}: unknown module {m}" for i in items for m in i["modules"] if m not in known]
    return items, errors


def to_review(items, changed, dependents):
    """What was seen working and may not any more: to look at again, then only covered by the tests to run."""
    seen = [i for i in items if i["state"] in SEEN]
    again = [i for i in seen if set(i["modules"]) & set(changed)]
    return again, [i for i in seen if i not in again and set(i["modules"]) & set(dependents)]


def review(items, commit):
    import modules  # Next to this file.

    loaded = modules.load()
    files = modules.git("diff", "--name-only", f"{commit}...HEAD").split()
    r = modules.impact(loaded, files, modules.users(loaded.files))
    again, tests = to_review(items, r["changed"], r["dependents"])
    print(modules.as_text(r))
    print(f"\nTo see again ({len(again)}):\n{listing(again)}\n\nThe tests answer for ({len(tests)}):\n{listing(tests)}")


def table(head, rows):
    lines = ["| " + " | ".join(head) + " |", "|" + " --- |" * len(head)]
    return "\n".join(lines + ["| " + " | ".join(str(c) for c in r) + " |" for r in rows])


def summary(items):
    states, steps = Counter(i["state"] for i in items), Counter(i["next"] for i in items)
    return "\n\n".join([
        f"## Bilan\n\n{len(items)} demandes, {sum(i['done'] for i in items)} cases cochées.",
        table(["État", "Demandes"], [(s, states[s]) for s in STATES]),
        table(["Suite", "Demandes"], [(s, steps[s]) for s in NEXT]),
    ])


def board(items):
    rows = []
    for name, sections in WORKSITES:
        mine = [i for i in items if i["section"] in sections]
        states, steps = Counter(i["state"] for i in mine), Counter(i["next"] for i in mine)
        rows.append((
            name, ", ".join(map(str, sections)), len(mine), sum(states[s] for s in SEEN), states["Testé automatiquement"],
            states["Compilé"] + states["Intégré"],
            states["Non commencé"] + states["En développement"] + states["Codé mais non intégré"],
            steps["développement"], steps["essai émulateur"],
            steps["essai téléphone"] + steps["essai voiture"],
            steps["geste ou décision de Guillaume"] + steps["dépendance externe"],
        ))
    rows.append(("**Total**", "", *(sum(r[c] for r in rows) for c in range(2, 11))))
    return table([
        "Chantier", "Sections", "Demandes", "Vu fonctionner", "Tests seuls", "Compilé seulement", "Code à finir ou à brancher",
        "Suite : code", "Suite : émulateur", "Suite : téléphone ou voiture", "Suite : Guillaume ou extérieur",
    ], rows)


def listing(items, reason=False):
    return "\n".join(
        f"- **{i['id']}** {i['text']}" + (f" {i['why']}" if reason and i["why"] else "") for i in items
    )


def tables(items):
    of = lambda test: [i for i in items if test(i)]
    working = of(lambda i: i["state"] in SEEN)
    by_state = [(s, of(lambda i, s=s: i["state"] == s)) for s in (
        "Validé en voiture", "Validé sur téléphone", "Validé sur émulateur", "En service")]
    return {
        "bilan": summary(items),
        "chantiers": board(items),
        "integre": f"{len(working)} demandes.\n\n" + "\n\n".join(
            f"### {s} ({len(l)})\n\n" + (listing(l) if l else "Aucune.") for s, l in by_state),
        "code": listing(of(lambda i: i["next"] == "développement"), True),
        "exterieur": listing(of(lambda i: i["next"] == "dépendance externe" or i["state"] == "Bloqué"), True),
        "reports": listing(of(lambda i: i["state"] == "Reporté"), True),
        "redondant": "\n".join(f"- **{i['id']}** {i['text']} {i['kind'].capitalize()}."
                               for i in items if "redondante" in i["kind"]),
        "exploratoire": listing(of(lambda i: "exploratoire" in i["kind"])),
    }


def fill(text, parts):
    for name, content in parts.items():
        mark = re.compile(rf"(<!-- cahier:{name} -->\n).*?(<!-- /cahier:{name} -->)", re.S)
        text = mark.sub(lambda m, c=content: f"{m[1]}\n{c}\n\n{m[2]}", text)
    return text


def main():
    check = "--check" in sys.argv[1:]
    items, errors = parse(LIST.read_text())
    if "--review" in sys.argv[1:]:
        review(items, sys.argv[sys.argv.index("--review") + 1])
        return 0
    lines = len(re.findall(r"^- \[[ x]\] \*\*\d+\.\d+\*\*", LIST.read_text(), re.M))
    if lines != len(items) and not errors:
        errors.append(f"{lines} requests but {len(items)} read")
    for path in (LIST, BOARD):
        text = path.read_text()
        new = fill(text, tables(items))
        if new != text:
            if check:
                errors.append(f"{path.name}: tables out of date, run tools/volt/cahier.py")
            else:
                path.write_text(new)
    print("\n".join(errors) or f"{len(items)} requests, all with a state")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
