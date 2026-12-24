# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import tomllib
import unittest


ROOT = Path(__file__).resolve().parents[1]


class PublishedMirTest(unittest.TestCase):
    def test_release_pin_is_independent_of_an_unpublished_candidate(self):
        catalog = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text())
        self.assertRegex(catalog["versions"]["mirPublished"], r"^\d+\.\d+\.\d+(?:-[a-z]+\d+)?$")
        for module in ("mir-core", "mir-compose"):
            entry = catalog["libraries"]["published-" + module]
            self.assertEqual("io.github.besmax.mir:" + module, entry["module"])
            self.assertEqual("mirPublished", entry["version"]["ref"])
