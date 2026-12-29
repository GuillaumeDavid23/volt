"""Exercise car.sh's route comparison without an emulator."""

import pathlib
import subprocess
import tempfile
import unittest


class RouteReadTest(unittest.TestCase):
    def compare(self, mode):
        script = pathlib.Path(__file__).with_name("car.sh").read_text(encoding="utf-8")
        functions = script[script.index("keep_route() {"):script.index("# The badge follows")]
        mock = r'''
set -uo pipefail
VOLT_OUT=$1 VOLT_PKG=test CAR_USER=10 mode=same
adb() {
    if [ "$1" = shell ]; then
        case $mode in
            dead) return 1 ;;
            empty) echo 'Broadcast completed: result=0, data="0"' ;;
            missing) echo 'Broadcast completed: result=0' ;;
            *) printf 'Broadcast completed: result=0, data="3"\r\n' ;;
        esac
    else
        case $mode in
            short) printf 'a\nb\n' ;;
            readfail) printf 'a\nb\nb\n'; return 1 ;;
            none) return 1 ;;
            other) printf 'c\nd\nd\n' ;;
            *) printf 'a\nb\nb\n' ;;
        esac
    fi
}
keep_route proposed || exit 2
mode=$2
share proposed
'''
        with tempfile.TemporaryDirectory() as out:
            return subprocess.run(["bash", "-c", functions + mock, "test", out, mode], capture_output=True, text=True)

    def test_real_comparisons(self):
        for mode, expected in (("same", "100"), ("other", "0")):
            with self.subTest(mode=mode):
                result = self.compare(mode)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.strip(), expected)

    def test_unavailable_route_has_no_score(self):
        for mode in ("dead", "empty", "missing", "short", "readfail", "none"):
            with self.subTest(mode=mode):
                result = self.compare(mode)
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertEqual(result.stdout, "")


if __name__ == "__main__":
    unittest.main()
