# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]


class MirDistributionTest(unittest.TestCase):
    def test_artifact_mode_excludes_composite_and_other_repositories(self):
        settings = (ROOT / "settings.gradle.kts").read_text()
        self.assertIn('providers.gradleProperty("bmaps.mirRepository")', settings)
        self.assertIn('filter { includeGroup("bes.max.mir") }', settings)
        self.assertIn("exclusiveContent {", settings)
        self.assertIn("directory.isAbsolute && directory.isDirectory", settings)
        self.assertRegex(settings, r'if \(mirRepository == null\) \{\s+includeBuild\("mir"\)')
        self.assertIn('providers.gradleProperty("mir.direct")', settings)
        self.assertIn('providers.gradleProperty("mir.driver")', settings)
