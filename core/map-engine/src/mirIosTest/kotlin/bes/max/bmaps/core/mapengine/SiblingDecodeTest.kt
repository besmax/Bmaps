/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.vector.InspectedSources
import bes.max.bmaps.core.mapengine.vector.inspectionLayers
import kotlin.test.*
import kotlinx.coroutines.*

class SiblingDecodeTest {
    @Test fun concurrentChildrenDecodeOneParentEvenWhenTheFirstReaderIsCancelled() = runBlocking {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val cache = InspectedSources()
        val key = TileKey(15,1,1)
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { cache.decode(key) { awaitCancellation() } }
        var calls = 0
        val requests = List(4) {
            async(start = CoroutineStart.UNDISPATCHED) {
                cache.decode(key) {
                    calls++
                    yield()
                    bes.max.mir.decodeVectorFeatures(road,inspectionLayers,true)
                }
            }
        }
        waiting.cancelAndJoin()
        val decoded = requests.awaitAll()
        assertEquals(1,calls)
        assertTrue(decoded.all { it === assertNotNull(decoded.first()) })
    }
}
