# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise offline preparation and link a host consumer without initializing graphics."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

MIR = Path(__file__).resolve().parents[1]
PREPARE = MIR / "verification/prepare_bgfx.py"
LOCK = MIR / "deps/bgfx.lock.json"


class BgfxDependenciesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="mir-m18-")
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.cache = self.root / "cache"
        self.cache.mkdir()
        self.env = dict(os.environ, MIR_DEPS_DIR=str(self.cache))

    def command(self, *args, error=None):
        result = subprocess.run(
            args, env=self.env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True
        )
        if error is None:
            self.assertEqual(result.returncode, 0, result.stdout)
        else:
            self.assertNotEqual(result.returncode, 0, result.stdout)
            self.assertIn(error, result.stdout)
        return result.stdout

    def configure(self, source, build, *options, error=None):
        return self.command(
            "cmake", "-S", str(source), "-B", str(build), "-G", "Ninja",
            "-DBUILD_TESTING=OFF", *options, error=error,
        )

    def test_default_configures_with_an_empty_cache(self):
        build = self.root / "default"
        self.configure(MIR, build)
        targets = self.command("cmake", "--build", str(build), "--target", "help")
        self.assertNotIn("bgfx:", targets)
        self.assertEqual(list(self.cache.iterdir()), [])

    def test_opt_in_requires_explicit_preparation(self):
        self.configure(
            MIR, self.root / "unprepared", "-DMIR_BGFX=ON", error="prepare_bgfx.py"
        )
        self.assertEqual(list(self.cache.iterdir()), [])
        self.command(sys.executable, str(PREPARE), error="missing archive")
        self.assertEqual(list(self.cache.iterdir()), [])

    def test_verified_archives_notices_and_host_link(self):
        archives = json.loads(LOCK.read_text())["archives"]
        first = self.cache / archives[0]["filename"]
        first.write_bytes(b"corrupted archive")
        for archive in archives[1:]:
            name = archive["filename"]
            os.link(ARCHIVES / name, self.cache / name)
        self.command(sys.executable, str(PREPARE), error="SHA-256 mismatch")
        self.assertEqual({entry.name for entry in self.cache.iterdir()},
                         {entry["filename"] for entry in archives})
        first.unlink()
        os.link(ARCHIVES / first.name, first)

        self.command(sys.executable, str(PREPARE), "--check")
        self.command(sys.executable, str(PREPARE))
        self.command(sys.executable, str(PREPARE))
        source = self.root / "consumer"
        source.mkdir()
        (source / "CMakeLists.txt").write_text(f"""
cmake_minimum_required(VERSION 3.22)
project(BgfxConsumer LANGUAGES C CXX)
add_subdirectory("{MIR}" mir)
add_executable(bgfx_link_test "{MIR / 'native/tests/graphics/bgfx/bgfx_link_test.cpp'}")
target_link_libraries(bgfx_link_test PRIVATE bgfx)
""")
        build = self.root / "build"
        self.configure(source, build, "-DMIR_BGFX=ON", "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON")
        commands = json.loads((build / "compile_commands.json").read_text())
        bgfx_sources = [Path(command["file"]) for command in commands
                        if Path(command["file"]).name == "bgfx.cpp"]
        self.assertEqual(len(bgfx_sources), 1)
        self.assertIn(self.cache, bgfx_sources[0].parents)
        self.command("cmake", "--build", str(build), "--target", "bgfx_link_test", "--parallel", "4")
        self.command(str(build / "bgfx_link_test"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archives", type=Path, required=True)
    args, unittest_args = parser.parse_known_args()
    ARCHIVES = args.archives.resolve()
    unittest.main(argv=[sys.argv[0], *unittest_args])
