# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import warnings
import zipfile


SCRIPT = Path(__file__).with_name("check_mir_lab_assets.py")
SOURCE = SCRIPT.resolve().parents[1] / "feature/viewer/src/mirLab/composeResources/files/lab"
RESOURCE = "composeResources/bmaps.feature.viewer.generated.resources/files/lab/"


class MirLabAssetsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.assets = {path.name: path.read_bytes() for path in SOURCE.iterdir()}

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def package(self, platform, assets):
        if platform == "ios":
            app = self.root / "Bmaps.app"
            app.mkdir()
            (app / "Info.plist").write_bytes(b"fixture")
            directory = app / "compose-resources" / RESOURCE
            directory.mkdir(parents=True)
            for name, data in assets.items():
                (directory / name).write_bytes(data)
            return app
        apk = self.root / "Bmaps.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("AndroidManifest.xml", b"fixture")
            for name, data in assets.items():
                archive.writestr("assets/" + RESOURCE + name, data)
        return apk

    def run_check(self, artifact, expect="lab"):
        return subprocess.run([sys.executable, "-B", SCRIPT, "--expect", expect, artifact],
                              text=True, capture_output=True)

    def test_pinned_payloads_pass_for_both_platforms_and_fail_normal_mode(self):
        for platform in ("android", "ios"):
            artifact = self.package(platform, self.assets)
            result = self.run_check(artifact)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn("341", result.stdout)
            self.assertNotEqual(0, self.run_check(artifact, "normal").returncode)

    def test_normal_artifacts_pass_and_lab_requires_all_six(self):
        for platform in ("ios", "android"):
            artifact = self.package(platform, {})
            result = self.run_check(artifact, "normal")
            self.assertEqual(0, result.returncode, result.stderr)
            missing = self.run_check(artifact)
            self.assertNotEqual(0, missing.returncode)
            for name in self.assets:
                self.assertIn(name, missing.stderr)

    def test_normal_apk_excludes_offline_renderer_selector(self):
        artifact = self.package("android", {})
        viewer = "assets/composeResources/bmaps.feature.viewer.generated.resources"
        with zipfile.ZipFile(artifact, "a") as archive:
            archive.writestr(f"{viewer}/values-ru/offline_renderer.commonMain.cvr", b"selector")
        self.assertNotEqual(0, self.run_check(artifact, "normal").returncode)

    def test_normal_apk_rejects_stale_lab_strings_even_when_media_are_gone(self):
        artifact = self.package("android", {})
        viewer = "assets/composeResources/bmaps.feature.viewer.generated.resources"
        with zipfile.ZipFile(artifact, "a") as archive:
            archive.writestr(f"{viewer}/values/strings.commonMain.cvr", b"viewer strings")
        self.assertEqual(0, self.run_check(artifact, "normal").returncode)
        with zipfile.ZipFile(artifact, "a") as archive:
            for locale in ("values", "values-ru"):
                archive.writestr(f"{viewer}/{locale}/labtour.commonMain.cvr", b"lab strings")
        result = self.run_check(artifact, "normal")
        self.assertNotEqual(0, result.returncode)
        for locale in ("values", "values-ru"):
            self.assertIn(f"{locale}/labtour.commonMain.cvr", result.stderr)

    def test_changed_credits_and_replaced_photo_each_fail_their_own_pin(self):
        changed = dict(self.assets, **{"credits.txt": b"replacement hashes", "photo1.jpg": self.assets["photo0.jpg"]})
        result = self.run_check(self.package("ios", changed))
        self.assertNotEqual(0, result.returncode)
        for name in ("credits.txt", "photo1.jpg"):
            self.assertRegex(result.stderr, name + r".*SHA-256")

    def test_rejects_missing_extra_and_truncated_world_records(self):
        data = self.assets["world.bin"]
        end = 4 + int.from_bytes(data[:4], "big")
        for world, error in ((data[end:], "340"), (data + data[:end], "342"), (data[:-1], "truncated")):
            result = self.run_check(self.package("android", {**self.assets, "world.bin": world}))
            self.assertNotEqual(0, result.returncode)
            self.assertRegex(result.stderr, "world.bin.*" + error)

    def test_photo_rejects_metadata_before_and_after_scan_and_wrong_dimensions(self):
        photo = self.assets["photo0.jpg"]
        for marker in (0xE1, 0xED, 0xFE):
            segment = bytes([255, marker]) + struct.pack(">H", 6) + b"test"
            for index in (2, len(photo) - 2):
                changed = photo[:index] + segment + photo[index:]
                result = self.run_check(self.package("android", {**self.assets, "photo0.jpg": changed}))
                self.assertNotEqual(0, result.returncode)
                self.assertRegex(result.stderr, r"photo0.jpg.*metadata")
        world = self.assets["world.bin"]
        tile = world[4:4 + int.from_bytes(world[:4], "big")]
        result = self.run_check(self.package("android", {**self.assets, "photo2.jpg": tile}))
        self.assertRegex(result.stderr, r"photo2.jpg.*480")

    def test_duplicate_misplaced_and_unlisted_lab_files_fail(self):
        artifact = self.package("android", self.assets)
        with warnings.catch_warnings(), zipfile.ZipFile(artifact, "a") as archive:
            warnings.simplefilter("ignore", UserWarning)
            archive.writestr("assets/" + RESOURCE + "credits.txt", self.assets["credits.txt"])
            archive.writestr("other/files/lab/world.bin", self.assets["world.bin"])
            archive.writestr("assets/" + RESOURCE + "original.jpg", b"unlisted")
        result = self.run_check(artifact)
        self.assertNotEqual(0, result.returncode)
        for name in ("credits.txt", "other/files/lab/world.bin", "original.jpg"):
            self.assertIn(name, result.stderr)

    def test_normal_rejects_diagnostics_in_code_without_assets(self):
        apk = self.package("android", {})
        with zipfile.ZipFile(apk, "a") as archive:
            archive.writestr("classes2.dex", b"files/lab/world.bin")
        app = self.package("ios", {})
        (app / "Bmaps.debug.dylib").write_bytes("lab_entry_hint".encode("utf-16le"))
        for artifact in (apk, app):
            result = self.run_check(artifact, "normal")
            self.assertIn("lab code", result.stderr)

    def test_normal_rejects_renamed_diagnostic_table(self):
        app = self.package("ios", {})
        (app / "strings.commonMain.cvr").write_bytes(b"version:0\nstring|lab_diag_actual_presentation|YWJj")
        self.assertNotEqual(0, self.run_check(app, "normal").returncode)

    def test_lab_profile_requires_diagnostic_tables_with_the_map(self):
        from check_mir_lab_assets import check_package
        app = self.package("ios", self.assets)
        errors = check_package(app, "lab", require_ui=True)
        self.assertTrue(any("labdiag.commonMain.cvr" in error for error in errors))
        tables = app / "compose-resources" / RESOURCE.split("files/")[0] / "values"
        tables.mkdir()
        for name in ("lab", "labdiag", "labart", "labtour", "labadmission"):
            (tables / f"{name}.commonMain.cvr").write_bytes(b"version:0\nstring|lab_entry|YWJj")
        self.assertEqual([], check_package(app, "lab", require_ui=True))

    def test_normal_detects_non_string_lab_keys_in_shared_tables(self):
        app = self.package("ios", {})
        table = app / "strings.commonMain.cvr"
        table.write_bytes(b"version:0\nplurals|collab_examples|other:YWJj")
        self.assertEqual(0, self.run_check(app, "normal").returncode)
        for kind in ("plurals", "string-array"):
            with self.subTest(kind=kind):
                table.write_bytes(f"version:0\n{kind}|lab_examples|YWJj".encode())
                self.assertIn("lab strings", self.run_check(app, "normal").stderr)
