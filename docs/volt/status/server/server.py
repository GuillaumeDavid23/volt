#!/usr/bin/env python3
"""Private status dashboard: syncs PROJECT_STATUS.json from GitHub every minute and serves the live page.

Standard library only. Reuses status.py (same rendering as PROJECT_STATUS.html). Read-only GitHub token kept on the
server; conditional requests (ETag) so unchanged data costs no rate limit; the last good state is kept on disk and
shown when GitHub is unreachable. No AI, no build: it only reads the REST API.
"""
import hashlib
import hmac
import html
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import status  # noqa: E402  (copied next to this file in the image)

CONFIG = os.environ.get("PROJECTS_FILE", "/config/projects.json")
DATA_DIR = os.environ.get("DATA_DIR", "/data")
INTERVAL = max(30, int(os.environ.get("SYNC_INTERVAL", "60")))
LISTEN = os.environ.get("LISTEN_HOST", "127.0.0.1")
PORT = int(os.environ.get("PORT", "8080"))
INGEST_PORT = int(os.environ.get("INGEST_PORT", "8081"))  # collector only (tailnet port 8443)
RATE_RESERVE = int(os.environ.get("RATE_RESERVE", "300"))  # requests left untouched for other tools
API = "https://api.github.com/"


def read_token():
    path = os.environ.get("GITHUB_TOKEN_FILE", "/run/secrets/github_token")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return f.read().strip()
    return os.environ.get("GITHUB_TOKEN", "").strip()


class RateLimited(Exception):
    pass


class GitHub:
    """GET-only client with an ETag cache: a 304 answer does not count against the rate limit."""

    def __init__(self, token):
        self.token = token
        self.cache = {}  # url -> (etag, body bytes)
        self.remaining = None
        self.reset_at = 0

    def get(self, path, raw=False):
        if self.remaining is not None and self.remaining < RATE_RESERVE and time.time() < self.reset_at:
            raise RateLimited(f"quota GitHub bas ({self.remaining}), reprise à {time.strftime('%H:%M', time.localtime(self.reset_at))}")
        url = API + path
        req = urllib.request.Request(url, headers={
            "Accept": "application/vnd.github.raw+json" if raw else "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "project-status-dashboard",
        })
        if self.token:
            req.add_header("Authorization", f"Bearer {self.token}")
        cached = self.cache.get(url)
        if cached:
            req.add_header("If-None-Match", cached[0])
        try:
            with urllib.request.urlopen(req, timeout=20) as resp:
                self._rate(resp.headers)
                body = resp.read()
                if resp.headers.get("ETag"):
                    self.cache[url] = (resp.headers["ETag"], body)
        except urllib.error.HTTPError as err:
            self._rate(err.headers)
            if err.code == 304 and cached:
                body = cached[1]
            else:
                raise OSError(f"GitHub {err.code} sur {path}") from None
        return body if raw else json.loads(body)

    def _rate(self, headers):
        if headers and headers.get("X-RateLimit-Remaining") is not None:
            self.remaining = int(headers["X-RateLimit-Remaining"])
            self.reset_at = int(headers.get("X-RateLimit-Reset", "0"))


