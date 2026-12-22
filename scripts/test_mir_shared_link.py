# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
PROBE = "_mir_probe_start"
M21 = "_mir_bgfx_start"


class SharedLinkConfigurationTest(unittest.TestCase):
    def test_shared_has_opt_in_link_root_and_composite_dependency(self):
        convention = (ROOT / "build-logic/src/main/kotlin/app.shared.gradle.kts").read_text(encoding="utf-8")
        catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        self.assertIn('gradleProperty("mir.linkSmoke")', convention)
        self.assertIn('if (mirLinkSmoke)', convention)
        self.assertIn('gradleProperty("mir.mobile")', convention)
        self.assertIn('gradleProperty("mir.samples")', convention)
        self.assertIn('framework("mirLinkSmoke",', convention)
        self.assertIn('baseName = "SharedMirLinkSmoke"', convention)
        self.assertIn('isStatic = false', convention)
        self.assertIn(f'"-u", "{PROBE}"', convention)
        self.assertIn('sourceSets.named("iosMain")', convention)
        self.assertIn('api(mirCore)', convention)
        self.assertIn('export(mirCore)', convention)
        self.assertIn('module = "bes.max.mir:mir-core"', catalog)

    def test_framework_forces_both_start_symbols_without_iokit(self):
        convention = (ROOT / "build-logic/src/main/kotlin/app.shared.gradle.kts").read_text(encoding="utf-8")
        self.assertNotIn('"IOKit"', convention)
        for symbol in (PROBE, M21):
            with self.subTest(symbol=symbol):
                self.assertIn(f'"-u", "{symbol}"', convention)


if __name__ == "__main__":
    unittest.main()
