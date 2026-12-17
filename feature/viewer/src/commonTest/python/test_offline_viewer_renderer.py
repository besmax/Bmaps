# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


SRC = Path(__file__).resolve().parents[2]


class OfflineViewerWiringTest(unittest.TestCase):
    def test_only_acceptance_source_set_has_renderer_selector(self):
        def selector(flavor):
            return next((SRC / flavor).rglob("OfflineRendererControl.kt")).read_text()

        self.assertIn("FilterChip", selector("mirLab"))
        self.assertNotIn("FilterChip", selector("noLab"))
        dialog = next((SRC / "commonMain").rglob("ViewerLayersDialog.kt")).read_text()
        self.assertIn("OfflineRendererControl(", dialog)

    def test_fallback_receives_view_size_before_a_camera_and_selector_is_offline_only(self):
        content = next((SRC / "commonMain").rglob("ViewerMapContent.kt")).read_text()
        self.assertIn("onSizeChanged(model::mapLayoutChanged)", content)
        dialog = next((SRC / "commonMain").rglob("ViewerLayersDialog.kt")).read_text()
        self.assertIn("if (ordinaryOffline)", dialog)

    def test_location_and_navigation_join_the_real_annotations_after_clustering(self):
        content = next((SRC / "commonMain").rglob("ViewerMapContent.kt")).read_text()
        self.assertIn("location.markers + activityMarkers", content)
        self.assertIn("pins + otherMarkers", content)
        clusters = next((SRC / "commonMain").rglob("AnnotationClusterer.kt")).read_text()
        self.assertIn("it.value.id != selectedId", clusters)
