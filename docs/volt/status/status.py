#!/usr/bin/env python3
"""VoltNav project status: one JSON source, a Markdown page and an HTML dashboard.

Usage (from the repository root, Python 3.9+, no dependency):
  python3 docs/volt/status/status.py render              # rewrite PROJECT_STATUS.md and .html from the JSON
  python3 docs/volt/status/status.py refresh             # read PR, head commit and CI state from GitHub (gh CLI), then render
  python3 docs/volt/status/status.py set <id> key=value  # update one workstream, stamp last_activity, then render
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

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)  # docs/volt
JSON_PATH = os.path.join(ROOT, "PROJECT_STATUS.json")
MD_PATH = os.path.join(ROOT, "PROJECT_STATUS.md")
HTML_PATH = os.path.join(ROOT, "PROJECT_STATUS.html")
REPO = "GuillaumeDavid23/volt"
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


def subtask_progress(sub):
    level, target = sub["level"], sub.get("target", "car")
    if LEVELS.index(target) == 0:
        return 1.0
    return min(SCORES[level] / SCORES[target], 1.0)


def progress(ws):
    subs = ws.get("subtasks", [])
    if not subs:
        return 0.0
    total = sum(s.get("weight", 1) for s in subs)
    return sum(subtask_progress(s) * s.get("weight", 1) for s in subs) / total


def real_level(ws):
    """Lowest level among the started subtasks still short of their target (else among the finished ones).

    Subtasks not started yet are counted apart (todo_count), so one future item does not hide what is validated."""
    subs = [s for s in ws.get("subtasks", []) if s["level"] != "todo"]
    pending = [s for s in subs if subtask_progress(s) < 1]
    pool = pending or subs
    return min((s["level"] for s in pool), key=LEVELS.index) if pool else "todo"


def todo_count(ws):
    return sum(1 for s in ws.get("subtasks", []) if s["level"] == "todo")


def real_level_text(ws):
    n = todo_count(ws)
    return LABELS[real_level(ws)] + (f" ({n} à faire)" if n else "")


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


def pr_links(ws):
    return ", ".join(f"[#{n}](https://github.com/{REPO}/pull/{n})" for n in ws.get("pr", [])) or "—"


def render_md(data):
    out = []
    out.append("# Avancement de VoltNav\n")
    out.append(f"Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json`. Ne pas modifier à la main. "
               f"Dernière mise à jour : {data['updated']}. Tableau de bord : `PROJECT_STATUS.html`.\n")
    out.append(f"**Avancement global pondéré : {pct(global_progress(data))}** "
               f"(pondération = importance × complexité de chaque chantier).\n")
    out.append("Règle : une sous-tâche ne compte entièrement que lorsqu'elle atteint son niveau cible "
               "(téléphone ou voiture pour tout ce que voit le conducteur). Développé = 30 %, intégré = 45 %, "
               "testé automatiquement = 60 %, émulateur = 75 %, téléphone = 90 %, voiture = 100 % du niveau voiture.\n")
    out.append("| Chantier | Avancement | Validation réelle | État | Étape en cours | Compilation | PR | Dernière activité |")
    out.append("|---|---|---|---|---|---|---|---|")
    for ws in data["workstreams"]:
        b = ws.get("build", {})
        out.append(f"| {ws['name']} | {pct(progress(ws))} | {real_level_text(ws)} | "
                   f"{STATUS_LABELS.get(ws.get('status'), ws.get('status'))} | {ws.get('step', '')} | "
                   f"{BUILD_LABELS.get(b.get('state', 'unknown'), b.get('state'))} | {pr_links(ws)} | "
                   f"{ws.get('last_activity', '')[:16].replace('T', ' ')} |")
    out.append("")
    for ws in data["workstreams"]:
        b = ws.get("build", {})
        out.append(f"## {ws['name']} : {pct(progress(ws))}\n")
        out.append(f"- Fil : {ws.get('thread', '—')}. Importance {ws.get('importance')}, complexité {ws.get('complexity')}.")
        out.append(f"- Étape en cours : {ws.get('step', '—')}")
        out.append(f"- Prochaine action : {ws.get('next_action', '—')}")
        out.append(f"- Branche `{ws.get('branch', '—')}`, commit `{ws.get('commit', '—')}`, PR {pr_links(ws)}")
        run = b.get("run")
        run_txt = f" ([run {run}](https://github.com/{REPO}/actions/runs/{run}))" if run else ""
        out.append(f"- Compilation : {BUILD_LABELS.get(b.get('state', 'unknown'), b.get('state'))}{run_txt}")
        out.append(f"- Tests : {ws.get('tests', '—')}")
        out.append(f"- Blocages : {'; '.join(ws.get('blockers', [])) or 'aucun'}")
        out.append(f"- Dépendances : {'; '.join(ws.get('dependencies', [])) or 'aucune'}")
        out.append(f"- Dernière activité : {ws.get('last_activity', '—')}\n")
        out.append("| Sous-tâche | Niveau atteint | Niveau cible | Compte pour |")
        out.append("|---|---|---|---|")
        for s in ws.get("subtasks", []):
            mark = "✅" if subtask_progress(s) >= 1 else ("🟡" if s["level"] != "todo" else "⬜")
            out.append(f"| {mark} {s['name']} | {LABELS[s['level']]} | {LABELS[s.get('target', 'car')]} | "
                       f"{pct(subtask_progress(s))} |")
        out.append("")
    out.append("## Mettre à jour\n")
    out.append("Voir `docs/volt/status/README.md`.\n")
    return "\n".join(out)


CSS = """
:root{--bg:#0f1720;--card:#16212c;--ink:#e8eef3;--mute:#8ea0b0;--line:#26333f;--a:#2ec27e;--b:#f6c344;--c:#e66;--d:#4aa3ff}
@media (prefers-color-scheme: light){:root{--bg:#f4f6f8;--card:#fff;--ink:#14202b;--mute:#5b6b78;--line:#dde3e8;--b:#a26f00;--a:#1a8f5a}}
*{box-sizing:border-box}body{margin:0;font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--ink)}
main{max-width:1180px;margin:0 auto;padding:28px 20px 60px}h1{margin:0 0 4px;font-size:26px}.mute{color:var(--mute)}
.global{display:flex;gap:18px;align-items:center;margin:18px 0 26px;padding:18px 20px;background:var(--card);border:1px solid var(--line);border-radius:14px}
.big{font-size:40px;font-weight:700;min-width:110px}.bar{height:10px;border-radius:6px;background:var(--line);overflow:hidden;flex:1}
.bar>i{display:block;height:100%;background:linear-gradient(90deg,var(--d),var(--a))}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(340px,1fr));gap:16px}
.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:16px 18px}
.card h2{font-size:17px;margin:0 0 6px;display:flex;justify-content:space-between;gap:8px}
.pill{font-size:12px;padding:2px 8px;border-radius:999px;border:1px solid var(--line);white-space:nowrap}
.s-active{color:var(--d)}.s-blocked{color:var(--c)}.s-waiting{color:var(--b)}.s-done{color:var(--a)}
.row{display:flex;gap:10px;align-items:center;margin:8px 0}.row b{min-width:44px}
.levels{display:flex;gap:3px;margin:10px 0 4px}.levels span{flex:1;height:6px;border-radius:3px;background:var(--line)}
.levels span.on{background:var(--a)}.lv{font-size:12px;color:var(--mute)}
dl{display:grid;grid-template-columns:110px 1fr;gap:3px 10px;margin:10px 0 0;font-size:13px}dt{color:var(--mute)}dd{margin:0}
.subs{margin:10px 0 0;padding:0;list-style:none;font-size:13px}.subs li{display:flex;justify-content:space-between;gap:8px;padding:3px 0;border-top:1px solid var(--line)}
.ok{color:var(--a)}.part{color:var(--b)}.no{color:var(--mute)}.warn{color:var(--c)}a{color:var(--d)}
"""


def render_html(data):
    e = html.escape
    g = global_progress(data)
    cards = []
    for ws in data["workstreams"]:
        p = progress(ws)
        rl = real_level(ws)
        b = ws.get("build", {})
        bstate = b.get("state", "unknown")
        bcls = {"success": "ok", "failure": "warn", "running": "part", "cancelled": "part"}.get(bstate, "no")
        lv_on = LEVELS.index(rl)
        levels = "".join(f'<span class="{"on" if i <= lv_on and i > 0 else ""}" title="{e(LABELS[l])}"></span>'
                         for i, l in enumerate(LEVELS) if i > 0)
        prs = ", ".join(f'<a href="https://github.com/{REPO}/pull/{n}">#{n}</a>' for n in ws.get("pr", [])) or "—"
        run = b.get("run")
        run_html = f' · <a href="https://github.com/{REPO}/actions/runs/{run}">run</a>' if run else ""
        subs = []
        for s in ws.get("subtasks", []):
            sp = subtask_progress(s)
            cls = "ok" if sp >= 1 else ("part" if s["level"] != "todo" else "no")
            subs.append(f'<li><span class="{cls}">{e(s["name"])}</span><span class="lv">{e(LABELS[s["level"]])} → '
                        f'{e(LABELS[s.get("target", "car")])}</span></li>')
        blockers = "; ".join(ws.get("blockers", [])) or "aucun"
        st = ws.get("status", "active")
        cards.append(f"""<section class="card"><h2>{e(ws['name'])}<span class="pill s-{e(st)}">{e(STATUS_LABELS.get(st, st))}</span></h2>
