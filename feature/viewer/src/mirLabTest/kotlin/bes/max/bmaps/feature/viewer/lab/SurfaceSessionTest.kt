/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class SurfaceSessionTest {
    @Test fun splitPanesShareOneDeferredSurfaceAndCancellationDoesNotPublish() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val field = FieldTerrain(100.0,FloatArray(4),emptyList(),emptyList(),2,2)
        val map = LabMap(MapConfig(TilePyramid(ZoomRange(0,0))),emptyList(),prepare = {
            calls++
            gate.await()
            field
        })
        val session = LabSession(map,this)
        assertEquals(0,calls)
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { session.prepareSurface() }
        pending.cancelAndJoin()
        assertNull(session.terrain)
        gate.complete(Unit)
        session.prepareSurface()
        session.prepareSurface()
        assertSame(field,session.terrain)
        assertEquals(2,calls)
    }
}
