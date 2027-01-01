#!/usr/bin/env python3
"""Names and bytes sent and received, per host, in a capture of the emulator (docs/volt/GOOGLE_PLAY_DATA_SAFETY.md §8).

  adb emu network capture start /tmp/no-consent.pcap ... adb emu network capture stop
  netflow.py /tmp/no-consent.pcap [--base /tmp/without-the-app.pcap]

Host names come from the TLS hello and the DNS answers: nothing is decrypted. The capture is the one of the whole
device; --base leaves out the hosts already seen without the app.
"""
import argparse
import ipaddress
import struct
import sys
from collections import defaultdict


def packets(data):
    """Yields (source, target, protocol, segment) for each IP packet."""
    order = {b"\xd4\xc3\xb2\xa1": "<", b"\xa1\xb2\xc3\xd4": ">", b"\x4d\x3c\xb2\xa1": "<", b"\xa1\xb2\x3c\x4d": ">"}.get(data[:4])
    if order is None:
        raise ValueError("not a pcap file")
    link = struct.unpack_from(order + "I", data, 20)[0]
    if link not in (1, 101):
        raise ValueError("link type %d is not read" % link)
    at = 24
    while at + 16 <= len(data):
        size = struct.unpack_from(order + "I", data, at + 8)[0]
        frame = data[at + 16:at + 16 + size]
        at += 16 + size
        ip = frame[14:] if link == 1 else frame
        if link == 1 and frame[12:14] not in (b"\x08\x00", b"\x86\xdd") or len(ip) < 20:
            continue
        if ip[0] >> 4 == 4:
            total = struct.unpack_from(">H", ip, 2)[0]
            yield ip[12:16], ip[16:20], ip[9], ip[(ip[0] & 15) * 4:total or None]
        elif ip[0] >> 4 == 6 and len(ip) >= 40:
            yield ip[8:24], ip[24:40], ip[6], ip[40:40 + struct.unpack_from(">H", ip, 4)[0]]


def server_name(tls):
    """The name in a TLS ClientHello, or None."""
    try:
        if tls[0] != 22 or tls[5] != 1:
            return None
        at = 43
        at += 1 + tls[at]
        at += 2 + struct.unpack_from(">H", tls, at)[0]
        at += 1 + tls[at]
        end = at + 2 + struct.unpack_from(">H", tls, at)[0]
        at += 2
        while at + 4 <= end:
            kind, size = struct.unpack_from(">HH", tls, at)
            if kind == 0:
                length = struct.unpack_from(">H", tls, at + 7)[0]
                return tls[at + 9:at + 9 + length].decode("ascii")
            at += 4 + size
    except (IndexError, struct.error, UnicodeDecodeError):
        pass
    return None


def dns_name(message, at):
    """(name, offset after it); follows the compression pointers."""
    labels, after = [], None
    for _ in range(64):
        size = message[at]
        if size == 0:
            return ".".join(labels), after or at + 1
        if size >= 192:
            after = after or at + 2
            at = struct.unpack_from(">H", message, at)[0] & 0x3FFF
        else:
            labels.append(message[at + 1:at + 1 + size].decode("ascii", "replace"))
            at += 1 + size
    raise ValueError("DNS loop")


def dns_answers(message):
    """{address: name asked}."""
    found = {}
    try:
        asked, answers = struct.unpack_from(">HH", message, 4)
        if asked != 1 or not answers:
            return found
        name, at = dns_name(message, 12)
        at += 4
        for _ in range(answers):
            _, at = dns_name(message, at)
            kind, _, _, size = struct.unpack_from(">HHIH", message, at)
            if kind in (1, 28):
                found[message[at + 10:at + 10 + size]] = name
            at += 10 + size
    except (IndexError, struct.error, ValueError):
        pass
    return found


def flows(data):
    """{host: [bytes sent, bytes received]}, counted on the TCP and UDP payloads; DNS itself is left out."""
    names, hello, sent, seen = {}, {}, defaultdict(int), []
    for source, target, protocol, segment in packets(data):
        if protocol not in (6, 17) or len(segment) < 8:
            continue
        ports = struct.unpack_from(">HH", segment)
        if protocol == 6 and len(segment) < 20:
            continue
        payload = segment[(segment[12] >> 4) * 4:] if protocol == 6 else segment[8:]
        if 53 in ports:
            if protocol == 17 and ports[0] == 53:
                names.update(dns_answers(payload))
            continue
        flow = (source, ports[0], target, ports[1], protocol)
        if flow not in sent and (target, ports[1], source, ports[0], protocol) not in sent:
            seen.append(flow)  # the first packet comes from whoever opened the connection
        sent[flow] += len(payload)
        if payload and protocol == 6:
            name = server_name(payload)
            if name:
                hello[flow] = name
    result = defaultdict(lambda: [0, 0])
    for flow in seen:
        source, sport, target, tport, protocol = flow
        host = hello.get(flow) or names.get(target) or str(ipaddress.ip_address(target))
        result[host][0] += sent[flow]
        result[host][1] += sent.get((target, tport, source, sport, protocol), 0)
    return dict(result)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("capture")
    parser.add_argument("--base", help="capture of the same device without the app")
    args = parser.parse_args()
    with open(args.capture, "rb") as f:
        found = flows(f.read())
    if args.base:
        with open(args.base, "rb") as f:
            base = flows(f.read())
        found = {host: size for host, size in found.items() if host not in base}
    for host, (up, down) in sorted(found.items(), key=lambda x: -x[1][0]):
        print("%-50s %10d sent %12d received" % (host, up, down))
    if not found:
        print("no connection")


if __name__ == "__main__":
    sys.exit(main())
