#!/usr/bin/env python3
"""`emulator.sh idle` against a fake adb that plays a list of /proc/stat samples."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("emulator.sh")
ADB = """#!/usr/bin/env bash
n=$(cat "$SAMPLES.n" 2>/dev/null || echo 1)
echo $((n + 1)) > "$SAMPLES.n"
line=$(sed -n "${n}p" "$SAMPLES")
[ -n "$line" ] || line=$(tail -1 "$SAMPLES")
[ "$line" = none ] && exit 1
echo "cpu $line"
"""


def wait_idle(shares, timeout=30):
    """shares: idle share of each interval in %, None when adb does not answer. Returns output and samples read."""
    busy, idle, lines = 1000, 0, ["1000 0 0 0 0 0 0 0 0 0"]
    for share in shares:
        if share is None:
            lines.append("none")
            continue
        busy, idle = busy + 100 - share, idle + share
        lines.append(f"{busy} 0 0 {idle} 0 0 0 0 0 0")
    with tempfile.TemporaryDirectory() as home:
        sdk = Path(home, "sdk/platform-tools")
        sdk.mkdir(parents=True)
        adb = sdk / "adb"
        adb.write_text(ADB)
        adb.chmod(0o755)
        samples = Path(home, "samples")
        samples.write_text("\n".join(lines) + "\n")
        env = dict(os.environ, HOME=home, ANDROID_HOME=str(Path(home, "sdk")), SAMPLES=str(samples), CI="true",
                   VOLT_IDLE_STEP_S="0.01", VOLT_IDLE_TIMEOUT_S=str(timeout))
        run = subprocess.run(["bash", str(SCRIPT), "idle"], env=env, capture_output=True, text=True, timeout=60)
        return run, int(Path(f"{samples}.n").read_text()) - 1


class EmulatorIdleTest(unittest.TestCase):
    def test_waits_for_two_calm_samples_in_a_row(self):
        run, read = wait_idle([0, 5, 80, 10, 60, 90, 0])
        self.assertEqual(0, run.returncode, run.stderr)
        self.assertIn("Device idle", run.stdout)
        self.assertEqual(7, read)

    def test_a_silent_adb_is_not_a_calm_device(self):
        run, read = wait_idle([None, 0, 70, 70])
        self.assertIn("Device idle", run.stdout, run.stderr)
        self.assertEqual(5, read)

    def test_a_device_that_stays_busy_does_not_block(self):
        run, _ = wait_idle([3], timeout=1)
        self.assertEqual(0, run.returncode, run.stderr)
        self.assertIn("WARN the device is still busy", run.stdout)


if __name__ == "__main__":
    unittest.main()
