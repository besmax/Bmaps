# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


def source(source_set, filename):
    root = Path(__file__).resolve().parents[1] / "core/map-engine/src"
    return (root / source_set / "kotlin/bes/max/bmaps/core/mapengine" / filename).read_text(encoding="utf-8")


class MirSurfaceSessionTest(unittest.TestCase):
    def test_resize_retains_the_surface_across_a_pending_presentation(self):
        raster = source("commonMain", "integration/MapView.kt")
        self.assertRegex(raster, r"key\(renderer, generation\)")
        self.assertIn("if (generation != null)", raster)
        self.assertRegex(raster, r"MirGraphicsSurface\(scene\?\.camera\?\.session, overlays\?\.frame")
        self.assertNotRegex(raster, r"key\([^)]*camera\.session")

    def test_each_host_uses_the_shared_surface_session(self):
        for platform, source_set in (("android", "mirAndroid"), ("ios", "mirIos")):
            with self.subTest(platform=platform):
                host = source(source_set, f"render/MirGraphicsSurface.{platform}.kt")
                self.assertIn("it.update(session, frame)", host)
                self.assertIn("sessionState = MirSurfaceSession()", host)
                self.assertIn("sessionState.update(", host)
                self.assertIn("sessionState.fail(unavailable)", host)
