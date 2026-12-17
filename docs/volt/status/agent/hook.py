#!/usr/bin/env python3
"""Claude Code hook: tells the private status dashboard (NAS, reached through the tailnet) what an agent does.

Installed in cloud sessions by cloud-setup.sh (user settings, async: it never slows the agent). Sends only:
the session id, the event, the branch, and for the project tools the checklist text, the replies and the
decision questions; never command lines, file contents or prompts. Without VOLT_STATUS_INGEST and
VOLT_STATUS_TOKEN it does nothing. Standard library only.
"""
import fcntl
import json
import os
import re
import socket
import subprocess
import sys
import time
import urllib.request

URL = os.environ.get("VOLT_STATUS_INGEST", "")  # https://<nas>.ts.net:8443/ingest (collector port only)
TOKEN = os.environ.get("VOLT_STATUS_TOKEN", "")
AUTHKEY = os.environ.get("VOLT_TS_AUTHKEY", "")  # ephemeral, tagged key: the node vanishes with the session
BIN = os.path.expanduser("~/.volt-ts")
RUN = "/tmp/volt-ts"
SOCK = RUN + "/tailscaled.sock"
PROXY = "http://127.0.0.1:1055"  # tailscaled outbound HTTP proxy into the tailnet
THROTTLE_S = 10
BACKOFF_S = 300  # after a failed connection, stay quiet for 5 min: the collector being down never costs the agent
LOG = RUN + "/hook.log"


def log(msg):
    try:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(time.strftime("%H:%M:%S ") + msg + "\n")
    except OSError:
        pass


def classify(ev):
    """(kind, text) for one hook event; kind None = nothing worth sending."""
    name, tool = ev.get("hook_event_name"), ev.get("tool_name") or ""
    inp = ev.get("tool_input") or {}
    if name == "SessionStart":
        return "start", None
    if name == "UserPromptSubmit":  # only whether it answers a decision card, never the prompt itself
        return "wake", "decision-chosen" if 'reason="decision-chosen"' in str(ev.get("prompt", "")) else None
    if name == "Stop":
        return "idle", None
    if name == "SessionEnd":
        return "end", None
    if name != "PostToolUse":
        return None, None
    short = tool.rsplit("__", 1)[-1]
    if short == "update_progress_checklist":  # task titles only: at most 20 lines of 120 characters
        lines = [ln.strip()[:120] for ln in str(inp.get("text", "")).splitlines() if ln.strip()]
        return "checklist", "\n".join(lines[:20])
    if short == "post_message":  # first sentence only, never the whole reply
        first = str(inp.get("text", "")).strip().split("\n")[0].replace("*", "").replace("_", " ")
        first = re.split(r"(?<=[.!?:])\s", first)[0].rstrip(".:").strip()
        return "reply", first[:160]
    if short == "request_decision":
        return "decision", str(inp.get("question", ""))[:200]
    if short == "close_decision":
        return "decision_closed", None
    if short == "rename_thread":
        return "title", str(inp.get("title", ""))[:120]
    return "tool", short[:60]


def throttled(sid, kind):
    if kind != "tool":
        return False
    path = f"{RUN}/last-{sid}"
    try:
        if time.time() - os.path.getmtime(path) < THROTTLE_S:
            return True
    except OSError:
        pass
    open(path, "a").close()
    os.utime(path)
    return False


def git(cwd, *args):
    try:
        return subprocess.run(["git", "-C", cwd, *args], capture_output=True, text=True, timeout=3).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return ""


def backing_off():
    try:
        return time.time() - os.path.getmtime(RUN + "/failed") < BACKOFF_S
    except OSError:
        return False


def failed(msg):
    log(msg)
    open(RUN + "/failed", "a").close()
    os.utime(RUN + "/failed")


def tailnet_up():
    """Starts a userspace tailscaled once per container (lock), joined with the ephemeral key."""
    with open(RUN + "/lock", "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        try:
            with socket.create_connection(("127.0.0.1", 1055), timeout=1):
                return True
        except OSError:
            pass
        if not AUTHKEY or not os.path.exists(BIN + "/tailscaled"):
            failed("tailscale absent ou clé manquante")
            return False
        subprocess.Popen([BIN + "/tailscaled", "--tun=userspace-networking", "--state=mem:", "--socket=" + SOCK,
                          "--statedir=" + RUN, "--outbound-http-proxy-listen=127.0.0.1:1055"],
                         stdout=open(RUN + "/tailscaled.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)
        time.sleep(2)
        host = "claude-" + (os.environ.get("HOSTNAME", "") or "session")[:20]
        r = subprocess.run([BIN + "/tailscale", "--socket=" + SOCK, "up", "--authkey=" + AUTHKEY, "--hostname=" + host,
                            "--accept-dns=false", "--timeout=30s"], capture_output=True, text=True, timeout=40)
        if r.returncode:
            failed("tailscale up : " + (r.stderr or r.stdout)[-300:])
            return False
        return True


def send(payload):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({"https": PROXY, "http": PROXY}))
    req = urllib.request.Request(URL, data=json.dumps(payload).encode(), method="POST", headers={
        "Content-Type": "application/json", "Authorization": "Bearer " + TOKEN, "User-Agent": "volt-agent-hook"})
    with opener.open(req, timeout=10) as resp:
        resp.read()


def main():
    if not URL or not TOKEN:
        return
    os.makedirs(RUN, exist_ok=True)
    try:
        ev = json.load(sys.stdin)
    except ValueError:
        return
    kind, text = classify(ev)
    sid = str(ev.get("session_id", ""))[:64]
    if not kind or not sid or backing_off() or throttled(sid, kind):
        return
    cwd = ev.get("cwd") or os.getcwd()
    payload = {"v": 1, "session": sid, "kind": kind, "text": text, "t": time.time(),
               "branch": git(cwd, "rev-parse", "--abbrev-ref", "HEAD"), "remote": git(cwd, "remote", "get-url", "origin"),
               "agent_id": ev.get("agent_id"), "agent_type": ev.get("agent_type")}
    try:
        if tailnet_up():
            send(payload)
    except Exception as err:  # noqa: BLE001 - a hook must never disturb the agent
        failed(f"{kind}: {err}")


if __name__ == "__main__":
    main()