class Project:
    def __init__(self, cfg):
        self.id = cfg["id"]
        self.cfg = cfg
        self.lock = threading.Lock()
        self.decl_lock = threading.Lock()
        self.decl = None
        self.data = None
        self.view = ""
        self.html = ""
        self.version = ""
        self.last_ok = None
        self.last_attempt = None
        self.error = None
        self.load()

    @property
    def state_file(self):
        return os.path.join(DATA_DIR, f"{self.id}.json")

    def load(self):
        try:
            with open(self.state_file, encoding="utf-8") as f:
                saved = json.load(f)
            self.publish(saved["data"], saved.get("last_ok"))
        except (OSError, ValueError, KeyError):
            pass

    def publish(self, data, last_ok):
        if data is None:
            return
        shown = {**data, "_live": LIVE_STORE.snapshot(self.cfg.get("repo")) if LIVE_STORE else None}
        view = json.dumps(status.view_checked(shown, LIVE), ensure_ascii=False)
        page = status.render_html(shown, LIVE)
        with self.lock:
            self.data, self.view, self.html, self.last_ok = data, view, page, last_ok
            self.version = hashlib.sha1(view.encode()).hexdigest()[:12]

    def republish_soon(self):
        """Live events change the page at once; at most one recomputation per second."""
        now = time.time()
        if now - getattr(self, "_last_pub", 0) < 1:
            if not getattr(self, "_pending", False):
                self._pending = True
                threading.Timer(1.0, self._republish).start()
            return
        self._republish()

    def _republish(self):
        self._pending = False
        self._last_pub = time.time()
        with self.lock:
            data, last_ok = self.data, self.last_ok
        self.publish(data, last_ok)

    @property
    def decl_file(self):
        return os.path.join(DATA_DIR, f"{self.id}-declarations.json")

    def declarations(self, gh, repo):
        """With the live channel on, the NAS keeps the one declarations document: seeded once from Git, then
        changed only by the threads' `status.py` commands sent over the tailnet (no commit, no divergent copies).
        Without it, the freshest Git copy is used as before."""
        if not self.nas_mode:
            return self.freshest(gh, repo)
        with self.decl_lock:
            if self.decl is None:
                try:
                    with open(self.decl_file, encoding="utf-8") as f:
                        self.decl = json.load(f)
                except (OSError, ValueError):
                    self.decl = self.freshest(gh, repo)
                    self.decl["_source"] = {"ref": "NAS (amorcé depuis " + self.decl["_source"]["ref"] + ")"}
                    self.save_decl()
            data = json.loads(json.dumps(self.decl))
        data["_source"] = {"ref": "NAS (déclarations en direct)", "updated": data.get("updated")}
        return data

    def save_decl(self):
        os.makedirs(DATA_DIR, exist_ok=True)
        tmp = self.decl_file + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self.decl, f, ensure_ascii=False, indent=1)
        os.replace(tmp, self.decl_file)

    @property
    def nas_mode(self):
        """Declarations kept on the NAS: switched on per project ("declarations": "nas" in projects.json) once
        the threads send their status.py commands over the tailnet; until then Git stays the source."""
        return bool(INGEST_TOKEN) and self.cfg.get("declarations") == "nas"

    def apply_op(self, cmd, args):
        if not self.nas_mode:
            return  # Git is still the source: the command is only journaled
        if cmd not in status.OPS or not isinstance(args, list) or not all(isinstance(a, str) for a in args):
            raise ValueError("commande refusée")
        with self.decl_lock:
            if self.decl is None:
                raise ValueError("déclarations pas encore amorcées, réessayer dans une minute")
            work = json.loads(json.dumps(self.decl))
            try:
                status.apply_op(work, cmd, args)
            except SystemExit as err:
                raise ValueError(str(err)[:300]) from None
            self.decl = work
            self.save_decl()
            quick = json.loads(json.dumps(work))
        with self.lock:
            last, last_ok = self.data or {}, self.last_ok
        for k in ("github", "activity", "repo"):  # GitHub facts of the last sync, until the next one
            if k in last:
                quick[k] = last[k]
        auto = {w["id"]: w for w in last.get("workstreams", [])}
        for w in quick.get("workstreams", []):
            for k in ("pr_state", "code", "build", "commit", "branch", "refreshed"):
                if k in auto.get(w["id"], {}):
                    w[k] = auto[w["id"]][k]
        quick["_source"] = {"ref": "NAS (déclarations en direct)", "updated": quick.get("updated")}
        self.publish(quick, last_ok)
        threading.Thread(target=self.sync, args=(GH,), daemon=True).start()

    def sync(self, gh):
        self.last_attempt = status.now_iso()
        repo = self.cfg["repo"]
        try:
            data = self.declarations(gh, repo)
            data.setdefault("repo", repo)
            errors = status.refresh(data, fetch=gh.get)
            now = status.now_iso()
            self.publish(data, now)
            self.error = "; ".join(errors) or None
            os.makedirs(DATA_DIR, exist_ok=True)
            tmp = self.state_file + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump({"data": data, "last_ok": now}, f, ensure_ascii=False)
            os.replace(tmp, self.state_file)
        except (OSError, ValueError, RateLimited) as err:
            self.error = str(err)  # keep the last good state on screen
            print(f"[{self.id}] {err}", file=sys.stderr)

    def refs(self, gh, repo):
        """Branches that may hold the status file: the configured ones, then the protected ones (integration
        branches only receive merged work, so their copies never carry a stale branch's view). Open PR branches
        are not followed by default: each carries its own, possibly outdated, copy."""
        refs = [self.cfg.get("ref", "main")] + list(self.cfg.get("refs", []))
        if self.cfg.get("follow_protected", True):
            refs += [b["name"] for b in gh.get(f"repos/{repo}/branches?protected=true&per_page=100")]
        if self.cfg.get("follow_open_prs", False):
            for pr in gh.get(f"repos/{repo}/pulls?state=open&per_page=50"):
                if (pr.get("head", {}).get("repo") or {}).get("full_name") == repo:
                    refs.append(pr["head"]["ref"])
        return list(dict.fromkeys(refs))

    def freshest(self, gh, repo):
        """The most recently updated copy of the status file among the branches (its own `updated` field)."""
        path = self.cfg.get("path", "docs/volt/PROJECT_STATUS.json")
        best = None
        for ref in self.refs(gh, repo):
            try:
                data = json.loads(gh.get(f"repos/{repo}/contents/{path}?ref={urllib.parse.quote(ref, safe='')}",
                                         raw=True))
            except (OSError, ValueError):
                continue  # branch without the file (404) or unreadable copy
            if best is None or data.get("updated", "") > best.get("updated", ""):
                best = data
                best["_source"] = {"ref": ref, "updated": data.get("updated")}
        if best is None:
            raise OSError("fichier de suivi introuvable sur les branches suivies")
        return best

    def state(self, gh):
        return {"version": self.version, "last_ok": self.last_ok, "last_attempt": self.last_attempt,
                "live_latest": LIVE_STORE.snapshot(None)["latest"] if LIVE_STORE else None,
                "error": self.error, "interval": INTERVAL, "rate_remaining": gh.remaining}


