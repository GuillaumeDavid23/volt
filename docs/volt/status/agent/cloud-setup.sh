#!/bin/bash
# Setup script of the Claude Code cloud environment: installs Tailscale (userspace, no root service) and the
# status hook. Never fails the session. The hook stays silent until VOLT_STATUS_INGEST, VOLT_STATUS_TOKEN and
# VOLT_TS_AUTHKEY are set as environment variables. See docs/volt/status/agent/README.md.
TS_VERSION=1.106.6
HOOK_URL=https://raw.githubusercontent.com/GuillaumeDavid23/volt/integration/alpha-2/docs/volt/status/agent/hook.py
{
  mkdir -p ~/.volt-ts ~/.claude
  curl -fsSL "https://pkgs.tailscale.com/stable/tailscale_${TS_VERSION}_amd64.tgz" | tar xz -C ~/.volt-ts --strip-components=1
  curl -fsSL "$HOOK_URL" -o ~/.volt-ts/hook.py
  python3 - <<'PY'
import json, os
p = os.path.expanduser("~/.claude/settings.json")
try:
    s = json.load(open(p))
except (OSError, ValueError):
    s = {}
h = {"type": "command", "command": "python3 ~/.volt-ts/hook.py", "async": True, "timeout": 60}
hooks = s.setdefault("hooks", {})
for event in ("SessionStart", "UserPromptSubmit", "PostToolUse", "Stop", "SessionEnd"):
    entries = [e for e in hooks.get(event, []) if "volt-ts/hook.py" not in json.dumps(e)]
    entries.append({"matcher": "*", "hooks": [h]} if event == "PostToolUse" else {"hooks": [h]})
    hooks[event] = entries
json.dump(s, open(p, "w"), indent=2)
PY
} || echo "volt status hook: installation skipped" >&2
exit 0
