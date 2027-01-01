"""Dress rehearsal of the switch (docs/volt/TESTERS.md §9) with the real compose files, images and Caddy, never on the VPS.

  python3 rehearsal.py OLD_CHECKOUT SITE_IMAGE

OLD_CHECKOUT: worktree of the version now on the VPS; SITE_IMAGE: the built website. Refuses to run where VoltNav containers
already exist. Plays: old state, telemetry upgrade, testers service, site, a tester's whole life, every erasure, a restored
backup, then the way back. Every name and figure is made up.
"""

import base64
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
import codes  # noqa: E402

NET, PORT = "voltnav-rehearsal", 18088
URL = "http://127.0.0.1:%d" % PORT
NAMES = ("voltnav-telemetry", "voltnav-testers", "voltnav-site", "rehearsal-caddy")
CADDY = "mirror.gcr.io/library/caddy:2-alpine"
NAME, MAIL, NOTE = "Zygomar", "zygomar@example.org", "phrase-du-signalement"
PASSWORD = "correct horse battery"
bad = []


def sh(*cmd, cwd=None, stdin=None, env=None):
    r = subprocess.run(cmd, cwd=cwd, input=stdin, capture_output=True, text=True, env={**os.environ, **(env or {})})
    if r.returncode:
        raise SystemExit("%s\n%s%s" % (" ".join(cmd), r.stdout, r.stderr))
    return r.stdout


def ok(what, good, seen=""):
    print("%s %s%s" % ("ok  " if good else "FAIL", what, "" if good else ": %s" % (seen,)))
    if not good:
        bad.append(what)


def call(method, path, body=None, headers=None):
    """(status, JSON or text, headers) through Caddy, as a phone or a browser would."""
    data = None if body is None else json.dumps(body).encode()
    rq = urllib.request.Request(URL + path, data, {"Content-Type": "application/json", **(headers or {})}, method=method)
    try:
        r = urllib.request.build_opener(urllib.request.ProxyHandler({})).open(rq, timeout=15)
    except urllib.error.HTTPError as e:
        r = e
    raw = r.read().decode("utf-8", "replace")
    try:
        return r.status, json.loads(raw), r.headers
    except ValueError:
        return r.status, raw, r.headers


def basic(e):
    return {"Authorization": "Basic " + base64.b64encode(("%s:%s" % (e["device"], e["key"])).encode()).decode()}


def bearer(token):
    return {"Authorization": "Bearer " + token}


def event(sid, seq, etype, **f):
    return {"id": "%s:%d" % (sid, seq), "sid": sid, "seq": seq, "t": int(time.time() * 1000), "type": etype, "f": f}


def healthy(name):
    for _ in range(60):
        if subprocess.run(["docker", "exec", name, "wget", "-q", "-O-", "http://127.0.0.1:%s/healthz" % ("8090" if "tele" in name else "8091")],
                          capture_output=True).returncode == 0:
            return
        time.sleep(0.5)
    raise SystemExit(name + " never answered\n" + sh("docker", "logs", name))


def manage(container, *args, stdin=None):
    return sh("docker", "exec", "-i", container, "python3", "manage.py", *args, stdin=stdin)


def token(out):
    return max(re.findall(r"[\w.:-]{20,}", out), key=len)


def traces(folder, *words):
    """Files under a data folder that still hold one of the words, free pages and journals included."""
    found = []
    for base, _, files in os.walk(folder):
        for f in files:
            with open(os.path.join(base, f), "rb") as h:
                raw = h.read()
            found += ["%s in %s" % (w, f) for w in words if w.encode() in raw]
    return found


