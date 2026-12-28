/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.selection.presentation

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.feature.constructor.download.presentation.MapSaveSettings
import kotlin.test.*

class AreaDraftTest {
    private val window = MapWindow(0.0, 0.0, 1.0, 1.0)
    private val model = AreaSelectionViewModel().apply {
        updateWindow(window)
        choose()
        startDrawing(.1f, .2f)
    }

    @Test
    fun traceSnapshotsKeepAllSamplesUntilRotationCancelsTheStroke() {
        val first = model.state.value.points
        repeat(4096) { model.draw(.5f, .4f) }
        assertEquals(1, first.size)
        assertEquals(4097, model.state.value.points.size)
        model.updateWindow(window, 45.0)
        model.finishDrawing()
        assertTrue(model.state.value.points.isEmpty())
        assertNull(model.state.value.bounds)
    }

    @Test
    fun retainingSettingsReleasesTheDraftAndKeepsTheConfirmedSnapshot() {
        model.draw(.5f, .4f)
        model.finishDrawing()
        model.accept()
        val accepted = assertNotNull(model.state.value.acceptedBounds)
        val levels = mutableSetOf(3, 4)
        model.retain(MapSaveSettings("West", accepted, levels))
        levels.clear()
        val state = model.state.value
        assertEquals(setOf(3, 4), state.settings?.levels)
        assertFalse(state.selecting)
        assertNull(state.frame)
        assertNull(state.bounds)
        assertEquals(accepted, state.acceptedBounds)
    }
}
