/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class MirLabRotationTest {
    @Test fun recreatingPanesPreservesTheComparisonButChangingSourceStartsFresh() {
        val state = LabComparison()
        val camera = MapViewport(MapPoint(.4, .6), 4.0)
        val map = LabSource("download", "Offline")
        state.select(map)
        val before = state.workspace(MapViewport())
        before.split.value = true
        before.host.value = MirLabHost(viewport = camera, playback = MirLabPlayback(selectedId = 12))
        before.options.value = LabOptions(preset = MirLabPreset.PHOTOS, mode = MapMarkerMode.Compose)
        state.select(map.copy(name = "Renamed"))
        val after = state.workspace(MapViewport())
        assertSame(before, after)
        assertTrue(after.split.value)
        assertEquals(MapMarkerMode.Compose, after.options.value.forPane(MirLabCamera.Pane.Primary).mode)
        assertEquals(MapMarkerMode.Hybrid, after.options.value.forPane(MirLabCamera.Pane.Secondary).mode)
        assertEquals(camera, after.host.value.viewport)
        assertEquals(12, after.host.value.playback.selectedId)
        state.select(LabSource(null, "World"))
        val fresh = state.workspace(camera)
        assertFalse(fresh.split.value)
        assertNull(fresh.host.value.playback.selectedId)
        assertEquals(camera, fresh.host.value.viewport)
    }
}
