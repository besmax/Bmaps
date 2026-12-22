# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


class PoiPanelTest(unittest.TestCase):
    def test_field_panel_uses_pane_inspection_without_changing_its_lifetime(self):
        lab = Path(__file__).resolve().parents[2] / "mirLab/kotlin/bes/max/bmaps/feature/viewer/lab"
        pane = (lab / "MirLabSplit.kt").read_text()
        self.assertIn("if (session.map.vector && !options.immersive)", pane)
        self.assertIn("LabPoiPanel(renderer", pane)
        panel = (lab / "VectorLabControls.kt").read_text().split("fun LabPoiPanel(", 1)[1]
        self.assertIn("VectorCategoryList(categories, renderer::setVectorCategoryVisible)", panel)
        self.assertIn("SelectedVectorDetails(renderer)", panel)
        self.assertNotIn("setVectorInspection(", panel)
