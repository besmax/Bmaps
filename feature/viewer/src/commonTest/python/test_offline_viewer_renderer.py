# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


SRC = Path(__file__).resolve().parents[2]


class OfflineViewerWiringTest(unittest.TestCase):
    def test_every_viewer_uses_the_default_renderer_without_a_selector(self):
        sources = list((SRC / "commonMain").rglob("*.kt")) + list((SRC / "noLab").rglob("*.kt"))
        text = "\n".join(source.read_text() for source in sources)
        self.assertIn("RasterMapRenderer()", text)
        for source in sources:
            self.assertNotRegex(source.read_text(), r"RasterMapRenderer\(\s*[^)\s]", str(source))
        for obsolete in ("OfflineRendererControl", "setOfflineMir", "offlineFallbackMessage", "referenceHandoffMax"):
            self.assertFalse(obsolete in text, obsolete)

    def test_review_observes_replacement_and_offers_map_retry(self):
        screen = next((SRC / "commonMain").rglob("ActivityDetailsScreen.kt")).read_text()
        self.assertIn("map.activeRenderer.collectAsStateWithLifecycle()", screen)
        self.assertIn("map::retry", screen)
        self.assertIn("ActivityDetailsMap(renderer,", screen)

    def test_location_and_navigation_join_the_real_annotations_after_clustering(self):
        content = next((SRC / "commonMain").rglob("ViewerMapContent.kt")).read_text()
        self.assertIn("location.markers + activityMarkers", content)
        self.assertIn("pins + otherMarkers", content)
        clusters = next((SRC / "commonMain").rglob("AnnotationClusterer.kt")).read_text()
        self.assertIn("it.value.id != selectedId", clusters)
