# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]


class MirBoundaryTest(unittest.TestCase):
    def test_kotlin_modules_do_not_import_host_code(self):
        for module in ("mir-core", "mir-compose"):
            for path in (ROOT / "mir" / module / "src").rglob("*.kt"):
                self.assertNotRegex(path.read_text(), r"(?m)^(?:import|package) bes\.max\.bmaps\b", str(path))

    def test_release_baseline_is_recorded(self):
        status = (ROOT / "docs/5_IMPLEMENTATION_PLAN.md").read_text()
        self.assertIn("2d55b9e", status)

    def test_native_entry_points_are_independent_of_host_package(self):
        for path in (ROOT / "mir/native/src").rglob("*.cpp"):
            self.assertNotRegex(path.read_text(), r"Java_bes_max_bmaps_|bes/max/bmaps/", str(path))

    def test_no_reference_engine_in_application(self):
        for directory in ("core", "domain", "feature"):
            for path in (ROOT / directory).glob("*/src/*/kotlin/**/*.kt"):
                self.assertNotRegex(path.read_text(), r"ovh\.plrapps\.mapcompose|requestMir\s*=", str(path))
        self.assertNotIn("mapcompose-mp", (ROOT / "gradle/libs.versions.toml").read_text())

    def test_graphics_notices_are_packaged_verbatim(self):
        packaged = ROOT / "feature/shell/src/commonMain/composeResources/files/third-party/bgfx"
        sources = list((ROOT / "mir/sample-assets/third-party/bgfx").glob("*.txt"))
        self.assertTrue(sources)
        for notice in sources:
            self.assertEqual(notice.read_bytes(), (packaged / notice.name).read_bytes())

    def test_application_consumes_mir_without_compiling_sample_sources(self):
        conventions = ROOT / "build-logic/src/main/kotlin/app.mir-renderer.gradle.kts"
        self.assertNotIn("mir-sample/src", conventions.read_text())
        self.assertNotIn("src/legacyMain", conventions.read_text())

    def test_map_engine_consumes_public_compose_host_from_the_catalog(self):
        conventions = (ROOT / 'build-logic/src/main/kotlin/app.mir-renderer.gradle.kts').read_text()
        self.assertIn('catalog.findLibrary("mir-compose")', conventions)
        self.assertNotIn('mir-compose/src', conventions)
        self.assertIn('module = "bes.max.mir:mir-compose"', (ROOT / 'gradle/libs.versions.toml').read_text())
        self.assertIn('module("bes.max.mir:mir-compose")', (ROOT / 'settings.gradle.kts').read_text())
        source = ROOT / 'core/map-engine/src/commonMain/kotlin'
        self.assertTrue(any('import bes.max.mir.compose.' in file.read_text()
                            for file in source.rglob('*.kt')))

    def test_surface_and_frame_examples_stay_discoverable(self):
        guide = (ROOT / 'mir/GUIDE.md').read_text()
        self.assertIn('MirSurfaceMap', guide)
        self.assertIn('TextureSlotCache', guide)
        for name in ('ComposeCookbookTest.kt', 'GraphicsFrameExampleTest.kt'):
            path, = (ROOT / 'mir').glob(f'mir-*/src/commonTest/**/{name}')
            self.assertIn(str(path.relative_to(ROOT / 'mir')), guide)
        for name in ('COOKBOOK.md', 'GUIDE.md'):
            for line in (ROOT / 'mir' / name).read_text().splitlines():
                if line.startswith('gradle ') and ':jvmTest' in line:
                    self.assertIn('-Pmir.mobile=false', line)
