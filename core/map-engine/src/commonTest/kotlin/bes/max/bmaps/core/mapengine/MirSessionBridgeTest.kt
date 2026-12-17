/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MirSessionBridgeTest {
    @Test fun retainsViewportAcrossResizeAndDropsRetiredCommands() = runTest {
        val renderer = RasterMapRenderer()
        renderer.setContent(7, RasterMapConfig(TilePyramid(ZoomRange(0, 3))), emptyList())
        renderer.resize(IntSize(500,500))
        val job = launch { renderer.runMir() }
        runCurrent()
        val first = assertNotNull(renderer.camera.value)
        val moved = MapViewport(MapPoint(.3,.4), 2.0)
        renderer.controller.moveTo(first.session, 1, moved)
        advanceUntilIdle()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.resize(IntSize(350,400))
        runCurrent()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.controller.moveTo(first.session, 2, MapViewport())
        advanceUntilIdle()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.clearContent()
        runCurrent()
        assertNull(renderer.camera.value)
        assertNull(renderer.state.value.mir)
        job.cancelAndJoin()
    }
}
