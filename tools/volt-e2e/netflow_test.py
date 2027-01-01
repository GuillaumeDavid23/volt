#!/usr/bin/env python3
"""python3 tools/volt-e2e/netflow_test.py"""
import os
import socket
import ssl
import struct
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import netflow  # noqa: E402

PHONE, SERVER, OTHER, RESOLVER = (socket.inet_aton(a) for a in ("10.0.2.16", "192.0.2.1", "192.0.2.2", "10.0.2.3"))


def ip(source, target, protocol, segment):
    return struct.pack(">BBHHHBBH", 0x45, 0, 20 + len(segment), 0, 0, 64, protocol, 0) + source + target + segment


def tcp(source, sport, target, tport, payload=b""):
    return ip(source, target, 6, struct.pack(">HHIIBBHHH", sport, tport, 0, 0, 0x50, 0, 0, 0, 0) + payload)


def udp(source, sport, target, tport, payload):
    return ip(source, target, 17, struct.pack(">HHHH", sport, tport, 8 + len(payload), 0) + payload)


def pcap(*packets):
    frames = [b"\0" * 12 + b"\x08\x00" + p for p in packets]
    return struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1) + b"".join(
        struct.pack("<IIII", 0, 0, len(f), len(f)) + f for f in frames)


def hello(name):
    """A real ClientHello, from the TLS library."""
    out = ssl.MemoryBIO()
    client = ssl.create_default_context().wrap_bio(ssl.MemoryBIO(), out, server_hostname=name)
    try:
        client.do_handshake()
    except ssl.SSLWantReadError:
        pass
    return out.read()


def answer(name, address):
    question = b"".join(bytes([len(x)]) + x.encode() for x in name.split(".")) + b"\0"
    return (struct.pack(">HHHHHH", 1, 0x8180, 1, 1, 0, 0) + question + struct.pack(">HH", 1, 1) +
            b"\xc0\x0c" + struct.pack(">HHIH", 1, 1, 60, 4) + address)


class Netflow(unittest.TestCase):
    def test_bytes_go_to_the_host_that_was_called(self):
        first = hello("volt.example")
        data = pcap(
            tcp(PHONE, 40000, SERVER, 443),
            tcp(SERVER, 443, PHONE, 40000),
            tcp(PHONE, 40000, SERVER, 443, first),
            tcp(SERVER, 443, PHONE, 40000, b"x" * 300),
            tcp(PHONE, 40000, SERVER, 443, b"y" * 50),
        )
        self.assertEqual({"volt.example": [len(first) + 50, 300]}, netflow.flows(data))

    def test_without_a_hello_the_dns_answer_names_the_host(self):
        data = pcap(
            udp(PHONE, 5000, RESOLVER, 53, b"\0" * 12),
            udp(RESOLVER, 53, PHONE, 5000, answer("weather.example", OTHER)),
            tcp(PHONE, 40001, OTHER, 80, b"GET / HTTP/1.1"),
            tcp(PHONE, 40002, SERVER, 80, b"abc"),
        )
        self.assertEqual({"weather.example": [14, 0], "192.0.2.1": [3, 0]}, netflow.flows(data))

    def test_odd_packets_are_passed_over(self):
        data = pcap(b"\x45", tcp(PHONE, 1, SERVER, 443, b"\x16\x03\x01"), udp(RESOLVER, 53, PHONE, 1, b"\0\0\0\0\0\1\0\1\xc0\x0c"))
        self.assertEqual({"192.0.2.1": [3, 0]}, netflow.flows(data))
        self.assertRaises(ValueError, netflow.flows, b"nothing of a capture")


if __name__ == "__main__":
    unittest.main()
