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
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.test.*

class TiltDetailFallbackTest {
    @Test fun missingGrandchildrenKeepTheIntermediateDetailInsteadOfFlashingTheCoarseGrid() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 9))
        val view = mirCamera(1, 0, MapConfig(pyramid), IntSize(1024, 768),
            MapViewport(scale = 16.0)).copy(pitch = 55)
        val layer = TileLayer("test", TileSourceFactory {
            object : TileSource {
                override suspend fun close() = Unit
                override suspend fun read(key: TileKey): TileReadResult {
                    if (key.level > 5) return TileReadResult.Missing
                    return TileReadResult.Available(ByteString(byteArrayOf(-119,80,78,71,13,10,26,10)), RasterTileFormat.PNG)
                }
            }
        })
        val session = TileSession.open(pyramid, listOf(layer), {}) { _, _ -> true }
        try {
            val frames = MirTileFrames(session, listOf(layer)) {
                MirPixels(256, 256, ByteArray(256 * 256 * 4) { -1 })
            }
            fun near(frame: MirTileFrame) = frame.frame.draws.first {
                500f in it.xy[0]..it.xy[4] && 625f in it.xy[1]..it.xy[5]
            }.image
            val settled = frames.loadRefined(flowOf(view)).last()
            assertEquals(512, near(settled).width)
            val repeat = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList()
            repeat.forEach { assertSame(near(settled), near(it)) }
        } finally {
            session.close()
        }
    }
}
