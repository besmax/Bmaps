/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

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

class TiltDetailSparseTest {
    @Test fun tiltedRasterCanUseAnAvailableSecondLevelWithoutReadingTheGap() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 6))
        val view = mirCamera(1, 0, MapConfig(pyramid), IntSize(1024, 768),
            MapViewport(scale = 16.0)).copy(pitch = 55)
        val layer = TileLayer("test", TileSourceFactory {
            object : TileSource {
                override suspend fun close() = Unit
                override suspend fun read(key: TileKey) =
                    TileReadResult.Available(ByteString(byteArrayOf(-119,80,78,71,13,10,26,10)), RasterTileFormat.PNG)
            }
        })
        val events = mutableListOf<MapEvent>()
        val session = TileSession.open(pyramid, listOf(layer), events::add) { _, _ -> true }
        try {
            val frames = MirTileFrames(session, listOf(layer), {
                MirPixels(256, 256, ByteArray(256 * 256 * 4) { -1 })
            }, setOf(0,4,6))
            val draws = frames.loadRefined(flowOf(view)).last().frame.draws
            assertTrue(draws.any { it.image.width == 1024 })
            assertTrue(draws.count { it.image.preview != null } <= 4)
            assertFalse(events.filterIsInstance<MapEvent.TileLoaded>().any { it.key.level == 5 })
        } finally {
            session.close()
        }
    }
}
