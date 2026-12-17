#!/usr/bin/env python3
"""VoltNav project status: one JSON source, a Markdown page and an HTML dashboard.

Usage (from the repository root, Python 3.9+, no dependency):
  python3 docs/volt/status/status.py render              # rewrite PROJECT_STATUS.md and .html from the JSON
  python3 docs/volt/status/status.py refresh             # read PR, head commit and CI state from GitHub (gh CLI), then render
  python3 docs/volt/status/status.py set <id> key=value  # update one workstream, stamp last_activity, then render
  python3 docs/volt/status/status.py log <kind> "<text>" [id]  # add a timeline event (delivery, blocked, note)
  python3 docs/volt/status/status.py criterion <id> status=met evidence="…"  # release criterion
  python3 docs/volt/status/status.py tests commit=abc12345 "item:Boufflers → Royan à 20 %=passed"  # release tests
  python3 docs/volt/status/status.py backlog "<title>" [id]  # non-blocking idea → next alpha
      keys: step, next_action, status, commit, branch, tests, build_state, build_run
      list keys (comma separated, replace the list): pr, blockers, dependencies
      subtask levels: "sub:<subtask name>=<level>"  (levels below)

Progress is never 100 % because code is written: each subtask has a target validation level (phone or car for
anything a driver uses), and only reaching that target counts in full. Everything lives under docs/, so a status
update is a documentation-only change and the CI builds nothing.
"""
import datetime
import html
import json
import os
import subprocess
import sys
import zoneinfo

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)  # docs/volt
JSON_PATH = os.path.join(ROOT, "PROJECT_STATUS.json")
MD_PATH = os.path.join(ROOT, "PROJECT_STATUS.md")
HTML_PATH = os.path.join(ROOT, "PROJECT_STATUS.html")
REPO = "GuillaumeDavid23/volt"
PARIS = zoneinfo.ZoneInfo("Europe/Paris")
WORKFLOW = "VoltNav Android"  # .github/workflows/volt-android.yaml

LEVELS = ["todo", "developed", "integrated", "auto_tested", "emulator", "phone", "car"]
LABELS = {
    "todo": "À faire",
    "developed": "Développé",
    "integrated": "Intégré",
    "auto_tested": "Testé automatiquement",
    "emulator": "Validé sur émulateur",
    "phone": "Validé sur téléphone",
    "car": "Validé en voiture",
}
SCORES = {"todo": 0.0, "developed": 0.30, "integrated": 0.45, "auto_tested": 0.60, "emulator": 0.75, "phone": 0.90,
          "car": 1.0}
STATUS_LABELS = {"active": "En cours", "blocked": "Bloqué", "waiting": "En attente", "paused": "En pause",
                 "done": "Terminé"}
BUILD_LABELS = {"success": "verte", "failure": "en échec", "running": "en cours", "none": "aucune", "unknown": "?",
                "cancelled": "annulée", "skipped": "sautée"}


def now_iso():
    return datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()


def load():
    with open(JSON_PATH, encoding="utf-8") as f:
        return json.load(f)


