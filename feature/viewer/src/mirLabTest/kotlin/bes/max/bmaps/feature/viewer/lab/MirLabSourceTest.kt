/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import kotlin.test.*
import kotlinx.coroutines.test.runTest

class MirLabSourceTest {
    @Test fun fullTrackReachesMirAndTheCursorUsesTheSameSource() = runTest {
        val track = prepareLabTrack(LabTrackSize.MILLION)
        assertEquals(1_000_000, track.geometry.vertexCount)
        assertEquals(track.sourceCount, track.distances.size)
        assertEquals(0.0, track.distances.first())
        assertEquals(1.0, track.distances.last())
        val scene = LabOptions().choose(MirLabPreset.TRACK).liveScene(track)
        for (ms in listOf(0L, 3764L, 11999L, 12000L, 20600L)) {
            val p = assertNotNull(scene.objectById(0,ms)).position
            val fraction = 1 - kotlin.math.abs(2.0 * ms / 24_000 - 1)
            val point = track.geometry[(fraction * (track.sourceCount - 1)).toInt()]
            assertEquals(point.x, p.x, .00001)
            assertEquals(point.y, p.y, .00001)
        }
    }

    @Test fun benchmarkAndNonTrackPresetsNeverStartDashPlayback() {
        val options = LabOptions().choose(MirLabPreset.TRACK)
        assertNull(options.dashOffset(200))
        val animated = options.copy(dashes = true)
        assertNotEquals(animated.dashOffset(200), animated.dashOffset(400))
        assertNull(animated.choose(MirLabPreset.EDITING).dashOffset(400))
        assertEquals(animated.dashOffset(0),animated.dashOffset(MirLabScene.PERIOD_MILLIS))
    }
}
