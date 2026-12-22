/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.mapPosition
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.test.*

class TiltDetailTest {
    private val pyramid = TilePyramid(ZoomRange(0, 9))

    private fun camera(pitch: Int, rotation: Double = 0.0) =
        mirCamera(1, 0, MapConfig(pyramid), IntSize(1024, 768),
            MapViewport(scale = 16.0, rotation = rotation)).copy(pitch = pitch)

    private suspend fun load(
        missing: Boolean = false,
        block: suspend (MirTileFrames) -> Unit,
    ) {
        val layer = TileLayer("test", TileSourceFactory {
            object : TileSource {
                override suspend fun close() = Unit
                override suspend fun read(key: TileKey): TileReadResult {
                    if (missing && key.level > 4 && key.column % 2 == 0L) return TileReadResult.Missing
                    return TileReadResult.Available(ByteString(byteArrayOf(-119,80,78,71,13,10,26,10,
                        key.level.toByte())), RasterTileFormat.PNG)
                }
            }
        })
        val session = TileSession.open(pyramid, listOf(layer), {}) { _, _ -> true }
        try {
            block(MirTileFrames(session, listOf(layer)) { bytes ->
                MirPixels(256, 256, ByteArray(256 * 256 * 4) { -1 }.also { it[0] = bytes.last() })
            })
        } finally {
            session.close()
        }
    }

    private suspend fun MirTileFrames.settle(view: MapCameraSnapshot) =
        loadRefined(flowOf(view)).filter { !it.pending }.toList()

    @Test fun nearPixelsGetMoreDetailWhileTheEntireFootprintStaysCovered() = runTest {
        load { frames ->
            for (rotation in listOf(0.0, 37.0, 90.0, 201.0)) {
                val view = camera(55, rotation)
                val settled = frames.settle(view)
                val coarse = settled.first().frame.draws
                val fine = settled.last().frame.draws
                assertTrue(coarse.size in 1..24)
                assertEquals(coarse.size, fine.size)
                assertTrue(fine.filter { it.image.preview != null }.sumOf { it.image.rgba.size } <= 16 * 1024 * 1024)
                val flat = view.copy(pitch = 0, viewport = view.viewport.copy(rotation = 0.0))
                fun at(x: Int, y: Int): MirGraphicsQuad {
                    val pixel = flat.screenPosition(assertNotNull(view.mapPosition(Offset(x.toFloat(), y.toFloat()))))
                    return assertNotNull(fine.find { pixel.x in it.xy[0]..it.xy[4] && pixel.y in it.xy[1]..it.xy[5] })
                }
                for (y in 1..767 step 45) for (x in 1..1023 step 47) at(x,y)
                assertTrue(at(512,690).image.width > at(512,30).image.width, "bearing $rotation")
                assertTrue(at(512,690).image.rgba.first() >= 5)
            }
        }
    }

    @Test fun missingChildrenKeepTheParentAndReturningFlatRestoresNormalDetail() = runTest {
        load(missing = true) { frames ->
            val tilted = frames.settle(camera(55)).last()
            assertTrue(tilted.frame.draws.isNotEmpty())
            assertTrue(tilted.frame.draws.all { it.image.preview == null })
        }
        load { frames ->
            val view = camera(55)
            val first = frames.settle(view).last().frame.draws
            assertTrue(first.any { it.image.width == 1024 })
            val second = frames.settle(view).last().frame.draws
            first.zip(second).forEach { (a,b) -> assertSame(a.image, b.image) }
            val flat = frames.settle(camera(0)).last().frame.draws
            assertTrue(flat.all { it.image.width <= 512 })
        }
    }
}
