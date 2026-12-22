/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.tiles.TilePayload
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.io.bytestring.ByteString

class ParentInspectionTest {
    @Test fun siblingImagesRetainTheSameFeaturesWithTheirOwnOffsets() = runBlocking {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val source = VectorDetailSource(object : TileSource {
            override suspend fun read(key: TileKey) = TileReadResult.Vector(ByteString(road),dense = true)
            override suspend fun close() = Unit
        },14)
        val session = TileSession.open(TilePyramid(ZoomRange(14,17),0,0,1,1,512),
            listOf(TileLayer("map",TileSourceFactory { source })),{})
        try {
            suspend fun child(x: Long) = assertNotNull(assertIs<TilePayload.Dense>(
                session.readBytes("map",0,x,1,inspect = true)).inspection)
            val a = child(0)
            val b = child(1)
            assertSame(a.source,b.source)
            assertEquals(VectorDetail(2,1,0),b.detail)
            session.clearInspection()
            assertNotSame(a.source,child(0).source)
        } finally {
            session.close()
        }
    }
}