INGEST_MAX = 16 * 1024
LIVE_KEEP_S = 24 * 3600  # sessions silent for longer leave the page (the journal keeps them)


def read_secret(env, default):
    path = os.environ.get(env, default)
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return f.read().strip()
    return ""


def parse_checklist(text):
    lines = [ln.strip() for ln in (text or "").splitlines() if ln.strip()]
    title = next((ln for ln in lines if ln[0] not in "✓✱○"), None)
    done = [ln[1:].strip() for ln in lines if ln.startswith("✓")]
    cur = [ln[1:].strip() for ln in lines if ln.startswith("✱")]
    todo = [ln[1:].strip() for ln in lines if ln.startswith("○")]
    return {"title": title, "task": cur[0] if cur else (todo[0] if todo else None), "done": len(done),
            "remaining": len(cur) + len(todo), "steps": [["done", x] for x in done] + [["doing", x] for x in cur]
            + [["todo", x] for x in todo]}


class Live:
    """What the agents' hooks report (tailnet only, token checked). Nothing here is ever written to Git."""

    def __init__(self):
        self.lock = threading.Lock()
        self.agents = {}
        self.path = os.path.join(DATA_DIR, "agents.json")
        try:
            with open(self.path, encoding="utf-8") as f:
                self.agents = json.load(f)
        except (OSError, ValueError):
            pass

    def ingest(self, ev):
        sid, kind = str(ev.get("session", ""))[:64], str(ev.get("kind", ""))[:20]
        if ev.get("agent_id"):  # a subagent inside a session is tracked on its own line
            sid = f"{sid}:{str(ev['agent_id'])[:32]}"
        if not sid or not kind:
            raise ValueError("session et kind requis")
        t = status.now_iso()
        if kind == "op":  # a declaration: journaled, applied to the document, not an agent of its own
            self.journal(t, sid, kind, ev)
            return
        sent = ev.get("t") if isinstance(ev.get("t"), (int, float)) else None
        with self.lock:
            a = self.agents.setdefault(sid, {"first": t, "events": []})
            if sent is not None and sent < a.get("sent", 0):  # late event: journaled, never overwrites newer state
                stale = True
            else:
                stale = False
                if sent is not None:
                    a["sent"] = sent
        if stale:
            self.journal(t, sid, kind + ":late", ev)
            return
        with self.lock:
            a["t"] = t
            if ev.get("agent_type"):
                a["agent_type"] = str(ev["agent_type"])[:40]
            if ev.get("branch"):
                a["branch"] = str(ev["branch"])[:120]
            if ev.get("remote"):
                a["remote"] = str(ev["remote"])[-120:]
            text = (ev.get("text") or "")
            if kind == "checklist":
                a.update(parse_checklist(text))
                a["checklist_t"] = t
            elif kind == "reply":
                a["last_result"], a["last_result_t"] = text[:600], t
            elif kind == "decision":
                a["decision"], a["decision_t"] = text[:300], t
            elif kind == "decision_closed" or (kind == "wake" and text == "decision-chosen"):
                a.pop("decision", None)
            elif kind == "title":
                a["thread_title"] = text[:120]
            a["status"] = {"idle": "waiting", "end": "done"}.get(kind, "working")
            a["last_kind"], a["last_tool"] = kind, (text[:60] if kind == "tool" else a.get("last_tool"))
            a["events"] = (a["events"] + [{"t": t, "kind": kind, "text": (text or "")[:160]}])[-30:]
            self.save_locked()
        self.journal(t, sid, kind, ev)

    def journal(self, t, sid, kind, ev):
        """Structured log, one JSON line per event and one file per day (kept on the NAS, never in Git)."""
        os.makedirs(os.path.join(DATA_DIR, "journal"), exist_ok=True)
        with open(os.path.join(DATA_DIR, "journal", t[:10] + ".jsonl"), "a", encoding="utf-8") as f:
            f.write(json.dumps({"t": t, "session": sid, "kind": kind, "text": (ev.get("text") or "")[:600],
                                "branch": ev.get("branch")}, ensure_ascii=False) + "\n")

    def save_locked(self):
        tmp = self.path + ".tmp"
        os.makedirs(DATA_DIR, exist_ok=True)
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self.agents, f, ensure_ascii=False)
        os.replace(tmp, self.path)

    def snapshot(self, repo):
        now = time.time()
        with self.lock:
            out = {}
            for sid, a in self.agents.items():
                ts = status.parse_ts(a.get("t"))
                if ts and now - ts.timestamp() > LIVE_KEEP_S:
                    continue
                if a.get("remote") and repo and repo.lower() not in a["remote"].lower():
                    continue
                title = a.get("thread_title") or a.get("title")
                out[sid] = {**a, "title": title}
            latest = max((a["t"] for a in self.agents.values() if a.get("t")), default=None)
        return {"enabled": bool(INGEST_TOKEN), "agents": out, "latest": latest}


