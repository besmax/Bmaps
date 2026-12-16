# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZIP_DEFLATED, ZipFile


COLLECTOR = Path(__file__).with_name("collect_packaged_sizes.py")
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")


class PackagedSizesTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.apk = Path(temp.name) / "sample.apk"
        self.executable = Path(temp.name) / "MirProbe"
        self.executable.write_bytes(b"simulator fixture")

    def package(self, skip=None, empty=None):
        with ZipFile(self.apk, "w") as archive:
            for index, abi in enumerate(ABIS, start=1):
                if skip != abi:
                    payload = b"" if empty == abi else bytes(range(index))
                    archive.writestr(f"lib/{abi}/libmir.so", payload)
                archive.writestr(f"lib/{abi}/libextra.so", b"a" * 100, ZIP_DEFLATED)
            archive.writestr("assets/lib/x86/libignored.so", b"unrelated")

    def collect(self):
        return subprocess.run(
            [sys.executable, COLLECTOR, self.apk, self.executable],
            capture_output=True, text=True,
        )

    def assert_failure(self, detail):
        result = self.collect()
        self.assertNotEqual(0, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn(detail, result.stderr)

    def test_sizes_use_packaged_entries_and_executable_file_bytes(self):
        self.package()
        result = self.collect()
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertEqual(17, report["simulator_executable_bytes"])
        self.assertEqual(set(ABIS), set(report["android"]))
        for index, abi in enumerate(ABIS, start=1):
            self.assertEqual({
                "uncompressed_bytes": index + 100,
                "compressed_bytes": index + 6,
                "libraries": {
                    "libmir.so": {"uncompressed_bytes": index, "compressed_bytes": index},
                    "libextra.so": {"uncompressed_bytes": 100, "compressed_bytes": 6},
                },
            }, report["android"][abi])

    def test_every_abi_requires_mir_even_when_other_libraries_exist(self):
        for abi in ABIS:
            with self.subTest(abi=abi):
                self.package(skip=abi)
                self.assert_failure(f"lib/{abi}/libmir.so")

    def test_empty_mir_library(self):
        self.package(empty="x86")
        self.assert_failure("lib/x86/libmir.so")

    def test_unavailable_apk(self):
        self.assert_failure(str(self.apk))
        self.apk.write_bytes(b"invalid archive")
        self.assert_failure(str(self.apk))

    def test_missing_empty_or_directory_simulator_input(self):
        self.package()
        self.executable.unlink()
        self.assert_failure(str(self.executable))
        self.executable.touch()
        self.assert_failure(str(self.executable))
        self.executable.unlink()
        self.executable.mkdir()
        self.assert_failure(str(self.executable))


if __name__ == "__main__":
    unittest.main()
