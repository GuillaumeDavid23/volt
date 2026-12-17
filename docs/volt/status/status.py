#!/usr/bin/env python3
"""VoltNav project status: one JSON source, a Markdown page and an HTML dashboard.

Usage (from the repository root, Python 3.9+, no dependency, no AI):
  status.py render                                  # rewrite PROJECT_STATUS.md and .html from the JSON
  status.py refresh                                 # read PR, commits and CI from GitHub (gh CLI), then render
  status.py set <ws> key=value …                    # workstream: step, next_action, status, release, local, …
                                                    #   "sub:<subtask>=<level>" (levels below)
  status.py step <id> status=met|in_progress|todo|failed [state=…] evidence="…"   # delivery step
  status.py criterion …                             # former name of `step`, still accepted
  status.py tests commit=<sha> [same_code_as=<sha>,…] "item:<name>=passed|failed|running|remaining" [where=vehicle]
  status.py problem <id> title="…" state=<state> ws=<ws> evidence="…"   # states: see PROBLEM_STATES
  status.py agent <id> status=working|waiting|idle|done task="…" remaining=N last_result="…"
  status.py action <n|new> what="…" priority=now|parallel|later kind=test|decision|other after=<step id>
  status.py backlog "<title>" [ws]                  # non-blocking idea → next alpha
  status.py log <kind> "<text>" [ws]                # timeline event (delivery, note…)
  status.py migrate                                 # bring an older JSON to the current format (idempotent)

Every percentage is a plain ratio of counted items (formulas in docs/volt/status/README.md); nothing is weighted
by hand and nothing reaches 100 % because code is written. Everything lives under docs/: a status update is a
documentation-only change and the CI builds nothing.
"""
import base64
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
TEMPLATE_PATH = os.path.join(HERE, "dashboard.html")
REPO = "GuillaumeDavid23/volt"
PARIS = zoneinfo.ZoneInfo("Europe/Paris")
WORKFLOW = "VoltNav Android"  # .github/workflows/volt-android.yaml
LEDGER = "docs/volt/releases/RELEASES.json"  # register of delivered APKs (tools/volt/release_guard.py)
STALE_AGENT_S = 2 * 3600  # an agent's line older than this is shown as "no recent news"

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
# Validation stages shown everywhere. Each one is "subtasks that reached it / subtasks that must reach it".
STAGES = [
    ("dev", "Développement", "developed"),
    ("integ", "Intégration dans l'app", "integrated"),
    ("auto", "Validation automatisée", "auto_tested"),
    ("emu", "Validation sur émulateur", "emulator"),
    ("phys", "Validation physique", None),  # the subtask's own target, phone or car
]
STATUS_LABELS = {"active": "En cours", "blocked": "Bloqué", "waiting": "En attente", "paused": "En pause",
                 "done": "Terminé"}
BUILD_LABELS = {"success": "verte", "failure": "en échec", "running": "en cours", "none": "aucune", "unknown": "?",
                "cancelled": "annulée", "skipped": "sautée"}
# One vocabulary for delivery steps and problems (Guillaume, 17/12): a step not done yet is not a blocker.
PROBLEM_STATES = {
    "blocking_bug": "Bug bloquant confirmé",
    "in_progress": "En cours de traitement",
    "waiting_previous": "En attente d'une étape précédente",
    "waiting_guillaume": "En attente de ton intervention",
    "validated": "Validé",
    "deferred": "Reporté",
    "next": "Prochaine étape",
    "undeclared": "Non confirmé (une étape suivante est validée)",
}
STEP_STATUS = {"met": "validated", "in_progress": "in_progress", "failed": "blocking_bug"}
TEST_LABELS = {"passed": "Réussi", "failed": "Échoué", "running": "En cours", "remaining": "Jamais passé",
               "to_replay": "À rejouer"}
PRIORITIES = {"now": "Indispensable maintenant", "parallel": "Possible en parallèle",
              "later": "Peut attendre une prochaine version"}
CAT_SHORT = {"develop": "Claude développe", "test": "Claude teste", "physical": "Attend ton essai",
             "validated": "Validé", "deferred": "Reporté"}


def now_iso():
    return datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()


def parse_ts(ts):
    return datetime.datetime.fromisoformat(ts) if ts else None


def load():
    with open(JSON_PATH, encoding="utf-8") as f:
        return json.load(f)


