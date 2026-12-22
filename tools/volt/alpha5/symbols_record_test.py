import os
import struct
import tempfile
import unittest

import symbols_record


class BuildIdTest(unittest.TestCase):
    def test_reads_the_gnu_build_id_note(self):
        bid = bytes(range(20))
        note = struct.pack("<III", 4, len(bid), 3) + b"GNU\x00" + bid
        with tempfile.NamedTemporaryFile(delete=False) as f:
            f.write(b"\x7fELF" + b"\x00" * 60 + note + b"\x00" * 8)
        try:
            self.assertEqual(bid.hex(), symbols_record.build_id(f.name))
        finally:
            os.unlink(f.name)


if __name__ == "__main__":
    unittest.main()
