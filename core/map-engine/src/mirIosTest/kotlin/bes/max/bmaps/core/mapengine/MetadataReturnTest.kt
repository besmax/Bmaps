/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.tiles.*
import bes.max.bmaps.core.mapengine.vector.inspectionLayers
import bes.max.mir.decodeVectorFeatures
import kotlin.test.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import kotlinx.io.bytestring.ByteString

class MetadataReturnTest {
    @Test fun revisitingAnEvictedParentRestoresBothChildrenWithoutDroppingPixels() = runBlocking {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val bytes = assertNotNull(decodeVectorFeatures(road, inspectionLayers, true)).estimatedBytes.toLong()
        val source = VectorDetailSource(object : TileSource {
            override suspend fun read(key: TileKey) = TileReadResult.Vector(ByteString(road), dense = true)
            override suspend fun close() = Unit
        }, 14)
        val pyramid = TilePyramid(ZoomRange(14,15), columns = 2, tileSize = 512)
        val layers = listOf(TileLayer("map", TileSourceFactory { source }))
        val session = TileSession.open(pyramid, layers, {})
        try {
            val frames = MirTileFrames(session, layers, { null }, inspectionBytes = bytes)
            suspend fun visit(left: Double) = frames.load(flowOf(MapCameraSnapshot(1, pyramid,
                MapViewport(MapPoint(left + .25, .25), 2.0), MapWindow(left, 0.0, left + .5, .5),
                IntSize(1024, 512), .5, 2.0, vectorInspection = true))).toList()
            assertEquals(2, visit(0.0).last().inspected.size)
            assertEquals(2, visit(.5).last().inspected.size)
            val back = visit(0.0)
            assertTrue(back.all { it.frame.draws.size == 2 })
            val restored = back.last().inspected
            assertEquals(2, restored.size)
            assertSame(restored.first().inspection.source, restored.last().inspection.source)
            assertEquals(setOf(0, 1), restored.map { it.inspection.detail.x }.toSet())
        } finally {
            session.close()
        }
    }
}
