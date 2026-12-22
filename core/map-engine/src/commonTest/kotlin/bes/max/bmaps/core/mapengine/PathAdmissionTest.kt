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
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.mirHitPath
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PathAdmissionTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
        IntSize(100, 100), fitScale = 1.0, maxScale = 16.0,
    )
    private val frame = MirGraphicsFrame(100, 100, emptyList())

    @Test fun preparedTextureDoesNotConsumeTheTessellationBudget() {
        val points = List(100_000) { MapPoint(it / 100_000.0, .3) }
        val image = MirPixels(2, 2, ByteArray(16).apply { this[3] = -1 })
        val texture = MapPathTexture(points, MapWindow(.0, .0, 1.0, 1.0), image)
        val route = MapPath("a", points, Color.Red, texture = texture)
        val next = MapPath("b", listOf(MapPoint(.25, .6), MapPoint(.75, .6)), Color.Blue)
        val scene = frame.withGeometry(camera, listOf(route, next), emptyList())
        assertSame(next, mirHitPath(scene, Offset(50f, 60f), 0f))
        val rotated = frame.withGeometry(camera.copy(viewport = MapViewport(rotation = 90.0)), listOf(route), emptyList())
        assertSame(route, mirHitPath(rotated, Offset(75f, 25f), 0f))
        assertNull(mirHitPath(rotated, Offset(25f, 25f), 0f))
    }

    @Test fun transparentPathCannotKeepItsTextureVisible() {
        val points = listOf(MapPoint(.0, .0), MapPoint(1.0, 1.0))
        val texture = MapPathTexture(points, camera.visibleWindow, MirPixels(1, 1, ByteArray(4) { -1 }))
        val route = MapPath("a", points, Color.Transparent, texture = texture)
        assertTrue(frame.withGeometry(camera, listOf(route), emptyList()).frame.draws.isEmpty())
    }
}