def save(data):
    data["updated"] = now_iso()
    with open(JSON_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def local_time(ts):
    return parse_ts(ts).astimezone(PARIS).strftime("%d/%m/%Y %H:%M") if ts else "—"


def pct(x):
    return "—" if x is None else f"{round(x * 100)} %"


def repo_of(data):
    return data.get("repo", REPO)


# ---------------------------------------------------------------- subtasks and validation stages

def lv(level):
    return LEVELS.index(level)


def scoped(ws):
    """Subtasks inside the release scope (deferred ones go to the backlog, never into a percentage)."""
    return [s for s in ws.get("subtasks", []) if not s.get("deferred")]


def stage_needed(sub, key, level):
    target = lv(sub.get("target", "car"))
    if key == "phys":
        return target >= lv("phone")
    if key == "emu" and lv(sub.get("claude_max", "emulator")) < lv("emulator"):
        return False  # nothing an emulator can exercise (OBD2 on a real car…)
    return target >= lv(level)


def stage_reached(sub, key, level):
    return lv(sub["level"]) >= (lv(sub.get("target", "car")) if key == "phys" else lv(level))


def stages(subs):
    """{key: {done, total, ratio}}: ratio is None when no subtask needs that stage."""
    out = {}
    for key, _, level in STAGES:
        need = [s for s in subs if stage_needed(s, key, level)]
        done = sum(1 for s in need if stage_reached(s, key, level))
        out[key] = {"done": done, "total": len(need), "ratio": done / len(need) if need else None}
    return out


def category(sub):
    """Who acts next. Claude can go up to `claude_max` (emulator by default; auto_tested for what needs real
    hardware); above that only Guillaume's phone or car tests count."""
    if sub.get("deferred"):
        return "deferred"
    level, target = lv(sub["level"]), lv(sub.get("target", "car"))
    if level >= target:
        return "validated"
    if level < min(target, lv(sub.get("claude_max", "emulator"))):
        return "develop" if level == 0 else "test"
    return "physical"


def in_release(ws, name):
    return ws.get("release", name) == name


# ---------------------------------------------------------------- delivery steps, problems, tests

RUN_STATE = {"success": "met", "running": "in_progress", "failure": "failed"}


def auto_status(c, gh):
    """Status of a delivery step as GitHub shows it, or None when GitHub does not settle it."""
    m, final = (gh or {}).get("merge"), (gh or {}).get("final")
    if c["id"] == "merge" and m:
        if m.get("merged_at"):
            return "met", f"PR {m['pr']} fusionnée dans {m['base']} ({m.get('merge_sha', '')})"
        return None, f"PR {m['pr']} {'brouillon' if m.get('draft') else 'ouverte'}, tête {m['head_sha']}"
    if c["id"] == "final_checks" and final:
        return RUN_STATE.get(final["state"], "failed"), f"CI du commit fusionné : {final['state']} (run {final['run']})"
    return None, None


def steps_view(rel, gh=None):
    """Delivery steps in chronological order, each with an explicit state (never 'blocker' by default).

    GitHub facts (merge of the release PR, CI of the merged commit) win over what a thread declared."""
    out, blocked_before = [], False
    for i, c in enumerate(rel.get("criteria", [])):
        status, evidence, source = c.get("status"), c.get("evidence"), "déclaré"
        auto, note = auto_status(c, gh)
        if auto:
            status, evidence, source = auto, note, "GitHub"
        elif note:
            evidence = note + (f" ; {evidence}" if evidence else "")
        st = (c.get("state") if source == "déclaré" else None) or STEP_STATUS.get(status)
        if not st:  # todo
            st = "waiting_previous" if blocked_before else "next"
        out.append({**c, "status": status, "evidence": evidence, "source": source, "n": i + 1, "state": st,
                    "state_label": PROBLEM_STATES[st]})
        if status != "met":
            blocked_before = True
    return out


def test_results(item, commit):
    """Results of one test item; a legacy `status` field counts for the tested commit."""
    res = list(item.get("results", []))
    if not res and item.get("status") and item["status"] != "remaining":
        res = [{"commit": commit, "status": item["status"], "t": None}]
    return res


def tests_view(t):
    commit = t.get("commit")
    same = [commit] + [c for c in t.get("same_code_as", []) if c]
    items, hist = [], set()
    for it in t.get("items", []):
        res = test_results(it, commit)
        cur = [r for r in res if r.get("commit") in same]
        older = [r for r in res if r.get("commit") not in same and r.get("status") == "passed"]
        if any(r.get("status") == "passed" for r in res):
            hist.add(it["name"])
        if cur:
            state = cur[-1]["status"]
        elif older:
            state = "to_replay"
        else:
            state = "remaining"
        items.append({**it, "state": state, "state_label": TEST_LABELS[state],
                      "last_pass": older[-1] if older and not cur else None,
                      "history": [r for r in res if r.get("status") in ("passed", "failed")]})
    emu = [i for i in items if i.get("where", "emulator") != "vehicle"]
    veh = [i for i in items if i.get("where") == "vehicle"]
    count = lambda xs, s: sum(1 for i in xs if i["state"] == s)  # noqa: E731
    return {**{k: v for k, v in t.items() if k != "items"}, "items": items,
            "history": {"passed_items": len(hist), "results": sum(len(i["history"]) for i in items)},
            "current": {k: count(emu, k) for k in ("passed", "failed", "running")} | {"total": len(emu)},
            "to_replay": count(emu, "to_replay"), "never": count(emu, "remaining"),
            "physical": {"remaining": len(veh) - count(veh, "passed"), "passed": count(veh, "passed"),
                         "total": len(veh)}}


def problems_view(data):
    out = []
    for p in data.get("problems", []):
        st = p.get("state", "in_progress")
        out.append({**p, "state": st, "state_label": PROBLEM_STATES.get(st, st)})
    return out


AGENT_ACTIVE_S = 180  # a live agent with no event for longer is shown as silent, not as working


def agents_view(data, now):
    """Live agents (hook events received by the NAS) first, then what threads declared in the status file.

    Each line keeps its own source and timestamp; the page shows its age and never turns missing news into
    'no agent'."""
    gh_branches = (data.get("github") or {}).get("branches", {})
    ws_branch = {w["id"]: w.get("branch") for w in data.get("workstreams", [])}
    live = (data.get("_live") or {}).get("agents", {})
    out = []
    for sid, a in live.items():
        out.append({**a, "id": sid, "source": "live", "name": a.get("title") or f"Session {sid[:8]}"})
    titles = {a["name"] for a in out}
    for a in data.get("agents", []):
        if a.get("name") in titles:
            continue
        branch = a.get("branch") or next((ws_branch.get(w) for w in a.get("ws", []) if ws_branch.get(w)), None)
        out.append({**a, "source": "declared", "branch": branch})
    for a in out:
        if a.get("branch") in gh_branches:
            a["push"] = gh_branches[a["branch"]]
    order = {"working": 0, "waiting": 1, "idle": 2, "done": 3}
    return sorted(out, key=lambda a: (a["source"] != "live", order.get(a.get("status"), 9)))


def sources_view(data, tests):
    live = data.get("_live")
    return [
        {"id": "file", "label": "Déclarations des fils (fichier de suivi)", "t": data.get("updated"),
         "detail": (data.get("_source") or {}).get("ref"), "stale_s": 2 * 3600},
        {"id": "github", "label": "GitHub : PR, compilations, fusions, pushes",
         "t": (data.get("github") or {}).get("synced"), "stale_s": 5 * 60},
        {"id": "agents", "label": "Activité des agents en direct", "t": (live or {}).get("latest"),
         "stale_s": 10 * 60, "missing": None if live and live.get("enabled") else
         "Canal non installé : l'activité en direct des agents n'est pas encore remontée au NAS"},
        {"id": "tests", "label": "Résultats des tests (déclarés)", "t": tests.get("updated"), "stale_s": 6 * 3600},
        {"id": "releases", "label": "Registre des APK livrées (RELEASES.json)",
         "t": (data.get("releases") or {}).get("synced"), "stale_s": 30 * 60,
         "detail": ", ".join((data.get("releases") or {}).get("refs", [])) or None,
         "missing": None if data.get("releases") else
         "Registre absent des branches suivies : APK affichées d'après les déclarations des fils"},
    ]


def consistency(v, data, now):
    """Contradictions between sections, shown on the page instead of being silently displayed."""
    out = []
    r = v["release"]
    if r:
        steps = {s["id"]: s for s in r["steps"]}
        t = r["tests"]
        for sk in r["skipped"]:
            out.append(f"« {sk['text']} » n'est pas déclarée validée alors qu'une étape suivante l'est : "
                       "déclaration probablement en retard.")
        if steps.get("blocking_bugs", {}).get("state") == "validated" and v["blocking"]:
            out.append("L'étape « aucun bug bloquant » est validée alors qu'un bug bloquant est ouvert.")
        if steps.get("replays", {}).get("state") == "validated":
            short = [i["name"] for i in t["items"] if i.get("blocking") and i.get("where") != "vehicle"
                     and i["state"] in ("failed", "running")]
            if short:
                out.append("Rejeux validés mais tests requis en échec ou en cours : " + ", ".join(short))
        if v["recommended"] and t["physical"]["remaining"] and not any(
                a["kind"] == "test" and a["ready"] and a["priority"] != "later" for a in v["actions"]):
            out.append("Des essais réels restent à faire mais aucune action de test n'est proposée.")
        m = (data.get("github") or {}).get("merge") or {}
        decl = next((c for c in (data.get("release") or {}).get("criteria", []) if c["id"] == "merge"), {})
        if m.get("merged_at") and decl.get("status") != "met":
            out.append("GitHub montre la PR fusionnée ; l'étape est validée d'après GitHub (déclaration en retard).")
    upd = parse_ts(data.get("updated"))
    if upd and (now - upd).total_seconds() > 2 * 3600:
        out.append("Les déclarations des fils datent de plus de 2 h : étapes, tests et actions peuvent être dépassés.")
    for a in v["agents"]:
        ts = parse_ts(a.get("updated") or a.get("t"))
        if a["source"] == "declared" and a.get("status") == "working" and (not ts or (now - ts).total_seconds() > 7200):
            out.append(f"{a['name']} : déclaré au travail mais sans nouvelle depuis plus de 2 h.")
    return out


def latest_build(data):
    return next((e for e in sorted(data.get("activity", []), key=lambda e: e.get("t", ""), reverse=True)
                 if e.get("kind") == "build_ok"), None)


# ---------------------------------------------------------------- register of delivered APKs

# Same rules as tools/volt/release_guard.py (merge_ledgers, compat), kept here so the NAS needs only this folder.
LEDGER_RANK = {"obsolete": 3, "fallback": 2, "test": 1, "current": 0}
LEDGER_LIVE = ("current", "fallback", "test")
LEDGER_CHANNEL = {"current": "recommended", "fallback": "fallback", "test": "experimental", "obsolete": "obsolete"}


def merge_ledgers(ledgers):
    """One register from every branch's copy; when copies disagree, the most retired state wins."""
    apks = {}
    for ledger in ledgers:
        for apk in ledger.get("apks", []):
            key = (apk.get("commit"), apk.get("version_code"))
            old = apks.get(key)
            if old is None or LEDGER_RANK.get(apk.get("state"), 0) > LEDGER_RANK.get(old.get("state"), 0):
                apks[key] = {**(old or {}), **apk}
    return sorted(apks.values(), key=lambda a: a.get("version_code") or 0, reverse=True)


def ledger_compat(apks):
    """Each APK with the live APKs it installs over and those it cannot replace (lower versionCode wins nothing)."""
    live = [a for a in apks if a.get("state") in LEDGER_LIVE and a.get("version_code")]
    out = []
    for apk in apks:
        code = apk.get("version_code")
        over = [a["name"] for a in live if code and a["version_code"] < code]
        refused = [a["name"] for a in live if code and a["version_code"] > code]
        if apk.get("state") == "obsolete":
            verdict = "obsolète : ne pas installer"
        elif refused:
            verdict = "refusée par-dessus " + ", ".join(refused)
        else:
            verdict = "s'installe par-dessus toutes les APK en service"
        out.append({**apk, "installs_over": over, "refused_over": refused, "verdict": verdict,
                    "upgrade_tested_from": apk.get("upgrade_tested_from", [])})
    return out


def read_ledgers(fetch, repo, refs):
    """The register's copy on each branch (contents API, base64); a branch without it is skipped."""
    copies, found = [], []
    for ref in refs:
        try:
            c = fetch(f"repos/{repo}/contents/{LEDGER}?ref={ref}")
            copies.append(json.loads(base64.b64decode(c["content"]).decode("utf-8")))
            found.append(ref)
        except (subprocess.CalledProcessError, OSError, KeyError, ValueError):
            continue
    return copies, found


def releases_facts(data, fetch):
    """Delivered APKs as the register says, merged over the protected branches (where releases are recorded)."""
    repo = repo_of(data)
    refs = data.get("ledger_refs") or [b["name"] for b in fetch(f"repos/{repo}/branches?protected=true&per_page=100")]
    copies, found = read_ledgers(fetch, repo, refs)
    if not copies:
        return None
    return {"synced": now_iso(), "refs": found, "apks": ledger_compat(merge_ledgers(copies))}


def deliveries_view(data):
    """The register when one was read (source of truth), else the declared `deliveries`. Declared notes
    (changes, tests) are kept by commit."""
    declared = data.get("deliveries", [])
    reg = (data.get("releases") or {}).get("apks")
    if not reg:
        return [{**d, "source": "declared"} for d in declared]
    notes = {str(d.get("commit", ""))[:8]: d for d in declared}
    repo = repo_of(data)
    out = []
    for a in reg:
        sha = str(a.get("commit") or "")
        extra = notes.get(sha[:8], {})
        out.append({
            "name": a.get("name"), "channel": LEDGER_CHANNEL.get(a.get("state"), a.get("state")),
            "state": a.get("state"), "kind": a.get("kind"), "line": a.get("line"),
            "version": a.get("version_name") or extra.get("version"), "version_code": a.get("version_code"),
            "commit": sha[:8], "branch": extra.get("branch") or a.get("line"), "run": a.get("run"),
            "url": f"https://github.com/{repo}/actions/runs/{a['run']}" if a.get("run") else extra.get("url"),
            "sha256": a.get("sha256") or extra.get("sha256"), "file": a.get("file"),
            "date": a.get("delivered") or extra.get("date"), "tests": extra.get("tests"),
            "changes": extra.get("changes"), "verdict": a["verdict"], "installs_over": a["installs_over"],
            "refused_over": a["refused_over"], "upgrade_tested_from": a["upgrade_tested_from"],
            "source": "register"})
    return out


# ---------------------------------------------------------------- view: everything the page shows

def ws_view(ws):
    b = ws.get("build", {})
    subs = [{**s, "level_label": LABELS[s["level"]], "target_label": LABELS[s.get("target", "car")],
             "cat": category(s), "cat_label": CAT_SHORT[category(s)] if not s.get("deferred")
             else "Reporté " + str(s["deferred"])} for s in ws.get("subtasks", [])]
    return {**ws, "subtasks": subs, "stages": stages(scoped(ws)),
            "status_label": STATUS_LABELS.get(ws.get("status"), ws.get("status", "")),
            "build_label": BUILD_LABELS.get(b.get("state", "unknown"), b.get("state", "")),
            "cats": {k: sum(1 for s in subs if s["cat"] == k) for k in CAT_SHORT}}


def view(data, live=None, now=None):
    """Everything the dashboard shows, computed once here so the page holds no business rule."""
    now = now or datetime.datetime.now(datetime.timezone.utc)
    rel = data.get("release") or {}
    name = rel.get("name", "")
    wss = [ws_view(w) for w in data.get("workstreams", [])]
    in_rel = [w for w in data.get("workstreams", []) if in_release(w, name)]
    steps = steps_view(rel, data.get("github"))
    last_ok = max((i for i, s in enumerate(steps) if s["state"] == "validated"), default=-1)
    current = next((s for s in steps[last_ok + 1:] if s["state"] != "validated"), None)
    skipped = [s for s in steps[:last_ok] if s["state"] != "validated"]
    for s in skipped:
        if s["state"] in ("next", "waiting_previous"):
            s["state"], s["state_label"] = "undeclared", PROBLEM_STATES["undeclared"]
    deliveries = deliveries_view(data)
    rec = next((d for d in deliveries if d.get("channel") == "recommended"), None)
    built = latest_build(data)
    if built and rec and str(rec.get("commit", ""))[:7] == built.get("sha", "")[:7]:
        built = None  # same as the recommended APK: nothing more to say
    probs = problems_view(data)
    deferred = [{"title": f"{w['name']} › {s['name']}", "ws": w["id"], "origin": "sous-tâche reportée"}
                for w in wss for s in w["subtasks"] if s.get("deferred")]
    deferred += [{"title": w["name"], "ws": w["id"], "origin": "chantier " + w["release"]}
                 for w in wss if rel.get("next_release") and w.get("release") == rel["next_release"]]
    actions = []
    met = {s["id"] for s in steps if s["state"] == "validated"}
    for i, a in enumerate(data.get("human_actions", [])):
        ready = not a.get("after") or a["after"] in met
        after = next((s for s in steps if s.get("id") == a.get("after")), None)
        actions.append({**a, "n": i + 1, "priority": a.get("priority", "now"), "ready": ready,
                        "after_label": after["text"] if after and not ready else None})
    for sid, a in ((data.get("_live") or {}).get("agents") or {}).items():
        if a.get("decision"):  # a decision card waiting for Guillaume, straight from the agent's hook
            actions.insert(0, {"n": 0, "what": "Répondre à une décision : " + a["decision"], "priority": "now",
                               "kind": "decision", "ready": True, "after_label": None, "source": "live",
                               "since": a.get("decision_t"),
                               "why": "Demandée par « " + (a.get("thread_title") or a.get("title") or sid[:8]) + " »"})
    events = sorted(data.get("events", []) + data.get("activity", []), key=lambda e: e.get("t", ""), reverse=True)
    release = None
    if rel:
        done = sum(1 for s in steps if s["state"] == "validated")
        release = {**{k: v for k, v in rel.items() if k not in ("criteria", "tests")}, "steps": steps,
                   "current": current, "skipped": skipped,
                   "next": [s for s in steps[last_ok + 1:] if s["state"] != "validated"][1:4],
                   "done": done, "total": len(steps), "readiness": done / len(steps) if steps else None,
                   "stages": stages([s for w in in_rel for s in scoped(w)]),
                   "workstreams": [w["id"] for w in in_rel],
                   "tests": tests_view(rel.get("tests", {})),
                   "backlog": rel.get("backlog", []) + deferred}
    return {
        "name": data.get("name", "Projet"), "repo": repo_of(data), "updated": data.get("updated"),
        "generated": now.replace(microsecond=0).isoformat(), "live": live, "source": data.get("_source"),
        "release": release, "workstreams": wss, "stage_labels": {k: lbl for k, lbl, _ in STAGES},
        "problems": probs, "blocking": [p for p in probs if p["state"] == "blocking_bug"],
        "agents": agents_view(data, now), "actions": actions, "priorities": PRIORITIES,
        "sources": sources_view(data, (rel or {}).get("tests", {})), "github": data.get("github"),
        "deliveries": deliveries, "recommended": rec, "latest_build": built,
        "events": events[:80], "levels": [LABELS[x] for x in LEVELS[1:]],
    }


def view_checked(data, live=None, now=None):
    now = now or datetime.datetime.now(datetime.timezone.utc)
    v = view(data, live, now)
    v["checks"] = consistency(v, data, now)
    return v


def render_html(data, live=None):
    with open(TEMPLATE_PATH, encoding="utf-8") as f:
        page = f.read()
    blob = json.dumps(view_checked(data, live), ensure_ascii=False).replace("</", "<\\/")
    return page.replace("/*__VIEW__*/null", blob, 1).replace("__TITLE__", html.escape(data.get("name", "Projet")))


def stage_text(st):
    return " · ".join(f"{lbl} {st[k]['done']}/{st[k]['total']}" for k, lbl, _ in STAGES if st[k]["total"])


def render_md(data):
    v = view(data)
    r = v["release"]
    out = ["# Avancement de VoltNav\n",
           f"Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json` le {local_time(data.get('updated'))} "
           "(heure de Paris). Ne pas modifier à la main. Formules : `docs/volt/status/README.md`.\n"]
    if r:
        cur = r["current"]
        out.append(f"## {r['name']} : étape {r['done']}/{r['total']}"
                   + (f", en cours : {cur['text']}" if cur else ", prête") + "\n")
        out.extend(f"{s['n']}. {s['text']} : **{s['state_label']}**" + (f" ({s['evidence']})" if s.get("evidence")
                   else "") for s in r["steps"])
        out.append(f"\nValidation des chantiers de la version : {stage_text(r['stages'])}\n")
        t = r["tests"]
        out.append(f"Tests sur `{t.get('commit')}` : {t['current']['passed']} réussis, {t['current']['failed']} "
                   f"échoués, {t['current']['running']} en cours ; {t['to_replay']} à rejouer, {t['never']} jamais "
                   f"passés ; essais physiques restants {t['physical']['remaining']}/{t['physical']['total']} ; "
                   f"historique : {t['history']['passed_items']} tests déjà réussis au moins une fois.\n")
    out.append("## Problèmes\n")
    out.extend(f"- {p['title']} : {p['state_label']}" for p in v["problems"])
    out.append("" if v["problems"] else "- aucun\n")
    out.append("## Ton intervention\n")
    for k, lbl in PRIORITIES.items():
        xs = [a for a in v["actions"] if a["priority"] == k]
        out.append(f"### {lbl} ({len(xs)})\n")
        out.extend(f"- {a['what']}" + (f" (après : {a['after_label']})" if a["after_label"] else "") for a in xs)
        out.append("")
    out.append("## Agents\n")
    out.extend(f"- {a.get('name')} : {a.get('task', '—')} (actualisé le {local_time(a.get('updated'))})"
               for a in v["agents"])
    out.append("\n## Chantiers\n")
    out.append("| Chantier | Version | " + " | ".join(lbl for _, lbl, _ in STAGES) + " | Actualisé |")
    out.append("|---|---|" + "---|" * len(STAGES) + "---|")
    for w in v["workstreams"]:
        st = w["stages"]
        out.append(f"| {w['name']} | {w.get('release', '—')} | "
                   + " | ".join(f"{st[k]['done']}/{st[k]['total']}" if st[k]["total"] else "—" for k, _, _ in STAGES)
                   + f" | {local_time(w.get('refreshed'))} |")
    out.append("\nReporté : " + "; ".join(b["title"] for b in (r or {}).get("backlog", [])) + "\n")
    return "\n".join(out)


def render(data):
    with open(MD_PATH, "w", encoding="utf-8") as f:
        f.write(render_md(data))
    with open(HTML_PATH, "w", encoding="utf-8") as f:
        f.write(render_html(data))


# ---------------------------------------------------------------- GitHub (read-only REST)

_JOBS = {}  # run id -> jobs summary; a completed run never changes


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
    try:
        data["github"] = github_facts(data, fetch, cache, workflow)
    except (subprocess.CalledProcessError, OSError, KeyError, ValueError) as err:
        errors.append(f"github: {err}")
    try:
        rel = releases_facts(data, fetch)
        if rel:
            data["releases"] = rel
    except (subprocess.CalledProcessError, OSError, KeyError, ValueError) as err:
        errors.append(f"releases: {err}")  # the last register read stays
    return errors


def run_state(fetch, repo, sha, workflow, cache):
    key = "runs:" + sha
    if key not in cache:
        cache[key] = fetch(f"repos/{repo}/actions/runs?head_sha={sha}")["workflow_runs"]
    runs = [r for r in cache[key] if r["name"] == workflow]
    if not runs:
        return None
    r = max(runs, key=lambda x: x["created_at"])
    return {"state": "running" if r["status"] != "completed" else r["conclusion"], "run": r["id"],
            "url": r["html_url"], "t": r["updated_at"]}


def github_facts(data, fetch, cache, workflow):
    """Facts read from GitHub that settle delivery steps without anyone declaring them (merge, final CI)
    and the last push of every branch an agent works on."""
    repo = repo_of(data)
    out = {"synced": now_iso()}
    n = (data.get("release") or {}).get("merge_pr")
    if n:
        if n not in cache:
            cache[n] = fetch(f"repos/{repo}/pulls/{n}")
        pr = cache[n]
        m = {"pr": n, "state": pr["state"], "draft": pr.get("draft", False), "merged_at": pr.get("merged_at"),
             "base": pr["base"]["ref"], "head_sha": pr["head"]["sha"][:8], "url": pr["html_url"],
             "mergeable_state": pr.get("mergeable_state")}
        sha = pr.get("merge_commit_sha") if pr.get("merged_at") else None
        if sha:
            m["merge_sha"] = sha[:8]
            out["final"] = run_state(fetch, repo, sha, workflow, cache)
        out["merge"] = m
    branches = {w.get("branch") for w in data.get("workstreams", []) if w.get("branch")}
    branches |= {a.get("branch") for a in data.get("agents", []) if a.get("branch")}
    out["branches"] = {}
    for b in sorted(x for x in branches if x and " " not in x):
        try:
            c = fetch(f"repos/{repo}/branches/{b}")["commit"]
            out["branches"][b] = {"sha": c["sha"][:8], "t": c["commit"]["committer"]["date"],
                                  "msg": c["commit"]["message"].split("\n")[0][:120]}
        except (subprocess.CalledProcessError, OSError, KeyError, ValueError):
            pass  # deleted or renamed branch: simply no push information
    return out




# ---------------------------------------------------------------- commands

def add_event(data, kind, text, ws_id=None):
    events = data.setdefault("events", [])
    events.append({"t": now_iso(), "kind": kind, "text": text, "ws": ws_id})
    del events[:-60]


def pairs_of(args):
    return [a.partition("=")[::2] for a in args]


def set_fields(data, wid, args):
    ws = next((w for w in data["workstreams"] if w["id"] == wid), None)
    if ws is None:
        sys.exit(f"unknown workstream {wid}; known: {', '.join(w['id'] for w in data['workstreams'])}")
    for key, value in pairs_of(args):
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
        elif key == "pr":
            ws[key] = [int(x) for x in value.split(",") if x]
        elif key in ("blockers", "dependencies"):  # free notes; real problems go through `problem`
            ws[key] = [x.strip() for x in value.split(";") if x.strip()]
        elif key in ("build_state", "build_run"):
            ws.setdefault("build", {})[key[6:]] = int(value) if key == "build_run" else value
        else:
            ws[key] = value
    ws["last_activity"] = ws["refreshed"] = now_iso()


def cmd_step(data, sid, args):
    crit = next((c for c in data["release"]["criteria"] if c["id"] == sid), None)
    if crit is None:
        sys.exit(f"unknown step {sid}; known: {', '.join(c['id'] for c in data['release']['criteria'])}")
    old = (crit.get("status"), crit.get("state"))
    for k, v in pairs_of(args):
        if k == "state" and v and v not in PROBLEM_STATES:
            sys.exit(f"state must be one of {list(PROBLEM_STATES)}")
        crit[k] = v
        if k == "status":
            crit.pop("state", None)  # a new status resets an explicit state unless given after it
    crit["updated"] = now_iso()
    if (crit.get("status"), crit.get("state")) != old:
        st = steps_view(data["release"], data.get("github"))
        label = next(s["state_label"] for s in st if s["id"] == sid)
        add_event(data, "validated" if crit.get("status") == "met" else "progress",
                  f"Livraison : {crit['text']} → {label}", crit.get("ws"))


def cmd_tests(data, args):
    t = data["release"].setdefault("tests", {})
    commit = t.get("commit")
    for it in t.get("items", []):  # legacy status → result on the commit it was measured on
        if "status" in it:
            if it["status"] != "remaining" and not it.get("results"):
                it["results"] = [{"commit": commit, "status": it["status"], "t": t.get("updated")}]
            del it["status"]
    for k, v in pairs_of(args):
        if k.startswith("item:"):  # item:<exact name>=passed|failed|running|remaining
            if v not in ("passed", "failed", "running", "remaining"):
                sys.exit("item status must be passed, failed, running or remaining")
            it = next((i for i in t.setdefault("items", []) if i["name"] == k[5:]), None)
            if it is None:
                it = {"name": k[5:], "where": "emulator", "results": []}
                t["items"].append(it)
            res = [r for r in it.setdefault("results", []) if r.get("commit") != t.get("commit")]
            if v != "remaining":
                res.append({"commit": t.get("commit"), "status": v, "t": now_iso()})
            it["results"] = res[-12:]
        elif k == "same_code_as":
            t[k] = [x.strip() for x in v.split(",") if x.strip()]
        elif k == "commit" and v != t.get("commit"):
            t["commit"] = v
            t["same_code_as"] = []  # a new commit proves nothing until stated or replayed
        elif k not in ("commit",):
            t[k] = int(v) if v.isdigit() else v
    t["updated"] = now_iso()
    tv = tests_view(t)
    c = tv["current"]
    add_event(data, "tests", f"Tests sur {t.get('commit')} : {c['passed']} réussis, {c['failed']} échoués, "
                             f"{tv['to_replay']} à rejouer, {tv['never']} jamais passés")


def upsert(lst, key, value, make):
    item = next((x for x in lst if str(x.get(key)) == str(value)), None)
    if item is None:
        item = make()
        lst.append(item)
    return item


def cmd_problem(data, pid, args):
    p = upsert(data.setdefault("problems", []), "id", pid, lambda: {"id": pid, "since": now_iso()})
    old = p.get("state")
    for k, v in pairs_of(args):
        if k == "state" and v not in PROBLEM_STATES:
            sys.exit(f"state must be one of {list(PROBLEM_STATES)}")
        p[k] = v
    p["updated"] = now_iso()
    if p.get("state") != old:
        add_event(data, "blocked" if p.get("state") == "blocking_bug" else "progress",
                  f"{p.get('title', pid)} : {PROBLEM_STATES.get(p.get('state'), p.get('state'))}", p.get("ws"))


def cmd_agent(data, aid, args):
    a = upsert(data.setdefault("agents", []), "id", aid, lambda: {"id": aid})
    for k, v in pairs_of(args):
        if k == "ws":
            a[k] = [x for x in v.split(",") if x]
        elif k == "remaining":
            a[k] = int(v) if v.isdigit() else None
        else:
            a[k] = v
    a["updated"] = now_iso()


def cmd_action(data, ref, args):
    acts = data.setdefault("human_actions", [])
    if ref == "new":
        a = {"since": now_iso()}
        acts.append(a)
    else:
        a = acts[int(ref) - 1]
    for k, v in pairs_of(args):
        if k == "done":  # action <n> done=1 removes it
            acts.remove(a)
            add_event(data, "validated", f"Fait : {a.get('what')}", a.get("ws"))
            return
        if k == "priority" and v not in PRIORITIES:
            sys.exit(f"priority must be one of {list(PRIORITIES)}")
        a[k] = v


def migrate(data):
    """Idempotent: older files keep working; this only fills what the current format expects."""
    rel = data.get("release")
    if rel:
        t = rel.get("tests", {})
        for it in t.get("items", []):
            if "status" in it:
                if it["status"] != "remaining" and not it.get("results"):
                    it["results"] = [{"commit": t.get("commit"), "status": it["status"], "t": t.get("updated")}]
                del it["status"]
    for a in data.get("human_actions", []):
        a.setdefault("priority", "now")
    data.setdefault("problems", [])
    data.setdefault("agents", [])


OPS = ("set", "step", "criterion", "tests", "problem", "agent", "action", "backlog", "log", "migrate")


def apply_op(data, cmd, args):
    """One declaration, applied the same way by the CLI and by the NAS server (sys.exit on bad input)."""
    if cmd == "set":
        set_fields(data, args[0], args[1:])
    elif cmd in ("step", "criterion"):
        cmd_step(data, args[0], args[1:])
    elif cmd == "tests":
        cmd_tests(data, args)
    elif cmd == "problem":
        cmd_problem(data, args[0], args[1:])
    elif cmd == "agent":
        cmd_agent(data, args[0], args[1:])
    elif cmd == "action":
        cmd_action(data, args[0], args[1:])
    elif cmd == "backlog":
        data["release"].setdefault("backlog", []).append(
            {"title": args[0], "origin": now_iso()[:10], "ws": args[1] if len(args) > 1 else None})
    elif cmd == "log":
        add_event(data, args[0], args[1], args[2] if len(args) > 2 else None)
    elif cmd == "migrate":
        migrate(data)
    else:
        sys.exit(__doc__)
    data["updated"] = now_iso()


def push_op(cmd, args):
    """Also sends the declaration to the NAS when the live channel is configured: no commit needed to show it."""
    if not os.environ.get("VOLT_STATUS_INGEST"):
        return
    sys.path.insert(0, os.path.join(HERE, "agent"))
    import hook  # noqa: PLC0415
    os.makedirs(hook.RUN, exist_ok=True)
    try:
        if hook.tailnet_up():
            hook.send({"v": 1, "kind": "op", "session": "cli-" + os.environ.get("HOSTNAME", "?")[:40], "cmd": cmd,
                       "args": args, "remote": hook.git(os.getcwd(), "remote", "get-url", "origin")})
            print("envoyé au tableau de suivi (NAS)")
        else:
            print("canal vers le NAS indisponible : seulement le fichier local", file=sys.stderr)
    except Exception as err:  # noqa: BLE001
        print(f"canal vers le NAS : {err}", file=sys.stderr)


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    data = load()
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == "refresh":
        refresh(data)
    elif cmd in OPS:
        apply_op(data, cmd, args)
        push_op(cmd, args)
    elif cmd != "render":
        sys.exit(__doc__)
    if cmd != "render":
        save(data)
    render(data)
    r = view(data)["release"]
    if r:
        print(f"{r['name']} : étape {r['done']}/{r['total']}" + (f" ({r['current']['text']})" if r["current"] else ""))


if __name__ == "__main__":
    main()
