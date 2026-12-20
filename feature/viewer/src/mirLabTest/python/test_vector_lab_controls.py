# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[5]


def source(module, filename):
    return next((ROOT / module).rglob(filename)).read_text()


class VectorLabIntegrationTest(unittest.TestCase):
    def test_tile_trials_are_localized_and_lab_only(self):
        lab = source("feature/viewer/src/mirLab", "VectorLabControls.kt")
        self.assertIn("renderer::setTileTrial", lab)
        self.assertNotIn("setTileTrial", source("feature/viewer/src/noLab", "VectorLabControls.kt"))
        for locale in ("values", "values-ru"):
            strings = ROOT / "feature/viewer/src/mirLab/composeResources" / locale / "labdiag.xml"
            for name in ("trial_adaptive", "trial_standard", "trial_fixed", "trial_busy", "trial_effective"):
                self.assertIn(f'name="lab_{name}"', strings.read_text())

    def test_inertia_switch_is_localized_and_lab_only(self):
        lab = source("feature/viewer/src/mirLab", "VectorLabControls.kt")
        self.assertIn("renderer::setAdaptiveInertia", lab)
        self.assertIn("renderer.adaptiveInertia.collectAsStateWithLifecycle()", lab)
        self.assertNotIn("setAdaptiveInertia", source("feature/viewer/src/noLab", "VectorLabControls.kt"))
        for locale in ("values", "values-ru"):
            strings = ROOT / "feature/viewer/src/mirLab/composeResources" / locale / "labdiag.xml"
            self.assertIn('name="lab_adaptive_inertia"', strings.read_text())

    def test_saved_controls_wrap_inside_the_side_buttons(self):
        saved = source("feature/viewer/src/commonMain", "ViewerScreen.kt")
        controls = saved.split("activeLayers.supportsVectorDetail()", 1)[1].split("ViewerMapControls(", 1)[0]
        self.assertIn("FlowRow(", controls)
        self.assertIn("horizontal = 72.dp", controls)

    def test_online_and_saved_screens_mount_the_same_diagnostic_controls(self):
        app = source("shared/src/commonMain", "App.kt")
        online = source("feature/constructor/src/commonMain", "FullScreenMap.kt")
        saved = source("feature/viewer/src/commonMain", "ViewerScreen.kt")
        self.assertIn("vectorLabControls = { VectorLabControls(it) }", app)
        self.assertIn("vectorLabControls(renderer)", online.split("if (vectorControls)", 1)[1])
        self.assertIn("VectorLabControls(renderer)", saved.split("activeLayers.supportsVectorDetail()", 1)[1])

    def test_inspection_is_scoped_to_open_diagnostics_and_disposed_with_the_screen(self):
        controls = source("feature/viewer/src/mirLab", "VectorLabControls.kt")
        inactive = controls.index("if (panel == VectorLabPanel.Closed) return")
        attach = controls.index("renderer.setVectorInspection(true)")
        self.assertLess(inactive, attach)
        self.assertIn("onDispose { renderer.setVectorInspection(false) }", controls[attach:])

    def test_normal_profile_omits_diagnostic_ui_and_renderer_mutations(self):
        controls = source("feature/viewer/src/noLab", "VectorLabControls.kt")
        self.assertIn("fun VectorLabControls(", controls)
        self.assertIn("= Unit", controls)
        self.assertNotIn("setVector", controls)
