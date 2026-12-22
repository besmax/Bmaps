/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PerspectiveGraphicsPreviewTest {
    @Test fun tiltedCoverageAndSubmittedProjection() {
        val camera = mirCamera(1, 0, MapConfig(TilePyramid(ZoomRange(0, 3))),
            IntSize(640, 480), MapViewport(scale = 8.0))
        val expanded = camera.copy(pitch = 55).coverageWindow
        assertTrue(expanded.left < camera.visibleWindow.left)
        assertTrue(expanded.top < camera.visibleWindow.top)
        val frame = MirGraphicsFrame(640, 480, emptyList())
        val source = assertNotNull(GraphicsPreview(MapGraphicsMode.Perspective, .5f, .5f, 42)
            .admit(frame, MirSlotCache()))
        val lab = VectorInspectionState()
        lab.confirm(frame, source.staged.frame, source)
        assertEquals(42, lab.acceptedGraphics.value?.view?.pitch)
        lab.detach(frame)
        assertNull(lab.acceptedGraphics.value)
    }
}
