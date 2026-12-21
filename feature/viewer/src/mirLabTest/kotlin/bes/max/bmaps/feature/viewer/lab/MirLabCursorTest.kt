/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.test.*

class MirLabCursorTest {
    @Test fun cursorOnlyKeepsTheSameRoutePositionInBothPanes() {
        val options = LabOptions().choose(MirLabPreset.TRACK)
        val scene = options.liveScene()
        assertFalse(options.stressMarkers)
        val isolated = options.withStressMarkers(true).withStressMarkers(false)
        val window = MapWindow(0.0, 0.0, 1.0, 1.0)
        val frame = scene.cursorFrame(512, window)
        assertEquals(scene.objectById(0, 512), frame.objects.single())
        assertEquals(1, frame.visibleCount)
        assertEquals(0, frame.omitted)
        assertTrue(scene.cursorFrame(512, MapWindow(.0, .0, .01, .01)).objects.isEmpty())
        assertFalse(isolated.forPane(Pane.Secondary).stressMarkers)
        assertFalse(options.withStressMarkers(true).choose(MirLabPreset.SHOWCASE).stressMarkers)
    }
}
