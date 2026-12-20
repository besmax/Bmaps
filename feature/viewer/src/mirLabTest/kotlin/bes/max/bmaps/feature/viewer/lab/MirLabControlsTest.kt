/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.test.*

class MirLabControlsTest {
    @Test fun objectClockCannotAdvancePausedCamera() {
        val camera = MirLabPlayback(357, paused = true)
        val tick = LabClocks(camera, 510).advance(36, true)
        assertSame(camera, tick.camera)
        assertEquals(546L, tick.animationMillis)
        val next = tick.copy(camera = camera.copy(paused = false)).advance(18, false)
        assertEquals(375L, next.camera.elapsedMillis)
        assertEquals(546L, next.animationMillis)
    }

    @Test fun densePresetShowsStaticPinsButClusteringIsExplicit() {
        assertFalse(LabOptions().choose(MirLabPreset.DENSE_POINTS).cluster)
        assertTrue(LabOptions().choose(MirLabPreset.CLUSTERS).cluster)
    }

    @Test fun vectorOverlayIsOptInAndOnlyForTheBundledWorld() {
        assertFalse(LabOptions().vectors)
        val vectors = LabOptions(vectors = true)
        assertTrue(vectors.showVectors(bundled = true))
        assertFalse(vectors.showVectors(bundled = false))
        assertTrue(vectors.forPane(Pane.Secondary).vectors)
    }
}
