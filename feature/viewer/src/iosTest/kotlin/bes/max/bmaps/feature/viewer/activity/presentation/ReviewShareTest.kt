/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewShareTest {
    @Test
    fun cancellingAnActiveExportReleasesBusyWithoutSharing() = review(immediate = true) { model, records ->
        records.pauseExport = true
        model.exportOptions(true)
        model.export(1)
        records.exportStarted.await()
        model.exportOptions(false)
        model.state.first { !it.busy }
        assertFalse(model.state.value.exporting)
        assertNull(model.state.value.actionError)
        val event = async { model.events.first() }
        runCurrent()
        assertFalse(event.isCompleted)
        event.cancel()
    }

    @Test
    fun deletingTheRecordingDiscardsQueuedShareAndDisablesEditing() = review { model, records ->
        model.exportOptions(true)
        model.export(1)
        model.state.first { !it.busy }
        assertNull(model.state.value.actionError)
        records.mutation.complete(Unit)
        model.deleteDialog(true)
        model.delete()
        runCurrent()
        assertTrue(model.state.value.deleted)
        val event = async { model.events.first() }
        runCurrent()
        assertFalse(event.isCompleted)
        event.cancel()
        assertFalse(model.state.value.editable)
        assertFalse(model.state.value.exportable)
    }

    @Test
    fun queuedShareIsDiscardedWhenLeavingAndReopeningARecording() = review { model, _ ->
        model.exportOptions(true)
        model.export(1)
        model.state.first { !it.busy }
        assertNull(model.state.value.actionError)
        assertFalse(model.state.value.exporting)
        model.openLoaded("second")
        model.openLoaded("first")
        val event = async { model.events.first() }
        runCurrent()
        assertFalse(event.isCompleted)
        event.cancel()
    }
}
