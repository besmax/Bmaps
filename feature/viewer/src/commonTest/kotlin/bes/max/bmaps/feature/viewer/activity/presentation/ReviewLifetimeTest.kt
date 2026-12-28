/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.activity.model.PositionMeasurement
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewLifetimeTest {
    @Test
    fun immediateSelectionCanBeReplacedAfterSynchronousCompletion() = review(immediate = true) { model, _ ->
        model.selectTime(1000, "fast")
        assertEquals("36.0 km/h", model.state.value.selectedValue)
        model.selectTime(1000, "slow")
        assertEquals("3.6 km/h", model.state.value.selectedValue)
    }

    @Test
    fun tiedPositionsOnDifferentPagesRequireAnExplicitSample() = review { model, records ->
        records.samples = records.samples.mapIndexed { index, sample ->
            sample.copy(measurement = PositionMeasurement(GeographicCoordinate(50.0 + index, 30.0), 1.0))
        }
        records.split = true
        model.selectTime(1000)
        runCurrent()
        assertNull(model.state.value.selectedPosition)
        model.selectTime(1000, "fast")
        runCurrent()
        assertEquals(TrackCoordinate(51.0, 30.0), model.state.value.selectedPosition)
    }

    @Test
    fun replacingChartPointAtSameTimeIgnoresLateValue() = review { model, records ->
        records.blockFirstSelection = true
        model.selectTime(1000, "fast")
        runCurrent()
        model.selectTime(1000, "slow")
        runCurrent()
        records.cursor.complete(Unit)
        runCurrent()
        assertEquals("3.6 km/h", model.state.value.selectedValue)
    }

    @Test
    fun lateSelectionFailureDoesNotReplaceNewPointWithAnError() = review { model, records ->
        records.blockFirstSelection = true
        records.failSelection = true
        model.selectTime(1000, "fast")
        runCurrent()
        model.selectTime(1000, "slow")
        records.cursor.complete(Unit)
        runCurrent()
        assertNull(model.state.value.error)
    }

    @Test
    fun delayedRenameCannotRenameAnotherRecording() = review { model, records ->
        model.renameDialog(true)
        model.draftName("Changed")
        model.rename()
        runCurrent()
        model.openLoaded("second")
        records.mutation.complete(Unit)
        runCurrent()
        assertEquals("second", model.state.value.name)
        assertEquals(0L, model.state.value.revision)
    }

    @Test
    fun delayedDeletionCannotCloseAnotherRecording() = review { model, records ->
        model.deleteDialog(true)
        model.delete()
        runCurrent()
        assertEquals(1, records.deletions)
        model.openLoaded("second")
        records.mutation.complete(Unit)
        runCurrent()
        assertFalse(model.state.value.deleted)
    }

    @Test
    fun cancellingQueuedExportAllowsRetry() = review { model, _ ->
        model.exportOptions(true)
        model.export(1)
        model.exportOptions(false)
        runCurrent()
        assertFalse(model.state.value.busy)
        assertFalse(model.state.value.exporting)
        model.exportOptions(true)
        assertTrue(model.state.value.exporting)
    }
}
