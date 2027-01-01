#!/usr/bin/env python3
"""The Vulkan shaders of the app are those of the sources: data/vulkan_shaders is built by hand from libs/shaders/GL
(tools/unix/generate_vulkan_shaders.sh). Forgotten on 25/12/2026, the app closed as soon as the map was drawn.
"""
import glob
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SHADERS = os.path.join(ROOT, "libs/shaders")
PACK = os.path.join(ROOT, "data/vulkan_shaders")
AGAIN = "shaders changed: run tools/unix/generate_vulkan_shaders.sh and commit data/vulkan_shaders"


def glslc():
    """The compiler of the newest Android NDK of this machine: it gives the same bytes from r28 to r29."""
    sdk = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), os.path.expanduser("~/Android/Sdk")]
    found = [p for d in filter(None, sdk) for p in glob.glob(os.path.join(d, "ndk/*/shader-tools/*/glslc"))]
    return max(found, key=lambda p: [int(n) for n in re.findall(r"/ndk/([\d.]+)/", p)[0].split(".")], default=None)


class ShadersTest(unittest.TestCase):
    def test_every_program_is_in_the_pack(self):
        with open(os.path.join(SHADERS, "GL/shader_index.txt")) as f:
            index = [line.split()[0] for line in f if line.strip()]
        with open(os.path.join(SHADERS, "programs.hpp")) as f:
            body = re.search(r"enum class Program\s*\{(.*?)\bProgramsCount", f.read(), re.S)[1]
        programs = re.findall(r"^\s*(\w+)", re.sub(r"//.*", "", body), re.M)
        self.assertEqual(programs, index)
        with open(os.path.join(PACK, "reflection.json")) as f:
            self.assertEqual(len(programs), len(json.load(f)), AGAIN)

    def test_the_pack_comes_from_these_sources(self):
        compiler = glslc()
        if not compiler:
            self.assertFalse(os.environ.get("CI"), "no Android NDK on this runner: nothing would be checked")
            self.skipTest("no Android NDK here")
        with tempfile.TemporaryDirectory() as out:
            subprocess.run([sys.executable, os.path.join(SHADERS, "vulkan_shaders_preprocessor.py"),
                            os.path.join(SHADERS, "GL"), "shader_index.txt", "shaders_lib.glsl", out, compiler, "empty"],
                           check=True, stdout=subprocess.DEVNULL)
            for name in ("reflection.json", "shaders_pack.spv"):
                with open(os.path.join(out, name), "rb") as new, open(os.path.join(PACK, name), "rb") as kept:
                    self.assertTrue(new.read() == kept.read(), f"{name}: {AGAIN}")


if __name__ == "__main__":
    unittest.main()
