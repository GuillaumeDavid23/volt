"""Every field the app writes is described in event_schema.json (what testers read about their data rests on it).

TelemetryServerTest covers the records built in android/libs/ev by really producing them; here, those the app builds in
place, which only a phone can produce: they are read from the source.
"""

import json
import re
import unittest
from pathlib import Path

HERE = Path(__file__).parent
APP = HERE.parents[2] / "android/app/src/main/java/fr/hexoria/volt/app"
TYPES = HERE.parents[2] / "android/libs/ev/src/main/java/fr/hexoria/volt/ev/telemetry/TelemetryTypes.kt"


def call(text, start):
    """The arguments of the call whose bracket opens at `start`."""
    depth = 0
    for i in range(start, len(text)):
        depth += {"(": 1, ")": -1}.get(text[i], 0)
        if depth == 0:
            return text[start:i]
    raise ValueError("unbalanced call")


def written():
    """(type, field) for each field literally named in a VoltTelemetry.emit of the app."""
    constants = dict(re.findall(r'const val (\w+) = "(\w+)"', TYPES.read_text("utf-8")))
    for path in sorted(APP.rglob("*.kt")):
        text = path.read_text("utf-8")
        for m in re.finditer(r"VoltTelemetry\.emit\(", text):
            args = call(text, m.end() - 1)
            name = re.search(r"TelemetryTypes\.(\w+)", args)
            if name:
                for field in re.findall(r'"(\w+)" to ', args):
                    yield constants[name.group(1)], field
        for m in re.finditer(r"fun sessionStart\(.*?return mapOf(?=\()", text, re.S):
            for field in re.findall(r'"(\w+)" to ', call(text, m.end())):
                yield "session_start", field


class SchemaTest(unittest.TestCase):
    def test_the_app_writes_only_described_fields(self):
        types = json.loads((HERE / "event_schema.json").read_text("utf-8"))["types"]
        found = set(written())
        self.assertGreater(len(found), 40, "the app's records were not found: has the code moved?")
        missing = sorted("%s.%s" % (t, f) for t, f in found
                         if f not in re.findall(r"[a-z][a-z0-9_]*", " ".join(types[t]["fields"])))
        self.assertEqual([], missing)


if __name__ == "__main__":
    unittest.main()
