# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import re
import unittest


class MirSurfaceSessionTest(unittest.TestCase):
    def test_native_surface_is_keyed_by_renderer_and_session(self):
        source = (Path(__file__).resolve().parents[1] / "core/map-engine/src/commonMain/kotlin"
                  / "bes/max/bmaps/core/mapengine/RasterMap.kt").read_text(encoding="utf-8")
        # A session counter is local to its renderer and changes even on a same-generation resize.
        keyed_surface = r"\bkey\(\s*renderer\s*,\s*scene\.camera\.session\s*\)\s*\{\s*MirGraphicsSurface\("
        self.assertIsNotNone(re.search(keyed_surface, source), "A replacement session must recreate the native view")
