/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.camera.point
import bes.max.bmaps.core.mapengine.render.reproject
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class MirRendererTest {
    @Test fun inFlightTileReadKeepsTheLastRasterAttachedToTheCamera() {
        val image = MirPixels(1,1,byteArrayOf(1,2,3,4))
        val frame = MirGraphicsFrame(100, 100, listOf(
            MirGraphicsQuad(image, floatArrayOf(0f,0f, 100f,0f, 100f,100f, 0f,100f), 1f),
        ))
        val moved = frame.reproject(MapWindow(0.0,0.0,1.0,1.0), MapWindow(.25,.25,.75,.75))
        assertSame(image, moved.draws.single().image)
        assertContentEquals(floatArrayOf(-50f,-50f, 150f,-50f, 150f,150f, -50f,150f), moved.draws.single().xy)
    }

    @Test fun standardBuildStartsWithMir() {
        assertTrue(MapRenderer().usesMir)
    }

    @Test fun cameraTranslationDoesNotMaterializeThePixelPyramid() {
        val pyramid = TilePyramid(ZoomRange(1, 52), columns = 2)
        val viewport = MapViewport(MapPoint(.25,.5), 4.0)
        val camera = mirCamera(5, 9, MapConfig(pyramid), IntSize(800, 600), viewport)
        assertEquals(MapWindow(.125,.3125,.375,.6875), camera.visibleWindow)
        assertEquals(5L, camera.session)
        assertEquals(9, camera.generation)
        assertEquals(viewport, camera.viewport)
        assertTrue(camera.fitScale > 0.0)
        assertEquals(.25, camera.point(400.0,300.0)?.x)
        assertNull(camera.point(-1.0,300.0))
    }
}
