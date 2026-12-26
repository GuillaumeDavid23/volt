#!/usr/bin/env python3
"""python3 tools/volt-e2e/lossy_proxy_test.py"""
import http.client
import io
import os
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lossy_proxy  # noqa: E402


class LossyProxyTest(unittest.TestCase):
    def setUp(self):
        self.seen, self.out = [], io.StringIO()
        test = self

        class Server(BaseHTTPRequestHandler):
            def do_DELETE(self):
                body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
                test.seen.append((self.path, self.headers["Authorization"], body))
                self.send_response(200)
                self.end_headers()
                self.wfile.write(b'{"ok": true}')

            def log_message(self, *args):
                pass

        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.mode = os.path.join(folder.name, "mode")
        target = self.serve(Server)
        self.port = self.serve(lossy_proxy.make_handler(self.mode, target, self.out))

    def serve(self, handler):
        s = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=s.serve_forever, daemon=True).start()
        self.addCleanup(s.server_close)
        self.addCleanup(s.shutdown)
        return s.server_address[1]

    def ask(self, mode, path="/api/v1/me"):
        with open(self.mode, "w", encoding="utf-8") as f:
            f.write(mode + "\n")
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        self.addCleanup(c.close)
        c.request("DELETE", path, b"{}", {"Authorization": "Bearer s3cret"})
        return c.getresponse().read()

    def test_passes_everything_on(self):
        self.assertEqual(b'{"ok": true}', self.ask("ok"))
        self.assertEqual([("/api/v1/me", "Bearer s3cret", b"{}")], self.seen)

    def test_down_the_server_sees_nothing(self):
        with self.assertRaises((http.client.RemoteDisconnected, ConnectionResetError)):
            self.ask("down")
        self.assertEqual([], self.seen)

    def test_lost_answer_the_work_is_done(self):
        with self.assertRaises((http.client.RemoteDisconnected, ConnectionResetError)):
            self.ask("lose DELETE /me")
        self.assertEqual(1, len(self.seen))
        self.assertEqual(b'{"ok": true}', self.ask("lose DELETE /reports"), "another request passes")

    def test_a_mistyped_mode_is_not_taken_for_a_good_network(self):
        with self.assertRaises(ValueError):
            lossy_proxy.fate("loose DELETE /me", "DELETE", "/me")
        self.assertEqual("ok", lossy_proxy.fate("", "GET", "/me"))

    def test_the_log_holds_no_secret(self):
        self.ask("ok", "/api/v1/reports/0123456789abcdef0123456789abcdef")
        self.assertEqual("DELETE /api/v1/reports/* ok\n", self.out.getvalue())


if __name__ == "__main__":
    unittest.main()