def main(old, site):
    if set(sh("docker", "ps", "-a", "--format", "{{.Names}}").split()) & set(NAMES):
        raise SystemExit("VoltNav containers exist here: this rehearsal runs only on an empty Docker")
    d = tempfile.mkdtemp(prefix="rehearsal-")
    tel, tst, conf = (os.path.join(d, x) for x in ("telemetry", "testers", "caddy"))
    env = {"CADDY_NETWORK": NET, "TEL_UID": "997", "TEL_GID": "986"}
    compose = ["docker", "compose", "-f"]
    here_env = {"TEL_DIR": tel, "TST_DIR": tst, "KEEP_DIR": os.path.join(d, "keep"), "CADDY_CONTAINER": "rehearsal-caddy",
                "CADDY_FILE": os.path.join(conf, "Caddyfile"), "CADDY_INSIDE": "/etc/caddy", "CRON_FILE": os.path.join(d, "cron")}

    def switch(step):
        """The very script of the VPS; its lines are shown."""
        r = subprocess.run([os.path.join(HERE, "switch.sh"), step], capture_output=True, text=True, env={**os.environ, **here_env})
        print("".join("     %s\n" % x for x in (r.stdout + r.stderr).splitlines()), end="")
        ok("switch.sh " + step, r.returncode == 0)
    try:
        sh("docker", "network", "create", NET)
        # 1. What runs today: old telemetry, today's phone, site, shared password.
        shutil.copytree(os.path.join(old, "tools/volt/telemetry"), tel)
        data = os.path.join(tel, "deploy", "telemetry-data")
        os.makedirs(data)
        os.chown(data, 997, 986)
        with open(os.path.join(tel, "deploy", ".env"), "w", encoding="utf-8") as f:
            f.write("".join("%s=%s\n" % kv for kv in env.items()))
        sh(*compose, "compose.public.yaml", "-p", "vtel", "up", "-d", "--build", cwd=os.path.join(tel, "deploy"), env=env)
        healthy("voltnav-telemetry")
        today = token(manage("voltnav-telemetry", "add-device", "today"))
        os.makedirs(conf)
        hashed = sh("docker", "run", "--rm", CADDY, "caddy", "hash-password", "--plaintext", "shared").strip()
        with open(os.path.join(HERE, "../../telemetry/deploy/voltnav-telemetry.caddy"), encoding="utf-8") as f:
            block = f.read()
        block = block.replace("volt.hexoria.fr {", ":8080 {").replace('respond "VoltNav" 200', "reverse_proxy voltnav-site:8080")
        private = "\thandle /updates/* {\n\t\tbasic_auth {\n\t\t\tphone %s\n\t\t}\n\t\trespond \"apk\" 200\n\t}\n" % hashed
        private += "\timport /etc/caddy/voltnav-data.inc\n"
        before = block.replace("\thandle {\n", private + "\thandle {\n")
        packs = ("@voltdata path /catalog.json /packs/* /traffic/*\nhandle @voltdata {\n\tbasic_auth {\n\t\tphone %s\n\t}\n"
                 "\trespond \"pack\" 200\n}\n") % hashed
        with open(os.path.join(conf, "voltnav-data.inc"), "w", encoding="utf-8") as f:
            f.write(packs)

        with open(os.path.join(conf, "Caddyfile"), "w", encoding="utf-8") as f:
            f.write(before)
        sh("docker", "run", "-d", "--name", "voltnav-site", "--network", NET, "--read-only", "--tmpfs", "/tmp", site)
        sh("docker", "run", "-d", "--name", "rehearsal-caddy", "--network", NET, "-p", "127.0.0.1:%d:8080" % PORT, "-v", conf + ":/etc/caddy", CADDY)
        time.sleep(2)
        born = sh("docker", "inspect", "-f", "{{.State.StartedAt}}", "rehearsal-caddy")

        def unchanged(when):
            seq = int(time.time() * 1000) % 10 ** 9
            s, r, _ = call("POST", "/telemetrie/v1/ingest", {"schema": 1, "events": [event("today", seq, "route_built", outcome="ready")]}, bearer(today))
            ok(when + ": today's phone still sends", s == 200 and r["accepted"] == 1, (s, r))
            shared = {"Authorization": "Basic " + base64.b64encode(b"phone:shared").decode()}
            ok(when + ": shared password still opens /updates", (call("GET", "/updates/x", headers=shared)[0], call("GET", "/updates/x")[0]) == (200, 401))
            ok(when + ": site answers", call("GET", "/")[0] == 200)

        unchanged("before")
        # 2. Telemetry upgrade on the same data, after a copy of it.
        switch("telemetry")
        unchanged("telemetry upgraded")
        # 3. Testers service.
        switch("testers")
        tdata = os.path.join(tst, "deploy", "testers-data")
        ok("closed until opened", call("GET", "/testeurs/api/v1/me")[0] != 401)
        switch("check")
        # A later version, as on 23/12: same steps again, the first copy untouched.
        switch("telemetry")
        with open(os.path.join(old, "tools/volt/telemetry/server.py"), encoding="utf-8") as f, \
                open(os.path.join(d, "keep", "telemetry", "server.py"), encoding="utf-8") as g:
            ok("the copy is still the version from before the testers", f.read() == g.read())
        switch("testers")
        switch("check")
        secret = re.search(r"\n  ([A-Z2-7]{16,})\n", manage("voltnav-testers", "set-admin", "guillaume", stdin="%s\n%s\n" % (PASSWORD, PASSWORD))).group(1)
        switch("open")
        unchanged("testers opened")
        ok("internal door closed from outside", call("GET", "/testeurs/internal/auth")[0] == 404)
        ok("back office asks for a login", call("GET", "/testeurs/admin/api/overview")[0] == 401)
        for page in ("/testeurs", "/invitation", "/testeurs-confidentialite", "/suppression-donnees", "/confidentialite", "/cgu"):
            ok("site page " + page, call("GET", page)[0] == 200, call("GET", page)[0])

        switch("private")
        unchanged("private files opened to the invited")
        # 4. A tester's life.
        s, r, h = call("POST", "/testeurs/admin/api/login", {"login": "guillaume", "password": PASSWORD, "otp": codes.totp(secret, int(time.time()) // 30)})
        ok("back office login", s == 200, (s, r))
        admin = {"Cookie": (h["Set-Cookie"] or "").split(";")[0], "X-CSRF": (r or {}).get("csrf", "")}

        def joined():
            s, r, _ = call("POST", "/testeurs/admin/api/invitations", {"label": NAME}, admin)
            ok("invitation made", s == 200 and "/invitation#" in r.get("link", ""), (s, r))
            body = {"code": r["code"], "install_id": str(uuid.uuid4()), "username": NAME, "email": MAIL, "platform": "android", "version_code": 1}
            ok("refused under 15", call("POST", "/testeurs/api/v1/enroll", body)[1] == {"error": "age_required"})
            nameless = {k: v for k, v in body.items() if k != "username"}
            ok("refused without a user name", call("POST", "/testeurs/api/v1/enroll", {**nameless, "age_15": True})[1] == {"error": "username_required"})
            s, e, _ = call("POST", "/testeurs/api/v1/enroll", {**body, "age_15": True})
            ok("joined, telemetry closed", s == 200 and e["telemetry"] is False, (s, e))
            return e

        e = joined()
        doors = ("/updates/x", "/catalog.json", "/packs/x", "/traffic/x")
        shared = {"Authorization": "Basic " + base64.b64encode(b"phone:shared").decode()}
        wrong = basic({**e, "key": "not-it"})
        for who, h, want in (("an invited phone", basic(e), 200), ("the shared password", shared, 200), ("nobody", {}, 401), ("a wrong key", wrong, 401)):
            got = [call("GET", p, headers=h)[0] for p in doors]
            ok("private files, %s: %d" % (who, want), got == [want] * 4, got)
        ok("a made-up ticket opens nothing", call("GET", "/packs/x?t=tk_x")[0] == 403)
        ok("erasable database holds the name (the check below means something)", traces(tdata, NAME))
        s, t, _ = call("POST", "/testeurs/api/v1/me/telemetry", {}, basic(e))
        tok = bearer(t["telemetry_token"])
        s, c, _ = call("GET", "/telemetrie/v1/me/consents", headers=tok)
        ok("the five levels are off by default", s == 200 and not c["levels"], c)

        def send(sid, etype, seq, **f):
            return call("POST", "/telemetrie/v1/ingest", {"schema": 1, "events": [event(sid, seq, etype, **f)]}, tok)[1]["accepted"]

        kinds = (("tech", "error", {"message": NOTE}), ("nav", "route_built", {"outcome": "ready"}), ("energy", "energy_sample", {"trip": "t1", "soc_pct": 80}))
        sid = "s-" + uuid.uuid4().hex
        ok("nothing accepted with every level off", [send(sid, k, i, **f) for i, (_, k, f) in enumerate(kinds)] == [0, 0, 0])
        for i, (level, _, _) in enumerate(kinds):
            call("POST", "/telemetrie/v1/me/consents", {"levels": [level], "t": int(time.time() * 1000), "text_version": 2}, tok)
            got = [send(sid, k, 10 * (i + 1) + j, **f) for j, (_, k, f) in enumerate(kinds)]
            ok("level %s opens itself only" % level, got == [int(j == i) for j in range(3)], got)
        ok("telemetry holds the session", traces(data, sid))
        s, r, _ = call("POST", "/testeurs/api/v1/reports", {"id": str(uuid.uuid4()), "category": "suggestion", "consent": 1, "comment": NOTE, "t": int(time.time() * 1000)}, basic(e))
        ok("report sent", s == 200, (s, r))
        s, x, _ = call("GET", "/testeurs/api/v1/me/export", headers=basic(e))
        ok("export holds the person's data", s == 200 and MAIL in json.dumps(x) and NOTE in json.dumps(x), x)

        # 5. The three erasures, then a restored backup.
        manage("voltnav-testers", "backup", "/data/copy.db")
        ok("telemetry erased alone", call("DELETE", "/testeurs/api/v1/me/telemetry", headers=basic(e))[0] == 200)
        ok("its token is dead", call("GET", "/telemetrie/v1/me/consents", headers=tok)[0] == 401)
        ok("the person is still a tester", call("GET", "/testeurs/api/v1/me", headers=basic(e))[1].get("tester") is True)
        ok("no telemetry left on disk", not traces(data, sid, e["device"]), traces(data, sid, e["device"]))
        s, t, _ = call("POST", "/testeurs/api/v1/me/telemetry", {}, basic(e))
        tok = bearer(t["telemetry_token"])
        ok("after erasure every level is off again", not call("GET", "/telemetrie/v1/me/consents", headers=tok)[1]["levels"])
        # What the former phone sent, and what a renewed token left behind, must go with the rest (review of 24/12).
        former = [e["device"], sid + "-old", sid + "-renewed"]
        for name in former[1:]:
            tok = bearer(call("POST", "/testeurs/api/v1/me/telemetry", {}, basic(e))[1]["telemetry_token"])
            call("POST", "/telemetrie/v1/me/consents", {"levels": ["tech"], "t": int(time.time() * 1000), "text_version": 2}, tok)
            ok("shared again as " + name[-7:], send(name, "error", 1, message=NOTE) == 1)
        code = call("POST", "/testeurs/api/v1/transfer", {}, basic(e))[1]["code"]
        s, new, _ = call("POST", "/testeurs/api/v1/enroll", {"code": code, "install_id": str(uuid.uuid4())})
        ok("moved to another phone, the first one is out", s == 200 and call("GET", "/testeurs/api/v1/me", headers=basic(e))[0] == 401, (s, new))
        e = new
        ok("the former phone's records are still there", traces(data, *former[1:]))
        ok("everything erased", call("DELETE", "/testeurs/api/v1/me", headers=basic(e))[1] == {"erased": True})
        ok("nothing of either phone left in the telemetry", not traces(data, *former, e["device"]), traces(data, *former, e["device"]))
        ok("private files refused afterwards", call("GET", "/packs/x", headers=basic(e))[0] == 401)
        ok("access refused afterwards", call("GET", "/testeurs/api/v1/me", headers=basic(e))[0] == 401)
        left = [x for x in traces(tdata, NAME, MAIL, NOTE) if not x.endswith("copy.db")]
        ok("not a word of the person left on disk at once", not left, left)
        sh("docker", "stop", "voltnav-testers")
        copy = os.path.join(tdata, "copy.db")
        ok("the backup had the person", MAIL + " in copy.db" in traces(tdata, MAIL), traces(tdata, MAIL))
        for f in ("testers.db-wal", "testers.db-shm"):
            if os.path.exists(os.path.join(tdata, f)):
                os.remove(os.path.join(tdata, f))
        os.replace(copy, os.path.join(tdata, "testers.db"))
        sh("docker", "start", "voltnav-testers")
        healthy("voltnav-testers")
        ok("restored backup does not bring the access back", call("GET", "/testeurs/api/v1/me", headers=basic(e))[0] == 401)
        sh("docker", "stop", "voltnav-testers")
        left = traces(tdata, NAME, MAIL, NOTE)
        ok("nor any word of the person", not left, left)
        sh("docker", "start", "voltnav-testers")
        healthy("voltnav-testers")
        logs = "".join(subprocess.run(["docker", "logs", n], capture_output=True, text=True).stdout for n in NAMES[:2])
        ok("no name, key or token in the logs", not [w for w in (NAME, MAIL, e["key"], t["telemetry_token"], today) if w in logs])

        # 6. Way back.
        switch("back")
        ok("testers closed", call("GET", "/testeurs/api/v1/me")[0] != 401)
        with open(os.path.join(conf, "Caddyfile"), encoding="utf-8") as f:
            ok("Caddy file as before", f.read() == before)
        with open(os.path.join(conf, "voltnav-data.inc"), encoding="utf-8") as f:
            ok("data file as before", f.read() == packs)
        with open(os.path.join(old, "tools/volt/telemetry/server.py"), encoding="utf-8") as f:
            ok("old telemetry code back", f.read() == sh("docker", "exec", "voltnav-telemetry", "cat", "/app/server.py"))
        unchanged("way back, old telemetry on the new database")
        ok("Caddy never restarted", born == sh("docker", "inspect", "-f", "{{.State.StartedAt}}", "rehearsal-caddy"))
    finally:
        subprocess.run(["docker", "rm", "-f", *NAMES], capture_output=True)
        subprocess.run(["docker", "network", "rm", NET], capture_output=True)
        shutil.rmtree(d, ignore_errors=True)
    print("%d failure(s)" % len(bad))
    return bool(bad)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(*sys.argv[1:]))
