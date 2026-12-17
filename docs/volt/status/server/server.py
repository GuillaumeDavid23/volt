#!/usr/bin/env python3
"""Private status dashboard: syncs PROJECT_STATUS.json from GitHub every minute and serves the live page.

Standard library only. Reuses status.py (same rendering as PROJECT_STATUS.html). Read-only GitHub token kept on the
server; conditional requests (ETag) so unchanged data costs no rate limit; the last good state is kept on disk and
shown when GitHub is unreachable. No AI, no build: it only reads the REST API.
"""
import hashlib
import html
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import status  # noqa: E402  (copied next to this file in the image)

CONFIG = os.environ.get("PROJECTS_FILE", "/config/projects.json")
DATA_DIR = os.environ.get("DATA_DIR", "/data")
INTERVAL = max(30, int(os.environ.get("SYNC_INTERVAL", "60")))
LISTEN = os.environ.get("LISTEN_HOST", "127.0.0.1")
PORT = int(os.environ.get("PORT", "8080"))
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
        self.data = None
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
        page = status.render_html(data)
        with self.lock:
            self.data, self.html, self.last_ok = data, page, last_ok
            self.version = hashlib.sha1(page.encode()).hexdigest()[:12]

    def sync(self, gh):
        self.last_attempt = status.now_iso()
        repo, ref = self.cfg["repo"], self.cfg.get("ref", "main")
        path = self.cfg.get("path", "docs/volt/PROJECT_STATUS.json")
        try:
            data = json.loads(gh.get(f"repos/{repo}/contents/{path}?ref={ref}", raw=True))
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

    def state(self, gh):
        return {"version": self.version, "last_ok": self.last_ok, "last_attempt": self.last_attempt,
                "error": self.error, "interval": INTERVAL, "rate_remaining": gh.remaining}


BANNER_CSS = """
.sync{margin:8px 0 0;font-size:13px;color:var(--mute)}.sync .err{margin-left:8px}
.dot{width:9px;height:9px;border-radius:50%;background:var(--a);display:inline-block;margin-right:7px}.sync.stale .dot{background:var(--b)}
.sync.down .dot{background:var(--c)}.sync .err{color:var(--c)}
"""

SCRIPT = """<script>
(() => {
  const base = location.pathname.replace(/\\/?$/, "/");
  let version = document.body.dataset.version, lastOk = document.body.dataset.lastOk, info = {};
  const fmt = t => t ? new Date(t).toLocaleString("fr-FR", {timeZone: "Europe/Paris", day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit"}) : "jamais";
  const ago = t => { if (!t) return ""; const s = Math.round((Date.now() - new Date(t)) / 1000); return s < 60 ? `il y a ${s} s` : `il y a ${Math.round(s / 60)} min`; };
  function paint() {
    const el = document.getElementById("sync"); if (!el) return;
    const age = lastOk ? (Date.now() - new Date(lastOk)) / 1000 : Infinity;
    el.className = "sync" + (info.unreachable ? " down" : (info.error || age > 3 * (info.interval || 60)) ? " stale" : "");
    el.querySelector(".when").textContent = `Dernière synchronisation GitHub : ${fmt(lastOk)} (${ago(lastOk)})`;
    const err = info.unreachable ? "Tableau injoignable, dernier état affiché" : (info.error ? `Erreur : ${info.error} (dernier état conservé)` : "");
    el.querySelector(".err").textContent = err;
  }
  async function poll() {
    try {
      const r = await fetch(base + "state", {cache: "no-store"}); info = await r.json(); lastOk = info.last_ok;
      if (info.version && info.version !== version) {
        const open = [...document.querySelectorAll("details")].map(d => d.open);
        const page = await (await fetch(base, {cache: "no-store"})).text();
        const doc = new DOMParser().parseFromString(page, "text/html");
        document.querySelector("main").replaceWith(doc.querySelector("main"));
        document.querySelectorAll("details").forEach((d, i) => { if (open[i]) d.open = true; });
        version = info.version;
      }
    } catch (e) { info = {...info, unreachable: true}; }
    paint();
  }
  setInterval(poll, 15000); setInterval(paint, 1000); poll();
})();
</script>"""


def page(project):
    e = html.escape
    with project.lock:
        body = project.html
        version, last_ok = project.version, project.last_ok or ""
    if not body:
        return (f"<!DOCTYPE html><meta charset=utf-8><meta http-equiv=refresh content=10><p>Première synchronisation "
                f"de {e(project.cfg.get('name', project.id))} en cours… {e(project.error or '')}</p>")
    banner = ('<div id="sync" class="sync"><span class="dot"></span><span class="when"></span>'
              '<span class="err"></span></div>')
    body = body.replace("</style>", BANNER_CSS + "</style>", 1)
    body = body.replace("<body>", f'<body data-version="{e(version)}" data-last-ok="{e(last_ok)}">', 1)
    body = body.replace("</h1>", "</h1>" + banner, 1)
    return body.replace("</body>", SCRIPT + "</body>", 1)


def index(projects):
    rows = "".join(f'<li><a href="/p/{html.escape(p.id)}/">{html.escape(p.cfg.get("name", p.id))}</a></li>'
                   for p in projects.values())
    return (f'<!DOCTYPE html><html lang="fr"><meta charset="utf-8"><meta name="viewport" '
            f'content="width=device-width,initial-scale=1"><title>Projets</title><body style="font:16px system-ui;'
            f'margin:40px"><h1>Projets</h1><ul>{rows}</ul></body></html>')


def make_handler(projects, gh):
    class Handler(BaseHTTPRequestHandler):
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
                if parts[2:] == ["status.json"] and project.data:
                    return self.send(200, json.dumps(project.data, ensure_ascii=False), "application/json")
            return self.send(404, "introuvable", "text/plain")

        def log_message(self, fmt, *args):
            pass

    return Handler


def main():
    with open(CONFIG, encoding="utf-8") as f:
        projects = {c["id"]: Project(c) for c in json.load(f)}
    gh = GitHub(read_token())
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
    ThreadingHTTPServer((LISTEN, PORT), make_handler(projects, gh)).serve_forever()


if __name__ == "__main__":
    main()
