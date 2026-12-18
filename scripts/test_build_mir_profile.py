# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import subprocess
import sys
import unittest


SCRIPT = Path(__file__).with_name("build_mir_profile.py")


class ProfileTest(unittest.TestCase):
    def preview(self, *args):
        return subprocess.run([sys.executable, "-B", SCRIPT, "--dry-run", *args],
                              text=True, capture_output=True, check=True).stdout

    def test_android_defaults_to_normal_release(self):
        normal = self.preview("android")
        self.assertIn("-Pmir.lab=false", normal)
        self.assertIn(":androidApp:assembleRelease", normal)
        self.assertIn("normal/release/androidApp-release.apk", normal)
        lab = self.preview("android", "--configuration", "Debug", "--profile", "lab")
        self.assertIn("-Pmir.lab=true", lab)
        self.assertIn(":androidApp:assembleDebug", lab)
        self.assertIn("lab/debug/androidApp-debug.apk", lab)

    def test_ios_isolated_products_and_explicit_settings(self):
        for profile in ("normal", "lab"):
            options = [] if profile == "normal" else ["--profile", profile]
            command = self.preview("ios", *options)
            self.assertIn("BMAPS_MIR_LAB=" + ("true" if options else "false"), command)
            self.assertIn("-configuration Release", command)
            self.assertIn(profile + "/DerivedData", command)
            self.assertIn("Release-iphonesimulator/Bmaps.app", command)

    def test_failed_ios_verification_removes_product_from_success_path(self):
        import tempfile
        from unittest.mock import patch
        import build_mir_profile as profile

        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp) / "build/mir-profiles/normal/DerivedData/Build/Products"
            app = directory / "Release-iphonesimulator/Bmaps.app"
            app.mkdir(parents=True)
            (app / "Info.plist").write_bytes(b"fixture")
            (app / "Bmaps").write_bytes(b"files/lab/world.bin")
            with patch.object(profile, "ROOT", Path(tmp)), patch.object(sys, "argv", ["profile", "ios"]), \
                    patch.object(profile.subprocess, "run") as run:
                with self.assertRaisesRegex(SystemExit, "lab code"):
                    profile.main()
                run.assert_called_once()
            self.assertFalse(app.exists())
