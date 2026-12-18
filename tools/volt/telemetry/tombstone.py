"""Android native crash reports (tombstone protobuf, Android 12+) without any dependency.

The phone keeps the tombstone Android gives through ApplicationExitInfo.getTraceInputStream() as
files/diagnostics/exit-…-CRASH_NATIVE.tombstone.pb (VoltDiagnostics, truncated to ExitRecords.MAX_TRACE_BYTES), and the
test telemetry sends it with the driver's consent. This module turns it into a summary (signal, abort message, causes,
backtraces with build ids, last log lines) and a text close to `adb bugreport` tombstones, and symbolizes frames when
the unstripped libraries of the exact build are at hand.

Field numbers: AOSP system/core/debuggerd/proto/tombstone.proto. A truncated file is read as far as it goes.

  python3 tombstone.py crash.tombstone.pb                    # text
  python3 tombstone.py crash.tombstone.pb --json             # summary as JSON
  python3 tombstone.py crash.tombstone.pb --symbols DIR      # + function and line, from .so files with debug info
"""

import json
import os
import shutil
import struct
import subprocess
import sys

ARCH = {0: "arm", 1: "arm64", 2: "x86", 3: "x86_64", 4: "riscv64"}
PRIORITY = {2: "V", 3: "D", 4: "I", 5: "W", 6: "E", 7: "F"}
MAX_LOG_LINES = 300
MAX_OTHER_THREADS = 24
MAX_OTHER_FRAMES = 16


class Truncated(Exception):
    pass


def _varint(b, i):
    shift = result = 0
    while True:
        if i >= len(b):
            raise Truncated()
        c = b[i]
        i += 1
        result |= (c & 0x7F) << shift
        if not c & 0x80:
            return result, i
        shift += 7
        if shift > 70:
            raise ValueError("bad varint")


def fields(b):
    """Yields (number, wire type, value) of one message; stops quietly at a truncated field."""
    i = 0
    while i < len(b):
        try:
            key, i = _varint(b, i)
            num, wt = key >> 3, key & 7
            if wt == 0:
                v, i = _varint(b, i)
            elif wt == 1:
                if i + 8 > len(b):
                    raise Truncated()
                v, i = b[i:i + 8], i + 8
            elif wt == 2:
                n, i = _varint(b, i)
                if i + n > len(b):
                    raise Truncated()
                v, i = b[i:i + n], i + n
            elif wt == 5:
                if i + 4 > len(b):
                    raise Truncated()
                v, i = b[i:i + 4], i + 4
            else:
                return
        except Truncated:
            return
        yield num, wt, v


def _s(v):
    return v.decode("utf-8", "replace") if isinstance(v, (bytes, bytearray)) else v


def _frame(b):
    f = {}
    for n, _, v in fields(b):
        if n == 1:
            f["rel_pc"] = v
        elif n == 2:
            f["pc"] = v
        elif n == 4:
            f["function_name"] = _s(v)
        elif n == 5:
            f["function_offset"] = v
        elif n == 6:
            f["file_name"] = _s(v)
        elif n == 7:
            f["file_map_offset"] = v
        elif n == 8:
            f["build_id"] = _s(v)
    return f


def _thread(b):
    t = {"frames": []}
    for n, _, v in fields(b):
        if n == 1:
            t["id"] = v
        elif n == 2:
            t["name"] = _s(v)
        elif n == 4:
            t["frames"].append(_frame(v))
        elif n == 7:
            t.setdefault("backtrace_note", []).append(_s(v))
    return t


def _signal(b):
    s = {}
    names = {1: "number", 2: "name", 3: "code", 4: "code_name", 9: "fault_address"}
    for n, _, v in fields(b):
        if n in names:
            s[names[n]] = _s(v)
        elif n == 8:
            s["has_fault_address"] = bool(v)
    return s


def _logs(b):
    out = []
    for n, _, v in fields(b):
        if n == 2:
            m = {}
            for k, _, x in fields(v):
                if k == 1:
                    m["time"] = _s(x)
                elif k == 3:
                    m["tid"] = x
                elif k == 4:
                    m["level"] = PRIORITY.get(x, str(x))
                elif k == 5:
                    m["tag"] = _s(x)
                elif k == 6:
                    m["message"] = _s(x)
            out.append(m)
    return out


