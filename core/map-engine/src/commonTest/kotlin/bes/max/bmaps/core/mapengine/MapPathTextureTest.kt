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

class MapPathTextureTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
        IntSize(100, 100), fitScale = 1.0, maxScale = 16.0,
    )
    private val frame = MirGraphicsFrame(100, 100, emptyList())
    private val points = listOf(MapPoint(.25, .5), MapPoint(.75, .5))
    private val image = MirPixels(5, 5, ByteArray(100).apply { this[51] = -1 })
    private val texture = MapPathTexture(points, MapWindow(.25, .25, .75, .75), image)
    private val path = MapPath("a", points, Color.Red, texture = texture)

    @Test fun projectedTextureUsesAlphaForHitsAndRetainsIdentity() {
        val scene = frame.withGeometry(camera, listOf(path), emptyList())
        val quad = scene.frame.draws.single()
        assertSame(image, quad.image)
        assertContentEquals(floatArrayOf(25f,25f,75f,25f,75f,75f,25f,75f), quad.xy)
        assertSame(path, mirHitPath(scene, Offset(50f,50f), 0f))
        assertNull(mirHitPath(scene, Offset(27f,27f), 0f))
        assertSame(path, mirHitPath(scene, Offset(39f,50f), 2f))
        val rotated = frame.withGeometry(camera.copy(viewport = MapViewport(rotation = 90.0)), listOf(path), emptyList())
        assertSame(image, rotated.frame.draws.single().image)
        assertSame(path, mirHitPath(rotated, Offset(50f,50f), 0f))
    }

    @Test fun budgetOrGeometryChangeFallsBackToTheOriginalStroke() {
        val tooLarge = MapPathTexture(points, texture.bounds, MirPixels(1024, 513, ByteArray(1024 * 513 * 4)))
        for (changed in listOf(path.copy(texture = tooLarge), path.copy(points = points.reversed()))) {
            val scene = frame.withGeometry(camera, listOf(changed), emptyList())
            assertEquals(1, scene.frame.draws.first().image.width)
            assertSame(changed, mirHitPath(scene, Offset(50f,50f), 0f))
        }
    }
}
