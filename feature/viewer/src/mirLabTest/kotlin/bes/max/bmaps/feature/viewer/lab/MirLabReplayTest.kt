/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class MirLabReplayTest {
    @Test fun failedPaneDoesNotCancelItsPeerOrRetireThePackage() = runTest {
        val failures = mutableListOf<Int>()
        val peer = launch { awaitCancellation() }
        runLabPane(15, { failures += it }) { error("open failed") }
        assertTrue(peer.isActive)
        assertEquals(listOf(15), failures)
        assertFailsWith<CancellationException> { runLabPane(16, { failures += it }) { throw CancellationException() } }
        assertEquals(listOf(15), failures)
        peer.cancelAndJoin()
    }

    @Test fun pairedCameraReplayStaysAlignedAcrossGesturesAndLateAcknowledgments() {
        val size = IntSize(900, 1100)
        val scene = MirLabScene(41, MirLabPreset.TRACK, MirLabDensity.N100)
        val camera = MirLabCamera(MirLabAtlas.pyramid, size)
        val panes = MirLabCamera.Pane.entries
        panes.forEach { camera.setPane(it, size) }
        repeat(2) {
            camera.reset()
            for (step in 0..180) {
                val commands = camera.replay(scene.cameraAt(step * 50L))
                if (commands.isNotEmpty()) assertEquals(commands.first().viewport, commands.last().viewport)
                val center = Offset(360f, 550f)
                camera.gesture(panes[step % 2], center, center + Offset(2f,-1f), if (step % 2 == 0) 1.06f else .94f)
                for (point in scene.route) {
                    assertEquals(camera.project(panes[0], point), camera.project(panes[1], point))
                }
                commands.forEach { assertFalse(camera.acknowledge(it.pane, it.revision)) }
            }
        }
    }

    @Test fun switchingToNativeKeepsExpandedContentInteractive() {
        val settings = LabOptions(mode = MapMarkerMode.Native)
        assertEquals(MapMarkerMode.Native, settings.effectiveMode(null))
        assertEquals(MapMarkerMode.Hybrid, settings.effectiveMode(17))
    }
}
