/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapPathTexture
import bes.max.bmaps.core.mapengine.overlay.hitPathTexture
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PathFringeTest {
    private fun quad(size: Float, column: Int): MirGraphicsQuad {
        val image = MirPixels(3, 3, ByteArray(36).apply { this[(3 + column) * 4 + 3] = -1 })
        return MirGraphicsQuad(image, floatArrayOf(0f,0f,size,0f,size,size,0f,size), 1f)
    }

    @Test fun toleranceReachesClampedEdgeAndBilinearFringe() {
        assertTrue(quad(30f, 2).hitPathTexture(Offset(30.8f, 24f), 1f))
        assertTrue(quad(150f, 1).hitPathTexture(Offset(125.6f, 110f), 1f))
        assertFalse(quad(150f, 1).hitPathTexture(Offset(125.6f, 110f), .5f))
        assertFalse(quad(150f, 1).hitPathTexture(Offset(Float.NaN, 110f), 1f))
    }

    @Test fun collapsedTextureFallsBackToAStroke() {
        val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(0, 0)), MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
            IntSize(100, 100), fitScale = 1.0, maxScale = 16.0)
        val points = listOf(MapPoint(.25, .5), MapPoint(.75, .5))
        val image = MirPixels(2, 2, ByteArray(16) { -1 })
        val texture = MapPathTexture(points, MapWindow(.25, .5, .75, .5), image)
        val path = MapPath("a", points, Color.Red, texture = texture)
        val frame = MirGraphicsFrame(100, 100, emptyList()).withGeometry(camera, listOf(path), emptyList())
        assertEquals(1, frame.frame.draws.single().image.width)
    }
}
