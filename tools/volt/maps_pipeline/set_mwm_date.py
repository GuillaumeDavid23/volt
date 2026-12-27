#!/usr/bin/env python3
"""Moves the data date of an mwm's "version" section to another day, keeping the time of day.

The app reads the version of the World and WorldCoasts it ships from that section (YYMMDD in UTC) and marks
them out of date when it differs from the "v" of the countries.json it ships. A World built the day before
the release version is moved here instead of being generated again. Only the "version" section changes: the
varint keeps its length, so the file keeps its size; its hash changes, so countries.json is built after.

  set_mwm_date.py World.mwm 261223 [--out World.new.mwm]
"""
import argparse
import datetime
import sys

PROLOG = b"MWM\0"


def read_varuint(b, i):
    shift = result = 0
    while True:
        byte = b[i]
        i += 1
        result |= (byte & 0x7F) << shift
        if byte < 0x80:
            return result, i
        shift += 7


def write_varuint(n):
    out = bytearray()
    while n >= 0x80:
        out.append((n & 0x7F) | 0x80)
        n >>= 7
    out.append(n)
    return bytes(out)


def version_section(data):
    table = int.from_bytes(data[:8], "little")
    count, i = read_varuint(data, table)
    for _ in range(count):
        n, i = read_varuint(data, i)
        tag = data[i:i + n].decode()
        i += n
        offset, i = read_varuint(data, i)
        size, i = read_varuint(data, i)
        if tag == "version":
            return offset, size
    raise ValueError("no version section")


def yymmdd(seconds):
    return int(datetime.datetime.fromtimestamp(seconds, datetime.timezone.utc).strftime("%y%m%d"))


def read_date(data):
    offset, _ = version_section(data)
    if data[offset:offset + 4] != PROLOG:
        raise ValueError("bad version prolog")
    _, i = read_varuint(data, offset + 4)
    seconds, end = read_varuint(data, i)
    return seconds, i, end


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("mwm")
    ap.add_argument("date", type=int, help="YYMMDD")
    ap.add_argument("--out", help="write here instead of in place")
    a = ap.parse_args(argv)
    with open(a.mwm, "rb") as f:
        data = bytearray(f.read())
    seconds, start, end = read_date(data)
    old = datetime.datetime.fromtimestamp(seconds, datetime.timezone.utc)
    target = datetime.datetime.strptime(str(a.date), "%y%m%d").replace(tzinfo=datetime.timezone.utc)
    new = int(target.replace(hour=old.hour, minute=old.minute, second=old.second).timestamp())
    encoded = write_varuint(new)
    if len(encoded) != end - start:
        sys.exit("the new date does not fit in the same varint length")
    data[start:end] = encoded
    if yymmdd(read_date(data)[0]) != a.date:
        sys.exit("date not written")
    out = a.out or a.mwm
    with open(out, "wb") as f:
        f.write(data)
    print(f"{a.mwm}: {yymmdd(seconds)} -> {a.date} ({len(data)} bytes)")


if __name__ == "__main__":
    main()
