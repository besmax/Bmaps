# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import hashlib
import io
import json
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest
from unittest.mock import patch

from . import prepare_mir


class PrepareMirTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.mir = Path(work.name) / "mir"
        self.cache = Path(work.name) / "cache"
        for directory in ("deps", "verification", "sample-assets/third-party/bgfx"):
            (self.mir / directory).mkdir(parents=True)
        verifier = "verification/prepare_bgfx.py"
        shutil.copyfile(prepare_mir.MIR / verifier, self.mir / verifier)
        revision = "ab" * 20
        self.url = f"https://codeload.github.com/bkaradzic/bgfx.cmake/tar.gz/{revision}"
        self.archive = self.cache / "bgfx.cmake.tar.gz"
        data = io.BytesIO()
        with tarfile.open(fileobj=data, mode="w:gz") as tar:
            tar.addfile(tarfile.TarInfo(f"bgfx.cmake-{revision}/CMakeLists.txt"))
        self.payload = data.getvalue()
        self.lock = self.mir / "deps/bgfx.lock.json"
        self.lock.write_text(json.dumps({
            "archives": [{
                "repository": "bkaradzic/bgfx.cmake", "revision": revision,
                "filename": self.archive.name, "sha256": hashlib.sha256(self.payload).hexdigest(),
            }],
            "notices": {},
        }))

    def test_prepare_fresh_then_reuse_verified_archive(self):
        def download(url, output):
            self.assertEqual(self.url, url)
            output.write_bytes(self.payload)

        with patch.object(prepare_mir, "download", side_effect=download) as fetch:
            prepare_mir.prepare(self.mir, self.cache)
            prepare_mir.prepare(self.mir, self.cache)
            fetch.assert_called_once()
        self.assertEqual(self.payload, self.archive.read_bytes())
        self.assertEqual(hashlib.sha256(self.lock.read_bytes()).hexdigest(),
                         (self.cache / "bgfx-src/.lock-sha256").read_text().strip())
        self.assertTrue((self.cache / "bgfx-src/bgfx.cmake/CMakeLists.txt").is_file())

    def test_rejects_bad_download_before_publishing(self):
        with patch.object(prepare_mir, "download", side_effect=lambda url, out: out.write_bytes(b"bad")):
            with self.assertRaisesRegex(ValueError, "SHA-256"):
                prepare_mir.prepare(self.mir, self.cache)
        self.assertEqual([], list(self.cache.iterdir()))

    def test_failed_transfer_leaves_no_partial_archive(self):
        def interrupted(url, output):
            output.write_bytes(b"partial")
            raise subprocess.CalledProcessError(18, "curl")

        with patch.object(prepare_mir, "download", side_effect=interrupted):
            with self.assertRaises(subprocess.CalledProcessError):
                prepare_mir.prepare(self.mir, self.cache)
        self.assertEqual([], list(self.cache.iterdir()))

    def test_sdk_packages_include_both_ndks_and_deduplicate_shared_tools(self):
        catalogs = [
            {"android-compileSdk": "37", "android-ndk": ndk, "native-cmake": "3.22.1"}
            for ndk in ("27.0", "28.2")
        ]
        self.assertCountEqual(
            ["platforms;android-37.0", "ndk;27.0", "ndk;28.2", "cmake;3.22.1"],
            prepare_mir.sdk_packages(catalogs),
        )

    def test_sdk_exposes_checked_cmake_and_ninja_to_following_steps(self):
        sdk = self.mir / "android"
        path_file = self.mir / "github-path"
        with patch.object(subprocess, "run") as run:
            prepare_mir.install_sdk(sdk, path_file)
        manager, cmake, ninja = run.call_args_list
        self.assertEqual(sdk / "cmdline-tools/latest/bin/sdkmanager", manager.args[0][0])
        tools = Path(path_file.read_text().strip())
        self.assertEqual(sdk / "cmake", tools.parent.parent)
        self.assertEqual("bin", tools.name)
        self.assertIn(f"cmake;{tools.parent.name}", manager.args[0])
        self.assertEqual([tools / "cmake", "--version"], cmake.args[0])
        self.assertEqual([tools / "ninja", "--version"], ninja.args[0])
        self.assertTrue(all(call.kwargs["check"] for call in run.call_args_list))