def save(data):
    data["updated"] = now_iso()
    with open(JSON_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def scoped(ws):
    """Subtasks inside the frozen release scope (deferred ones feed the backlog, not the progress)."""
    return [s for s in ws.get("subtasks", []) if not s.get("deferred")]


def subtask_progress(sub):
    level, target = sub["level"], sub.get("target", "car")
    if LEVELS.index(target) == 0:
        return 1.0
    return min(SCORES[level] / SCORES[target], 1.0)


def progress(ws):
    subs = scoped(ws)
    if not subs:
        return 0.0
    total = sum(s.get("weight", 1) for s in subs)
    return sum(subtask_progress(s) * s.get("weight", 1) for s in subs) / total


def real_level(ws):
    """Lowest level among the started subtasks still short of their target (else among the finished ones).

    Subtasks not started yet are counted apart (todo_count), so one future item does not hide what is validated."""
    subs = [s for s in scoped(ws) if s["level"] != "todo"]
    pending = [s for s in subs if subtask_progress(s) < 1]
    pool = pending or subs
    return min((s["level"] for s in pool), key=LEVELS.index) if pool else "todo"


def todo_count(ws):
    return sum(1 for s in scoped(ws) if s["level"] == "todo")


def real_level_text(ws):
    n = todo_count(ws)
    return LABELS[real_level(ws)] + (f" ({n} à faire)" if n else "")


CATEGORIES = ["develop", "test", "physical", "validated"]
CRIT_LABELS = {"met": "Satisfait", "in_progress": "En cours", "todo": "À faire", "failed": "Échec"}
CRIT_SCORE = {"met": 1.0, "in_progress": 0.5}
CAT_LABELS = {
    "develop": "Claude doit développer",
    "test": "Claude doit intégrer ou tester",
    "physical": "Attend une intervention physique de Guillaume",
    "validated": "Entièrement validé",
}
CAT_SHORT = {"develop": "À développer", "test": "À tester (Claude)", "physical": "Attend Guillaume",
             "validated": "Validé"}


def category(sub):
    """Who acts next. Claude can go up to `claude_max` (emulator by default; auto_tested for what needs real
    hardware, such as OBD2 on a car); above that only Guillaume's phone or car tests count."""
    lv, tg = LEVELS.index(sub["level"]), LEVELS.index(sub.get("target", "car"))
    if lv >= tg:
        return "validated"
    ceiling = min(tg, LEVELS.index(sub.get("claude_max", "emulator")))
    if lv < ceiling:
        return "develop" if lv == 0 else "test"
    return "physical"


def dev_progress(ws):
    """Share of the subtasks whose code (or study) exists, whatever their validation."""
    subs = scoped(ws)
    total = sum(s.get("weight", 1) for s in subs)
    done = sum(s.get("weight", 1) for s in subs if s["level"] != "todo")
    return done / total if total else 0.0


def global_dev_progress(data):
    total = sum(weight(w) for w in data["workstreams"])
    return sum(dev_progress(w) * weight(w) for w in data["workstreams"]) / total if total else 0.0


def by_category(ws):
    out = {c: [] for c in CATEGORIES}
    for s in scoped(ws):
        out[category(s)].append(s)
    return out


def local_time(ts):
    if not ts:
        return "—"
    return datetime.datetime.fromisoformat(ts).astimezone(PARIS).strftime("%d/%m/%Y %H:%M")


def weight(ws):
    return ws.get("importance", 1) * ws.get("complexity", 1)


def global_progress(data):
    items = [w for w in data["workstreams"]]
    total = sum(weight(w) for w in items)
    return sum(progress(w) * weight(w) for w in items) / total if total else 0.0


def level_counts(ws):
    counts = {lv: 0 for lv in LEVELS}
    for s in ws.get("subtasks", []):
        counts[s["level"]] += 1
    return counts


def pct(x):
    return f"{round(x * 100)} %"


def repo_of(data):
    return data.get("repo", REPO)


def pr_links(ws, repo=REPO):
    return ", ".join(f"[#{n}](https://github.com/{repo}/pull/{n})" for n in ws.get("pr", [])) or "—"


def sub_line(s):
    return f"{s['name']} ({LABELS[s['level']]} → {LABELS[s.get('target', 'car')]})"


def render_md(data):
    repo = repo_of(data)
    out = []
    out.append("# Avancement de VoltNav\n")
    out.append(f"Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json`. Ne pas modifier à la main. "
               f"Généré le {local_time(data['updated'])} (heure de Paris). Tableau de bord : `PROJECT_STATUS.html`.\n")
    out.append(f"**Développement : {pct(global_dev_progress(data))} · Validation réelle : "
               f"{pct(global_progress(data))}** (moyennes pondérées par importance × complexité).\n")
    out.append("- Développement = part des sous-tâches dont le code ou l'étude existe.")
    out.append("- Validation = niveau atteint rapporté au niveau cible (téléphone ou voiture pour ce que voit le "
               "conducteur) : développé 30 %, intégré 45 %, testé automatiquement 60 %, émulateur 75 %, "
               "téléphone 90 %, voiture 100 %. Une fonction peut être développée à 100 % et validée à 60 %.\n")
    rel = view(data)["release"]
    if rel:
        out.append(f"## Livraison {rel['name']} : préparation {pct(rel['readiness'])}\n")
        out.append(f"{rel.get('note', '')}\n")
        out.extend(f"- {'✅' if c['status'] == 'met' else '⬜'} {c['text']} ({c['status_label']})"
                   + (f" : {c['evidence']}" if c.get("evidence") else "") for c in rel["criteria"])
        t = rel.get("tests", {})
        out.append(f"\nTests (commit `{t.get('commit')}`) : {t.get('passed')} réussis, {t.get('failed')} échoués, "
                   f"{t.get('remaining')} restants.\n")
        out.append("Reporté en Alpha 4 : " + "; ".join(b["title"] for b in rel["backlog"]) + "\n")
    out.append("| Chantier | Développement | Validation | Niveau réel | À développer | À tester (Claude) | "
               "Attend Guillaume | Validé | État | Actualisé |")
    out.append("|---|---|---|---|---|---|---|---|---|---|")
    for ws in data["workstreams"]:
        c = by_category(ws)
        out.append(f"| {ws['name']} | {pct(dev_progress(ws))} | {pct(progress(ws))} | {LABELS[real_level(ws)]} | "
                   + " | ".join(str(len(c[k])) for k in CATEGORIES)
                   + f" | {STATUS_LABELS.get(ws.get('status'), ws.get('status'))} | {local_time(ws.get('refreshed'))} |")
    out.append("")
    out.append("## Qui doit agir\n")
    for k in CATEGORIES:
        items = [(ws, s) for ws in data["workstreams"] for s in by_category(ws)[k]]
        out.append(f"### {CAT_LABELS[k]} ({len(items)})\n")
        out.extend(f"- {ws['name']} : {sub_line(s)}" for ws, s in items)
        out.append("" if items else "- rien\n")
        if items:
            out.append("")
    for ws in data["workstreams"]:
        b = ws.get("build", {})
        out.append(f"## {ws['name']} : développement {pct(dev_progress(ws))}, validation {pct(progress(ws))}\n")
        out.append(f"- Actualisé le {local_time(ws.get('refreshed'))}, dernière activité du fil le "
                   f"{local_time(ws.get('last_activity'))} (heure de Paris).")
        out.append(f"- Fil : {ws.get('thread', '—')}. Importance {ws.get('importance')}, complexité {ws.get('complexity')}.")
        out.append(f"- Validation réelle : {real_level_text(ws)}")
        out.append(f"- Étape en cours : {ws.get('step', '—')}")
        out.append(f"- Prochaine action : {ws.get('next_action', '—')}")
        out.append(f"- Branche `{ws.get('branch', '—')}`, commit `{ws.get('commit', '—')}`, PR {pr_links(ws, repo)}")
        run = b.get("run")
        run_txt = f" ([run {run}](https://github.com/{repo}/actions/runs/{run}))" if run else ""
        out.append(f"- Compilation : {BUILD_LABELS.get(b.get('state', 'unknown'), b.get('state'))}{run_txt}")
        out.append(f"- Tests : {ws.get('tests', '—')}")
        out.append(f"- Blocages : {'; '.join(ws.get('blockers', [])) or 'aucun'}")
        out.append(f"- Dépendances : {'; '.join(ws.get('dependencies', [])) or 'aucune'}\n")
        out.append("| Sous-tâche | Niveau atteint | Niveau cible | Validation | Qui agit |")
        out.append("|---|---|---|---|---|")
        for s in ws.get("subtasks", []):
            out.append(f"| {s['name']} | {LABELS[s['level']]} | {LABELS[s.get('target', 'car')]} | "
                       f"{pct(subtask_progress(s))} | {CAT_SHORT[category(s)]} |")
        out.append("")
    out.append("## Mettre à jour\n")
    out.append("Voir `docs/volt/status/README.md`.\n")
    return "\n".join(out)


TEMPLATE_PATH = os.path.join(HERE, "dashboard.html")
_JOBS = {}  # run id -> jobs summary; a completed run never changes


def integ_progress(ws):
    """Share of subtasks at least integrated in the app (not merely coded)."""
    subs = scoped(ws)
    total = sum(s.get("weight", 1) for s in subs)
    done = sum(s.get("weight", 1) for s in subs if LEVELS.index(s["level"]) >= LEVELS.index("integrated"))
    return done / total if total else 0.0


def view(data, live=None):
    """Everything the dashboard shows, computed once here so the page holds no business rule."""
    total = sum(weight(w) for w in data["workstreams"]) or 1
    wss = []
    for ws in data["workstreams"]:
        subs = []
        for s in ws.get("subtasks", []):
            cat = "deferred" if s.get("deferred") else category(s)
            subs.append({**s, "level_label": LABELS[s["level"]], "target_label": LABELS[s.get("target", "car")],
                         "cat": cat, "cat_label": CAT_SHORT.get(cat, "Reporté " + str(s.get("deferred", ""))), "val": subtask_progress(s),
                         "coded_only": s["level"] == "developed"})
        b = ws.get("build", {})
        wss.append({**ws, "subtasks": subs, "dev": dev_progress(ws), "integ": integ_progress(ws), "val": progress(ws),
                    "real_level": LABELS[real_level(ws)], "status_label": STATUS_LABELS.get(ws.get("status"), ""),
                    "build_label": BUILD_LABELS.get(b.get("state", "unknown"), b.get("state", "")),
                    "cats": {k: len(v) for k, v in by_category(ws).items()}})
    physical = [{"ws": w["name"], "ws_id": w["id"], "name": s["name"], "target_label": s["target_label"]}
                for w in wss for s in w["subtasks"] if s["cat"] == "physical"]
    rel = data.get("release")
    release = None
    if rel:
        crit = [{**c, "status_label": CRIT_LABELS.get(c.get("status"), c.get("status")),
                 "blocking": c.get("blocking", True)} for c in rel.get("criteria", [])]
        blocking = [c for c in crit if c["blocking"]]
        ready = sum(CRIT_SCORE.get(c.get("status"), 0) for c in blocking) / len(blocking) if blocking else 0.0
        deferred = [{"title": f"{w['name']} › {s['name']}", "origin": "sous-tâche reportée", "ws": w["id"]}
                    for w in wss for s in w["subtasks"] if s["cat"] == "deferred"]
        tests = dict(rel.get("tests", {}))
        items = tests.get("items")
        if items:
            for where in ("emulator", "vehicle"):
                sub = [i for i in items if i.get("where") == where]
                tests[where] = {k: sum(1 for i in sub if i["status"] == k) for k in ("passed", "failed", "running", "remaining")}
                tests[where]["total"] = len(sub)
            tests["passed"] = sum(1 for i in items if i["status"] == "passed")
            tests["failed"] = sum(1 for i in items if i["status"] == "failed")
            tests["remaining"] = sum(1 for i in items if i["status"] in ("running", "remaining"))
        release = {**rel, "tests": tests, "criteria": crit, "readiness": ready,
                   "blockers": [c for c in blocking if c.get("status") != "met"],
                   "backlog": rel.get("backlog", []) + deferred}
    events = sorted(data.get("events", []) + data.get("activity", []), key=lambda e: e.get("t", ""), reverse=True)
    return {
        "name": data.get("name", "Projet"), "repo": repo_of(data), "updated": data.get("updated"),
        "global": {"dev": global_dev_progress(data), "val": global_progress(data),
                   "integ": sum(integ_progress(w) * weight(w) for w in data["workstreams"]) / total},
        "workstreams": wss,
        "human_actions": data.get("human_actions", []), "physical": physical,
        "deliveries": data.get("deliveries", []), "events": events[:60], "release": release,
        "levels": [LABELS[lv] for lv in LEVELS[1:]], "cat_labels": CAT_LABELS, "live": live,
    }


def render_html(data, live=None):
    with open(TEMPLATE_PATH, encoding="utf-8") as f:
        page = f.read()
    blob = json.dumps(view(data, live), ensure_ascii=False).replace("</", "<\\/")
    return page.replace("/*__VIEW__*/null", blob, 1).replace("__TITLE__", html.escape(data.get("name", "Projet")))


def activity(fetch, repo, workflow=WORKFLOW, limit=15):
    """Recent CI runs and merged PRs as timeline events (read-only GitHub REST)."""
    events = []
    runs = fetch(f"repos/{repo}/actions/runs?per_page={limit}")["workflow_runs"]
    for r in runs:
        if r["name"] != workflow:
            continue
        ref = r.get("head_branch") or ""
        base = {"url": r["html_url"], "ref": ref, "sha": r["head_sha"][:8], "run": r["id"]}
        title = r.get("display_title") or ref
        if r["status"] != "completed":
            events.append({**base, "t": r["created_at"], "kind": "build_started",
                           "text": f"Commit poussé, compilation lancée : {title}"})
            continue
        if r["id"] not in _JOBS:
            jobs = fetch(f"repos/{repo}/actions/runs/{r['id']}/jobs")["jobs"]
            _JOBS[r["id"]] = {j["name"]: j.get("conclusion") for j in jobs}
        jobs = _JOBS[r["id"]]
        apk = next((c for n, c in jobs.items() if n.startswith("Debug APK")), None)
        tests = jobs.get("Tests and style")
        if r["conclusion"] == "cancelled":
            kind, text = "build_cancelled", "Compilation annulée (remplacée par un commit plus récent)"
        elif apk == "skipped" and r["conclusion"] == "success":
            if title.startswith("Merge pull request"):
                continue  # the merged-PR event already tells it
            kind, text = "docs", "Documentation seule : aucune compilation"
        elif r["conclusion"] == "success":
            kind, text = "build_ok", "Compilation et tests réussis"
        else:
            failed = [n for n, c in jobs.items() if c == "failure"]
            kind, text = "build_failed", "Échec : " + (", ".join(failed) or r["conclusion"] or "?")
        if tests and tests not in ("skipped", "success") and kind != "build_failed":
            text += f" (tests : {tests})"
        events.append({**base, "t": r["updated_at"], "kind": kind, "text": f"{text} · {title}"})
    for pr in fetch(f"repos/{repo}/pulls?state=closed&sort=updated&direction=desc&per_page=10"):
        if pr.get("merged_at"):
            events.append({"t": pr["merged_at"], "kind": "merged", "url": pr["html_url"], "ref": pr["base"]["ref"],
                           "text": f"PR #{pr['number']} fusionnée : {pr['title']}"})
    return events


def render(data):
    with open(MD_PATH, "w", encoding="utf-8") as f:
        f.write(render_md(data))
    with open(HTML_PATH, "w", encoding="utf-8") as f:
        f.write(render_html(data))


def gh(path):
    out = subprocess.run(["gh", "api", path], capture_output=True, text=True, check=True).stdout
    return json.loads(out)


def refresh(data, fetch=None):
    """Reads, for each workstream's last PR, its state, head commit and latest CI run; returns the errors.

    `fetch(path)` returns the decoded JSON of a GitHub REST path (gh CLI by default). No AI involved."""
    fetch = fetch or gh
    repo = repo_of(data)
    workflow = data.get("workflow", WORKFLOW)
    errors = []
    cache = {}
    for ws in data["workstreams"]:
        if not ws.get("pr"):
            ws["refreshed"] = now_iso()
            continue
        n = ws["pr"][-1]
        try:
            if n not in cache:
                cache[n] = fetch(f"repos/{repo}/pulls/{n}")
            pr = cache[n]
            sha = pr["head"]["sha"]
            if pr.get("merged_at"):
                ws["pr_state"] = "fusionnée"
            else:
                ws["pr_state"] = "brouillon" if pr.get("draft") else pr["state"]
            if not pr.get("merged_at"):
                ws["commit"] = sha[:8]
                ws["branch"] = pr["head"]["ref"]
                ckey = "cmp:" + sha
                if ckey not in cache:
                    cache[ckey] = fetch(f"repos/{repo}/compare/{pr['base']['ref']}...{sha}")
                cmp_ = cache[ckey]
                ws["code"] = {"pushed_unmerged": cmp_.get("ahead_by", 0), "behind_base": cmp_.get("behind_by", 0),
                              "base": pr["base"]["ref"], "pr": n}
            else:
                ws["code"] = {"pushed_unmerged": 0, "behind_base": 0, "base": pr["base"]["ref"], "pr": n,
                              "merged_at": pr["merged_at"]}
            key = "runs:" + sha
            if key not in cache:
                cache[key] = fetch(f"repos/{repo}/actions/runs?head_sha={sha}")["workflow_runs"]
            runs = [r for r in cache[key] if r["name"] == workflow]
            if runs:
                r = max(runs, key=lambda x: x["created_at"])
                state = "running" if r["status"] != "completed" else r["conclusion"]
                ws["build"] = {"state": state, "run": r["id"]}
            else:
                ws["build"] = {"state": "none"}
            ws["refreshed"] = now_iso()
        except (subprocess.CalledProcessError, OSError, KeyError, ValueError, IndexError) as err:
            errors.append(f"{ws['id']}: {err}")
            print(f"refresh {ws['id']}: {err}", file=sys.stderr)
    try:
        data["activity"] = activity(fetch, repo, workflow)
    except (subprocess.CalledProcessError, OSError, KeyError, ValueError) as err:
        errors.append(f"activity: {err}")
    return errors


def add_event(data, kind, text, ws_id=None):
    events = data.setdefault("events", [])
    events.append({"t": now_iso(), "kind": kind, "text": text, "ws": ws_id})
    del events[:-40]


def set_fields(data, wid, pairs):
    ws = next((w for w in data["workstreams"] if w["id"] == wid), None)
    if ws is None:
        sys.exit(f"unknown workstream {wid}; known: {', '.join(w['id'] for w in data['workstreams'])}")
    for pair in pairs:
        key, _, value = pair.partition("=")
        if key.startswith("sub:"):
            name = key[4:]
            if value not in LEVELS:
                sys.exit(f"level must be one of {LEVELS}")
            sub = next((s for s in ws["subtasks"] if s["name"] == name), None)
            if sub is None or sub["level"] != value:
                add_event(data, "validated" if value in ("emulator", "phone", "car") else "progress",
                          f"{ws['name']} › {name} : {LABELS[value]}", wid)
            if sub is None:
                ws["subtasks"].append({"name": name, "level": value, "target": "phone"})
            else:
                sub["level"] = value
        elif key in ("pr",):
            ws[key] = [int(x) for x in value.split(",") if x]
        elif key in ("blockers", "dependencies"):
            ws[key] = [x.strip() for x in value.split(";") if x.strip()]
            if key == "blockers" and ws[key]:
                add_event(data, "blocked", f"{ws['name']} : blocage, {'; '.join(ws[key])}", wid)
        elif key in ("build_state", "build_run"):
            ws.setdefault("build", {})[key[6:]] = int(value) if key == "build_run" else value
        else:
            ws[key] = value
    ws["last_activity"] = ws["refreshed"] = now_iso()


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    data = load()
    cmd = sys.argv[1]
    if cmd == "refresh":
        refresh(data)
    elif cmd == "set":
        set_fields(data, sys.argv[2], sys.argv[3:])
    elif cmd == "criterion":  # criterion <id> status=met|in_progress|todo|failed evidence="…"
        crit = next(c for c in data["release"]["criteria"] if c["id"] == sys.argv[2])
        old = crit.get("status")
        for pair in sys.argv[3:]:
            k, _, v = pair.partition("=")
            crit[k] = v
        if crit.get("status") != old:
            add_event(data, "validated" if crit["status"] == "met" else "progress",
                      f"Livraison : {crit['text']} → {CRIT_LABELS.get(crit['status'], crit['status'])}", crit.get("ws"))
    elif cmd == "tests":  # tests passed=N failed=N remaining=N emulator_only=N needs_vehicle=N commit=… source=…
        t = data["release"]["tests"]
        for pair in sys.argv[2:]:
            k, _, v = pair.partition("=")
            if k.startswith("item:"):  # item:<exact name>=passed|failed|running|remaining
                it = next((i for i in t.setdefault("items", []) if i["name"] == k[5:]), None)
                if it is None:
                    t["items"].append({"name": k[5:], "where": "emulator", "status": v})
                else:
                    it["status"] = v
            else:
                t[k] = int(v) if v.isdigit() else v
        t["updated"] = now_iso()
        v = view(data)["release"]["tests"]
        add_event(data, "tests", f"Tests sur {v.get('commit')} : {v.get('passed')} réussis, {v.get('failed')} échoués, "
                                 f"{v.get('remaining')} restants")
    elif cmd == "backlog":  # backlog "<title>" [ws id]
        data["release"]["backlog"].append({"title": sys.argv[2], "origin": now_iso()[:10],
                                           "ws": sys.argv[3] if len(sys.argv) > 3 else None})
    elif cmd == "log":  # log <kind> "<text>" [workstream id]: delivery, blocked, note…
        add_event(data, sys.argv[2], sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else None)
    elif cmd != "render":
        sys.exit(__doc__)
    if cmd != "render":
        save(data)
    render(data)
    print(f"développement {pct(global_dev_progress(data))}, validation {pct(global_progress(data))}; " +
          ", ".join(f"{w['id']} {pct(progress(w))}" for w in data["workstreams"]))


if __name__ == "__main__":
    main()
