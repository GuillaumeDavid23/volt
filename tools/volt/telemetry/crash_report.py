"""Crash reports sent by the app with the crash-report consent (POST /v1/crash-reports).

One report = one incident file of VoltDiagnostics (files/diagnostics/): the exit record text (`exit-…txt`, Android
ApplicationExitInfo, or `java-crash-…txt`) and, for a native crash, the tombstone protobuf, gzip + base64. The server
keeps the raw tombstone (for symbolization with the exact build) and a summary: signal, abort message, backtraces,
last log lines of the process (tombstone.py).
"""

import base64
import gzip
import hashlib
import io
import re

import tombstone

ID_RE = re.compile(r"^(exit|java-crash)-\d{8}-\d{6}(-[A-Z0-9_]{1,40})?$")
MAX_TEXT = 512 * 1024
MAX_TOMBSTONE = 4 * 1024 * 1024  # inflated
MAX_SIDE = 64 * 1024  # each side text (journal, native log, breadcrumbs), last bytes kept
DIGITS = re.compile(r"0x[0-9a-fA-F]+|\d+")


def clean(r):
    """Validated report, or None. Returns {id, sid, exit_ms, kind, app_version, version_code, commit, report, raw}."""
    if not isinstance(r, dict):
        return None
    rid, text = r.get("id"), r.get("exit_text")
    if not (isinstance(rid, str) and ID_RE.match(rid) and isinstance(text, str) and len(text) <= MAX_TEXT):
        return None
    out = {"id": rid, "sid": r.get("sid") if isinstance(r.get("sid"), str) and len(r["sid"]) <= 64 else None,
           "exit_ms": r.get("exit_ms") if isinstance(r.get("exit_ms"), int) else None,
           "kind": str(r.get("kind") or "")[:40] or None,
           "app_version": str(r.get("app_version") or "")[:64] or None,
           "version_code": r.get("version_code") if isinstance(r.get("version_code"), int) else None,
           "commit": str(r.get("commit") or "")[:64] or None, "raw": None}
    report = {"exit_text": text}
    b64 = r.get("tombstone_gz_b64")
    if b64 is not None:
        try:
            raw = gzip.GzipFile(fileobj=io.BytesIO(base64.b64decode(b64, validate=True))).read(MAX_TOMBSTONE + 1)
        except (ValueError, OSError, EOFError):
            return None
        if len(raw) > MAX_TOMBSTONE:
            return None
        out["raw"] = raw
        report["tombstone"] = tombstone.parse(raw)
    if rid.startswith("java-crash"):
        report["java_stack"] = text
    for key, limit in (("breadcrumbs", MAX_SIDE), ("native_log", MAX_SIDE), ("app_breadcrumbs", MAX_SIDE)):
        # breadcrumbs: VoltTelemetry journal; native_log: last native WARNING+ lines written before the abort;
        # app_breadcrumbs: VoltDiagnostics breadcrumbs (graphics API, phone/car surfaces, lifecycle, memory trims).
        v = r.get(key)
        if isinstance(v, str) and v:
            report[key] = v[-limit:]
    if report.get("tombstone"):
        # The exit record is written by the next start, maybe by a newer APK: the app libraries' build ids identify
        # the build that crashed (match with BUILD_ID.txt of the CI native-symbols artifact).
        ids = tombstone.app_build_ids(report["tombstone"])
        if ids:
            report["app_build_ids"] = ids
    out["report"] = report
    return out


def signature(report):
    """Groups identical crashes: signal + abort message without numbers + first app frames; or the Java exception."""
    t = report.get("tombstone")
    if t:
        sig = (t.get("signal") or {}).get("name") or "?"
        abort = DIGITS.sub("#", (t.get("abort_message") or "").splitlines()[0] if t.get("abort_message") else "")
        key = "|".join([sig, abort] + tombstone.signature_frames(t))
    elif report.get("java_stack"):
        lines = [x.strip() for x in report["java_stack"].splitlines()]
        exc = next((x for x in lines if x and not x.startswith(("at ", "VoltNav", "time", "thread", "app", "device"))), "?")
        frames = [x for x in lines if x.startswith("at ") and ("fr.hexoria" in x or "app.organicmaps" in x)][:3]
        key = "|".join([exc.split(":")[0]] + frames)
    else:
        m = re.search(r"^reason: (\S+)", report.get("exit_text") or "", re.M)
        key = m.group(1) if m else "?"
    return hashlib.sha1(key.encode()).hexdigest()[:10]