def parse(b):
    """Summary of a tombstone: never registers, memory dumps, open files or mappings (not needed to symbolize)."""
    t = {"format": "tombstone-proto", "source_bytes": len(b), "threads": {}, "causes": [], "log": []}
    for n, _, v in fields(b):
        if n == 1:
            t["arch"] = ARCH.get(v, str(v))
        elif n == 2:
            t["build_fingerprint"] = _s(v)
        elif n == 3:
            t["revision"] = _s(v)
        elif n == 4:
            t["timestamp"] = _s(v)
        elif n == 6:
            t["tid"] = v
        elif n == 10:
            t["signal"] = _signal(v)
        elif n == 14:
            t["abort_message"] = _s(v)
        elif n == 15:
            for k, _, x in fields(v):
                if k == 1:
                    t["causes"].append(_s(x))
        elif n == 16:
            key = val = None
            for k, _, x in fields(v):
                if k == 1:
                    key = x
                elif k == 2:
                    val = _thread(x)
            if val is not None:
                t["threads"][key if key is not None else val.get("id")] = val
        elif n == 18:
            t["log"].extend(_logs(v))
    crashing = t["threads"].get(t.get("tid"))
    others = [th for k, th in t["threads"].items() if k != t.get("tid")]
    t["crashing_thread"] = crashing
    t["other_threads"] = [{**th, "frames": th["frames"][:MAX_OTHER_FRAMES]} for th in others[:MAX_OTHER_THREADS]]
    t["threads_total"] = len(t["threads"])
    del t["threads"]
    t["log"] = t["log"][-MAX_LOG_LINES:]
    # Complete only if the last top-level field read ended exactly at the end of the data.
    t["truncated"] = _consumed(b) < len(b)
    return t


def _consumed(b):
    i = 0
    while i < len(b):
        try:
            key, j = _varint(b, i)
            wt = key & 7
            if wt == 0:
                _, j = _varint(b, j)
            elif wt == 1:
                j += 8
            elif wt == 2:
                n, j = _varint(b, j)
                j += n
            elif wt == 5:
                j += 4
            else:
                return i
            if j > len(b):
                return i
            i = j
        except (Truncated, ValueError):
            return i
    return i


def _frame_line(i, f, sym=None):
    name = f.get("function_name")
    fn = " (%s+%d)" % (name, f.get("function_offset") or 0) if name else ""
    bid = " (BuildId: %s)" % f["build_id"] if f.get("build_id") else ""
    s = "      #%02d pc %016x  %s%s%s" % (i, f.get("rel_pc") or 0, f.get("file_name") or "?", fn, bid)
    return s + ("\n           %s" % sym if sym else "")


def to_text(t, symbols=None):
    sig = t.get("signal") or {}
    out = ["*** VoltNav native crash (tombstone) ***",
           "Build fingerprint: %s" % t.get("build_fingerprint"),
           "Revision: %s  ABI: %s  Timestamp: %s" % (t.get("revision", "?"), t.get("arch", "?"), t.get("timestamp", "?")),
           "signal %s (%s), code %s (%s), fault addr %s" % (sig.get("number", "?"), sig.get("name", "?"), sig.get("code", "?"),
                                                           sig.get("code_name", "?"), sig.get("fault_address", "--"))]
    if t.get("abort_message"):
        out.append("Abort message: '%s'" % t["abort_message"])
    for c in t.get("causes") or []:
        out.append("Cause: %s" % c)
    if t.get("truncated"):
        out.append("NOTE: file truncated at %d bytes on the phone; later fields may be missing" % t["source_bytes"])
    th = t.get("crashing_thread")
    if th:
        out.append("\nCrashing thread %s \"%s\" backtrace:" % (th.get("id"), th.get("name")))
        for i, f in enumerate(th["frames"]):
            out.append(_frame_line(i, f, symbolize(f, symbols) if symbols else None))
    for th in t.get("other_threads") or []:
        out.append("\nThread %s \"%s\":" % (th.get("id"), th.get("name")))
        out.extend(_frame_line(i, f) for i, f in enumerate(th["frames"]))
    if t.get("log"):
        out.append("\nLast log lines of the process:")
        out.extend("%s %s %s: %s" % (m.get("time", ""), m.get("level", ""), m.get("tag", ""), m.get("message", ""))
                   for m in t["log"])
    return "\n".join(out) + "\n"