<div class="row"><b>{pct(p)}</b><div class="bar"><i style="width:{p * 100:.0f}%"></i></div></div>
<div class="levels">{levels}</div><div class="lv">Validation réelle : {e(real_level_text(ws))}</div>
<dl><dt>Étape</dt><dd>{e(ws.get('step', '—'))}</dd><dt>Prochaine action</dt><dd>{e(ws.get('next_action', '—'))}</dd>
<dt>PR</dt><dd>{prs}</dd><dt>Commit</dt><dd><code>{e(ws.get('commit', '—'))}</code> · {e(ws.get('branch', '—'))}</dd>
<dt>Compilation</dt><dd class="{bcls}">{e(BUILD_LABELS.get(bstate, bstate))}{run_html}</dd><dt>Tests</dt><dd>{e(ws.get('tests', '—'))}</dd>
<dt>Blocages</dt><dd class="{'warn' if ws.get('blockers') else 'no'}">{e(blockers)}</dd><dt>Activité</dt><dd>{e(ws.get('last_activity', '—')[:16].replace('T', ' '))} UTC</dd></dl>
<ul class="subs">{''.join(subs)}</ul></section>""")
    return f"""<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Avancement de VoltNav</title><style>{CSS}</style></head><body><main>
<h1>Avancement de VoltNav</h1><div class="mute">Mis à jour le {e(data['updated'][:16].replace('T', ' '))} UTC · source <code>docs/volt/PROJECT_STATUS.json</code></div>
<div class="global"><div class="big">{pct(g)}</div><div style="flex:1"><div class="bar"><i style="width:{g * 100:.0f}%"></i></div>
<div class="mute" style="margin-top:6px">Avancement global pondéré (importance × complexité). Une sous-tâche ne compte en entier qu'à son niveau cible : téléphone ou voiture pour ce que voit le conducteur.</div></div></div>
<div class="grid">{''.join(cards)}</div>
<p class="mute">Barres de validation : développé · intégré · testé automatiquement · émulateur · téléphone · voiture.</p>
</main></body></html>
"""


def render(data):
    with open(MD_PATH, "w", encoding="utf-8") as f:
        f.write(render_md(data))
    with open(HTML_PATH, "w", encoding="utf-8") as f:
        f.write(render_html(data))


def gh(path):
    out = subprocess.run(["gh", "api", path], capture_output=True, text=True, check=True).stdout
    return json.loads(out)


def refresh(data):
    """Reads, for each workstream's last PR, its state, head commit and latest CI run. No AI involved."""
    cache = {}
    for ws in data["workstreams"]:
        if not ws.get("pr"):
            continue
        n = ws["pr"][-1]
        try:
            if n not in cache:
                cache[n] = gh(f"repos/{REPO}/pulls/{n}")
            pr = cache[n]
            sha = pr["head"]["sha"]
            if pr.get("merged_at"):
                ws["pr_state"] = "fusionnée"
            else:
                ws["pr_state"] = "brouillon" if pr.get("draft") else pr["state"]
            if not pr.get("merged_at"):
                ws["commit"] = sha[:8]
                ws["branch"] = pr["head"]["ref"]
            key = "runs:" + sha
            if key not in cache:
                cache[key] = gh(f"repos/{REPO}/actions/runs?head_sha={sha}")["workflow_runs"]
            runs = [r for r in cache[key] if r["name"] == WORKFLOW]
            if runs:
                r = max(runs, key=lambda x: x["created_at"])
                state = "running" if r["status"] != "completed" else r["conclusion"]
                ws["build"] = {"state": state, "run": r["id"]}
            else:
                ws["build"] = {"state": "none"}
        except (subprocess.CalledProcessError, KeyError, ValueError, IndexError) as err:
            print(f"refresh {ws['id']}: {err}", file=sys.stderr)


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
            if sub is None:
                ws["subtasks"].append({"name": name, "level": value, "target": "phone"})
            else:
                sub["level"] = value
        elif key in ("pr",):
            ws[key] = [int(x) for x in value.split(",") if x]
        elif key in ("blockers", "dependencies"):
            ws[key] = [x.strip() for x in value.split(";") if x.strip()]
        elif key in ("build_state", "build_run"):
            ws.setdefault("build", {})[key[6:]] = int(value) if key == "build_run" else value
        else:
            ws[key] = value
    ws["last_activity"] = now_iso()


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    data = load()
    cmd = sys.argv[1]
    if cmd == "refresh":
        refresh(data)
    elif cmd == "set":
        set_fields(data, sys.argv[2], sys.argv[3:])
    elif cmd != "render":
        sys.exit(__doc__)
    if cmd != "render":
        save(data)
    render(data)
    print(f"global {pct(global_progress(data))}; " +
          ", ".join(f"{w['id']} {pct(progress(w))}" for w in data["workstreams"]))


if __name__ == "__main__":
    main()