INGEST_TOKEN = read_secret("INGEST_TOKEN_FILE", "/run/secrets/ingest_token")

LIVE = {"state": "state", "view": "view.json"}  # relative to /p/<id>/


def page(project):
    with project.lock:
        body = project.html
    if not body:
        return (f"<!DOCTYPE html><meta charset=utf-8><meta http-equiv=refresh content=10><p>Première synchronisation "
                f"de {html.escape(project.cfg.get('name', project.id))} en cours… {html.escape(project.error or '')}</p>")
    return body


def index(projects):
    rows = "".join(f'<li><a href="/p/{html.escape(p.id)}/">{html.escape(p.cfg.get("name", p.id))}</a></li>'
                   for p in projects.values())
    return (f'<!DOCTYPE html><html lang="fr"><meta charset="utf-8"><meta name="viewport" '
            f'content="width=device-width,initial-scale=1"><title>Projets</title><body style="font:16px system-ui;'
            f'margin:40px"><h1>Projets</h1><ul>{rows}</ul></body></html>')


LIVE_STORE = None
GH = None


def make_handler(projects, gh, collector=False):
    """collector=False: dashboard (GET only). collector=True: POST /ingest only, on its own port, so the agents'
    tailnet grant opens the collector and nothing else, not even the dashboard."""
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):  # noqa: N802
            if not collector or self.path.split("?")[0] != "/ingest" or not INGEST_TOKEN:
                return self.send(404, "introuvable", "text/plain")
            auth = self.headers.get("Authorization", "")
            if not hmac.compare_digest(auth.encode(), ("Bearer " + INGEST_TOKEN).encode()):
                return self.send(401, "jeton refusé", "text/plain")
            size = int(self.headers.get("Content-Length") or 0)
            if size <= 0 or size > INGEST_MAX:
                return self.send(413, "trop grand", "text/plain")
            try:
                ev = json.loads(self.rfile.read(size))
                if ev.get("kind") == "op":
                    remote = str(ev.get("remote") or "").lower()
                    target = next((p for p in projects.values() if p.cfg["repo"].lower() in remote),
                                  next(iter(projects.values())))
                    target.apply_op(ev.get("cmd"), ev.get("args"))
                LIVE_STORE.ingest({**ev, "text": " ".join([ev.get("cmd", "")] + list(ev.get("args") or []))[:600]}
                                  if ev.get("kind") == "op" else ev)
            except (ValueError, TypeError, AttributeError) as err:
                return self.send(400, str(err), "text/plain")
            for p in projects.values():
                p.republish_soon()
            return self.send(204, b"", "text/plain")

        def send(self, code, body, ctype="text/html; charset=utf-8"):
            data = body.encode() if isinstance(body, str) else body
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):  # noqa: N802
            path = self.path.split("?")[0]
            if collector:
                return self.send(404, "introuvable", "text/plain")
            if path == "/healthz":
                return self.send(200, "ok", "text/plain")
            if path == "/":
                if len(projects) == 1:
                    self.send_response(302)
                    self.send_header("Location", f"/p/{next(iter(projects))}/")
                    self.end_headers()
                    return None
                return self.send(200, index(projects))
            parts = [p for p in path.split("/") if p]
            if len(parts) >= 2 and parts[0] == "p" and parts[1] in projects:
                project = projects[parts[1]]
                if len(parts) == 2:
                    if not path.endswith("/"):
                        self.send_response(301)
                        self.send_header("Location", path + "/")
                        self.end_headers()
                        return None
                    return self.send(200, page(project))
                if parts[2:] == ["state"]:
                    return self.send(200, json.dumps(project.state(gh)), "application/json")
                if parts[2:] == ["view.json"] and project.view:
                    return self.send(200, project.view, "application/json")
                if parts[2:] == ["status.json"] and project.data:
                    return self.send(200, json.dumps(project.data, ensure_ascii=False), "application/json")
            return self.send(404, "introuvable", "text/plain")

        def log_message(self, fmt, *args):
            pass

    return Handler


def main():
    global LIVE_STORE
    LIVE_STORE = Live()
    with open(CONFIG, encoding="utf-8") as f:
        projects = {c["id"]: Project(c) for c in json.load(f)}
    global GH
    gh = GH = GitHub(read_token())
    if not gh.token:
        print("Aucun jeton GitHub : un dépôt privé restera inaccessible.", file=sys.stderr)

    def loop():
        while True:
            start = time.time()
            for p in projects.values():
                p.sync(gh)
            time.sleep(max(5, INTERVAL - (time.time() - start)))

    threading.Thread(target=loop, daemon=True).start()
    print(f"Tableau de bord sur http://{LISTEN}:{PORT} ({len(projects)} projet(s), toutes les {INTERVAL} s)")
    if INGEST_TOKEN:
        collector = ThreadingHTTPServer((LISTEN, INGEST_PORT), make_handler(projects, gh, collector=True))
        threading.Thread(target=collector.serve_forever, daemon=True).start()
        print(f"Collecteur des agents sur http://{LISTEN}:{INGEST_PORT}/ingest")
    ThreadingHTTPServer((LISTEN, PORT), make_handler(projects, gh)).serve_forever()


if __name__ == "__main__":
    main()
