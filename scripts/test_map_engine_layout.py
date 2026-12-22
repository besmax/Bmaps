# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import re
import unittest

ENGINE = Path(__file__).resolve().parents[1] / "core/map-engine/src"
PACKAGE = "bes.max.bmaps.core.mapengine"


class MapEngineLayoutTest(unittest.TestCase):
    def test_map_entry_points_cover_both_tile_kinds(self):
        root = ENGINE / "commonMain/kotlin" / PACKAGE.replace(".", "/")
        for name in ("integration/MapView", "integration/MapRenderer", "MapConfig"):
            self.assertTrue((root / (name + ".kt")).is_file(), name)
        for path in ENGINE.rglob("*.kt"):
            self.assertNotRegex(path.read_text(), r"\bRaster(Map\w*|Layer|TileSession|TileBytes|Renderer\w*)\b", str(path))
