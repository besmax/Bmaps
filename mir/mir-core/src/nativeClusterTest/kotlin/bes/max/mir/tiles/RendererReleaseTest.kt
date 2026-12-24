/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class RendererReleaseTest {
    @Test fun matchingNativeProtocolIsRequired() = assertTrue(mirNativeAvailable())

    @Test fun equivalentVectorDeclarationSurvivesRecomposition() = runTest {
        val renderer = openMirRenderer(backgroundScope, limits).ok()
        val grid = TileGrid("document", 1, listOf(TileLevel(4,512,512,512,512,1.0)), drawing.coverage)
        val reader = TileReader { _, _ -> MirResult.Err(MirError.Missing) }
        suspend fun applyColor(color: Int) = renderer.layers {
            val style = VectorFeatureStyle(color, listOf(VectorRule(VectorPaint("paths", -1, 4.0))))
            tileLayer("layer", MirTileSource.vector(grid, reader, listOf("paths"), style, 1))
        }
        try {
            applyColor(-1).ok()
            applyColor(-1).ok()
            assertEquals(MirResult.Err(MirError.InvalidArgument), applyColor(-2))
        } finally {
            renderer.close().ok()
        }
    }

    @Test fun cancelledOwnerReleasesDetachedWaiter() = runTest {
        val owner = Job()
        val renderer = openMirRenderer(CoroutineScope(coroutineContext + owner), limits).ok()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            assertFailsWith<ClosedReceiveChannelException> { renderer.awaitFrame() }
        }
        try {
            owner.cancelAndJoin()
            withTimeout(1000) { waiter.await() }
        } finally {
            renderer.close().ok()
        }
    }
}