def signature_frames(t, n=3):
    """Function names (or library+offset bucket) of the first frames that belong to the app."""
    th = t.get("crashing_thread") or {}
    frames = th.get("frames") or []
    ours = [f for f in frames if _is_app(f)]
    out = []
    for f in (ours or frames)[:n]:
        out.append(f.get("function_name") or "%s@%x" % (os.path.basename(f.get("file_name") or "?"), f.get("rel_pc") or 0))
    return out


def _is_app(f):
    name = f.get("file_name") or ""
    return "app.organicmaps" in name or "/data/app/" in name


def app_build_ids(t):
    """{library basename: build id} of the app's own libraries in the crashing thread's frames."""
    out = {}
    for f in (t.get("crashing_thread") or {}).get("frames") or []:
        if _is_app(f) and f.get("build_id"):
            out.setdefault(os.path.basename(f["file_name"]), f["build_id"])
    return out


# ---- symbolization ---------------------------------------------------------------------------------------------
def elf_build_id(path):
    """GNU build id of an ELF file (hex), or None."""
    try:
        with open(path, "rb") as fh:
            data = fh.read()
    except OSError:
        return None
    if data[:4] != b"\x7fELF":
        return None
    is64, le = data[4] == 2, data[5] == 1
    e = "<" if le else ">"
    if is64:
        shoff, = struct.unpack_from(e + "Q", data, 0x28)
        shentsize, shnum = struct.unpack_from(e + "HH", data, 0x3A)
    else:
        shoff, = struct.unpack_from(e + "I", data, 0x20)
        shentsize, shnum = struct.unpack_from(e + "HH", data, 0x2E)
    for k in range(shnum):
        off = shoff + k * shentsize
        if is64:
            stype, = struct.unpack_from(e + "I", data, off + 4)
            sofs, ssize = struct.unpack_from(e + "QQ", data, off + 0x18)
        else:
            stype, = struct.unpack_from(e + "I", data, off + 4)
            sofs, ssize = struct.unpack_from(e + "II", data, off + 0x10)
        if stype != 7:  # SHT_NOTE
            continue
        p = sofs
        while p + 12 <= sofs + ssize:
            namesz, descsz, ntype = struct.unpack_from(e + "III", data, p)
            name = data[p + 12:p + 12 + namesz]
            dp = p + 12 + ((namesz + 3) & ~3)
            if ntype == 3 and name.rstrip(b"\0") == b"GNU":
                return data[dp:dp + descsz].hex()
            p = dp + ((descsz + 3) & ~3)
    return None


_index = {}


def symbol_index(directory):
    if directory not in _index:
        idx = {}
        for root, _, files in os.walk(directory):
            for n in files:
                if n.endswith(".so") or ".so." in n or n.endswith(".debug"):
                    bid = elf_build_id(os.path.join(root, n))
                    if bid:
                        idx[bid] = os.path.join(root, n)
        _index[directory] = idx
    return _index[directory]


def symbolize(frame, directory):
    """'function file:line' for one frame from the library with the same build id, or None."""
    lib = symbol_index(directory).get(frame.get("build_id") or "")
    tool = shutil.which("llvm-symbolizer") or shutil.which("llvm-addr2line") or shutil.which("addr2line")
    if not lib or not tool:
        return None
    addr = "0x%x" % (frame.get("rel_pc") or 0)
    if "symbolizer" in tool:
        cmd = [tool, "--obj=" + lib, "--demangle", "--inlines", addr]
    else:
        cmd = [tool, "-f", "-C", "-i", "-e", lib, addr]
    try:
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=30).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return None
    return " | ".join(x for x in out.splitlines() if x) or None


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    with open(argv[1], "rb") as fh:
        t = parse(fh.read())
    symbols = argv[argv.index("--symbols") + 1] if "--symbols" in argv else None
    if "--json" in argv:
        print(json.dumps(t, indent=2, ensure_ascii=False))
    else:
        sys.stdout.write(to_text(t, symbols))


if __name__ == "__main__":
    main(sys.argv)
