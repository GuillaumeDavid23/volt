"""Tests of the online search check's helpers. Run: python3 -m unittest online_test"""
import json
import os
import subprocess
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import online_mock  # noqa: E402
import online_rows  # noqa: E402

DUMP = """UI hierchary dumped to: /dev/tty<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="Gare d'Abbeville" resource-id="fr.hexoria.volt.debug:id/title" />
<node text="Railway station" resource-id="fr.hexoria.volt.debug:id/description" />
<node text="Témoin en ligne" resource-id="fr.hexoria.volt.debug:id/title" />
<node text="Erreur de connexion" resource-id="android:id/message" />
</hierarchy>"""


class RowsTest(unittest.TestCase):
    def test_titles_in_order(self):
        self.assertEqual(["Gare d'Abbeville", "Témoin en ligne"], online_rows.titles(DUMP))

    def test_nothing_printed_without_a_line(self):
        empty = DUMP.replace("Erreur de connexion", "Connecté")
        out = subprocess.run([sys.executable, online_rows.__file__, "errors"], input=empty, capture_output=True,
                             text=True, check=True).stdout
        self.assertEqual("", out)

    def test_error_texts(self):
        self.assertEqual(["Erreur de connexion"], online_rows.errors(DUMP))


class MockTest(unittest.TestCase):
    def test_modes(self):
        with tempfile.TemporaryDirectory() as d:
            mode = os.path.join(d, "mode")
            httpd = ThreadingHTTPServer(("127.0.0.1", 0), online_mock.make_handler(mode))
            threading.Thread(target=httpd.serve_forever, daemon=True).start()
            url = f"http://127.0.0.1:{httpd.server_address[1]}"
            with urllib.request.urlopen(url + "/healthz") as r:
                self.assertTrue(json.load(r)["ok"])
            for m, want in (("ok", 200), ("504", 504), ("429", 429)):
                with open(mode, "w") as f:
                    f.write(m)
                req = urllib.request.Request(url + "/v1/search", data=b'{"q": "x"}', method="POST")
                try:
                    with urllib.request.urlopen(req) as r:
                        code, body = r.status, json.load(r)
                        self.assertEqual(online_mock.WITNESS, body["results"][0]["name"])
                except urllib.error.HTTPError as e:
                    code = e.code
                self.assertEqual(want, code)
            httpd.shutdown()
            httpd.server_close()


if __name__ == "__main__":
    unittest.main()
