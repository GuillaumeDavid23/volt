"""An invented tester joins, shares, erases and leaves: python3 check_service.py TESTERS_API TELEMETRY_API (switch.sh check).

Also from outside once open: https://volt.hexoria.fr/testeurs/api/v1 https://volt.hexoria.fr/telemetrie/v1
With INVITE (a code) the tester is invited and sends a report; without it, a profile is created. Standard library only.
Prints a line per check, then `TRACES words` to look for on the server's disk. Never prints a key, a token or a code.
"""

import base64
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

TESTERS, TELEMETRY = (a.rstrip("/") for a in sys.argv[1:3])
MARK = "controle" + uuid.uuid4().hex[:10]
MAIL, NOTE = MARK + "@example.org", "note-" + uuid.uuid4().hex
bad = []


def ok(what, good, seen=""):
    print("%s %s%s" % ("ok  " if good else "FAIL", what, "" if good else ": %s" % (seen,)))
    if not good:
        bad.append(what)


def call(method, url, body=None, auth=None):
    headers = {"Content-Type": "application/json", "User-Agent": "VoltNav-check"}
    if auth:
        headers["Authorization"] = auth
    rq = urllib.request.Request(url, None if body is None else json.dumps(body).encode(), headers, method=method)
    try:
        r = urllib.request.urlopen(rq, timeout=20)
    except urllib.error.HTTPError as e:
        r = e
    raw = r.read().decode("utf-8", "replace")
    try:
        return r.status, json.loads(raw)
    except ValueError:
        return r.status, {"text": raw[:80]}


def me(method, path, body=None):
    return call(method, TESTERS + "/me" + path, body, key)


invite = os.environ.get("INVITE")
install = str(uuid.uuid4())
who = {"install_id": install, "email": MAIL, "platform": "android", "version_code": 1}
who.update({"code": invite, "name": MARK} if invite else {"username": MARK})
door = TESTERS + ("/enroll" if invite else "/profile")
s, r = call("POST", door, who)
ok("refused without the age box", r.get("error") == "age_required", (s, r.get("error")))
s, e = call("POST", door, {**who, "age_15": True})
if s != 200:
    ok("joined", False, (s, e.get("error")))
    sys.exit(1)
ok("joined, telemetry closed", e["telemetry"] is False)
key = "Basic " + base64.b64encode(("%s:%s" % (e["device"], e["key"])).encode()).decode()
try:
    recovery = e.get("recovery_code")
    if invite:
        s, p = me("POST", "/profile", {"username": MARK})
        recovery = p.get("recovery_code")
        ok("an invited tester takes a user name", s == 200 and p["username"] == MARK, (s, p.get("error")))
        note = {"id": str(uuid.uuid4()), "category": "suggestion", "comment": NOTE, "t": int(time.time() * 1000)}
        s, r = call("POST", TESTERS + "/reports", note, key)
        ok("report refused without its own agreement", r.get("error") == "consent_required", (s, r.get("error")))
        for i in (note["id"], str(uuid.uuid4())):
            s, r = call("POST", TESTERS + "/reports", {**note, "id": i, "consent": 1}, key)
        ok("report sent", s == 200, (s, r.get("error")))
        s, r = call("DELETE", TESTERS + "/reports/" + note["id"], auth=key)
        ok("one report taken back, the other stays", s == 200 and [x["id"] for x in call("GET", TESTERS + "/reports", auth=key)[1]] == [i], (s, r))
    ok("recovery code given once", bool(recovery) and "recovery_code" not in me("GET", "")[1])

    s, t = me("POST", "/telemetry", {})
    ok("telemetry access on request only", s == 200 and "telemetry_token" in t, (s, t.get("error")))
    token = "Bearer " + t.get("telemetry_token", "")
    sid = "s-" + uuid.uuid4().hex
    kinds = (("tech", "error", {"message": NOTE}), ("nav", "route_built", {"outcome": "ready"}),
             ("energy", "energy_sample", {"trip": "t-" + MARK, "soc_pct": 80}))

    def send(n, etype, fields):
        now = int(time.time() * 1000)
        ev = {"id": "%s:%d" % (sid, n), "sid": sid, "seq": n, "t": now, "type": etype, "f": fields}
        return call("POST", TELEMETRY + "/ingest", {"schema": 1, "events": [ev]}, token)[1].get("accepted")

    s, c = call("GET", TELEMETRY + "/me/consents", auth=token)
    ok("the five sharing levels are off", s == 200 and c.get("levels") == [], (s, c))
    got = [send(i, k, f) for i, (_, k, f) in enumerate(kinds)]
    ok("nothing accepted while they are off", got == [0, 0, 0], got)
    for i, (level, _, _) in enumerate(kinds):
        call("POST", TELEMETRY + "/me/consents", {"levels": [level], "t": int(time.time() * 1000), "text_version": 2}, token)
        got = [send(10 * (i + 1) + j, k, f) for j, (_, k, f) in enumerate(kinds)]
        ok("level %s opens itself only" % level, got == [int(j == i) for j in range(3)], got)

    if invite:
        s, p = me("DELETE", "/programme")
        ok("programme left, profile kept", s == 200 and p["tester"] is False and p["username"] == MARK, (s, p.get("error")))
        s, c = call("GET", TELEMETRY + "/me/consents", auth=token)
        ok("what was shared for the tests is off", s == 200 and c.get("levels") == [], (s, c))
        got = [send(90 + i, k, f) for i, (_, k, f) in enumerate(kinds)]
        ok("nothing accepted after leaving", got == [0, 0, 0], got)
        call("POST", TELEMETRY + "/me/consents", {"levels": ["nav"], "t": int(time.time() * 1000), "text_version": 2}, token)
        ok("a new choice still counts", send(99, *kinds[1][1:]) == 1)
    s, r = me("DELETE", "/telemetry")
    ok("telemetry erased alone", s == 200, (s, r.get("error")))
    s, _ = call("GET", TELEMETRY + "/me/consents", auth=token)
    ok("its access is dead", s == 401, s)
    ok("the profile is still there", me("GET", "")[1].get("username") == MARK)
finally:
    s, r = me("DELETE", "")
    ok("everything erased", r == {"erased": True}, (s, r.get("error")))
ok("access refused afterwards", me("GET", "")[0] == 401)
s, r = call("POST", TESTERS + "/recover", {"recovery_code": recovery, "install_id": install})
ok("the recovery code opens nothing", s >= 400, s)
print("TRACES", MARK, NOTE, sid)
sys.exit(bool(bad))
