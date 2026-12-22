# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


ENGINE = Path(__file__).resolve().parents[1] / "core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine"


class RenderingOwnershipTest(unittest.TestCase):
    def test_frame_and_label_code_do_not_import_diagnostic_controls(self):
        for name in ("graphics/FrameSubmission.kt", "vector/MapVectorName.kt", "graphics/SceneTexture.kt"):
            with self.subTest(name=name):
                self.assertNotIn("mapengine.diagnostics.", (ENGINE / name).read_text(encoding="utf-8"))

    def test_mobile_hosts_confirm_with_the_production_session(self):
        for target in ("Android", "Ios"):
            root = Path(str(ENGINE).replace("/commonMain/", f"/mir{target}/"))
            host = (root / f"render/MirGraphicsSurface.{target.lower()}.kt").read_text(encoding="utf-8")
            self.assertIn("frames.confirm(", host)
            self.assertIn("frames.detach(", host)
            self.assertNotIn("lab.confirm(", host)


if __name__ == "__main__":
    unittest.main()
