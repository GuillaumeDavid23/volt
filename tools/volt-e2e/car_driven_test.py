import os
import re
import subprocess
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))


class CarDrivenTest(unittest.TestCase):
    def test_each_step_reads_its_own_answer_and_the_log_keeps_them_all(self):
        with open(os.path.join(HERE, "car.sh"), encoding="utf-8") as script:
            text = script.read()
        functions = text[text.index("scenario_result() {"):text.index("# What the app itself says of the guidance")]
        with tempfile.TemporaryDirectory() as out:
            bash = f"""set -uo pipefail
              export VOLT_OUT={out} VOLT_PKG=p CAR_USER=10 ELECTRIC=e PETROL=p
              log() {{ echo "$*"; }}
              adb() {{ echo "Broadcast completed: result=0, data=\\"$answer\\""; [ "$answer" != none ]; }}
              {functions}
              for answer in ELECTRIC PETROL ELECTRIC ELECTRIC_PLUS none; do electric 62 > /dev/null; echo $?; done"""
            said = subprocess.run(["bash", "-c", bash], capture_output=True, text=True, check=True)
            self.assertEqual("0 1 0 1 1", re.sub(r"\s+", " ", said.stdout.strip()), said.stderr)
            with open(os.path.join(out, "scenario.txt"), encoding="utf-8") as log:
                self.assertEqual(5, len(log.readlines()))


if __name__ == "__main__":
    unittest.main()
