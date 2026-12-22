/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.render.mirHitPath
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class TiltPathTest {
    @Test fun linePassingBehindEyeKeepsItsVisibleSegment() {
        val camera = mirCamera(1, 0, MapConfig(TilePyramid(ZoomRange(0,6))),
            IntSize(900,600), MapViewport(scale = 16.0)).copy(pitch = 55)
        val path = MapPath("line", listOf(camera.viewport.center, MapPoint(.5,.95)), Color.Red)
        val frame = MirGraphicsFrame(900,600,emptyList()).withGeometry(camera, listOf(path), emptyList())
        assertSame(path, mirHitPath(frame, Offset(450f,550f), 1f))
        assertNull(mirHitPath(frame, Offset(300f,150f), 1f))
    }
}
