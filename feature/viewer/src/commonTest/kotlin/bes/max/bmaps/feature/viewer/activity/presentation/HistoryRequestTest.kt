/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.domain.activity.model.*
import bes.max.bmaps.domain.activity.navigation.*
import bes.max.bmaps.domain.activity.recording.*
import bes.max.bmaps.domain.activity.repository.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRequestTest {
    private val next = ActivityHistoryCursor(1000, "first")

    @Test
    fun lateFailureCannotReplaceSearchSuccess() = history { model, records ->
        val release = CompletableDeferred<Unit>()
        records.read = {
            if (it.nameContains == "old") {
                withContext(NonCancellable) { release.await() }
                error("late failure")
            }
            page("new")
        }
        model.search("old")
        runCurrent()
        model.search("new")
        runCurrent()
        val loaded = model.state.value
        release.complete(Unit)
        runCurrent()
        assertEquals("new", loaded.activities.single().id)
        assertEquals(loaded, model.state.value)
    }

    @Test
    fun failedRefreshKeepsCursorWithVisiblePage() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = { error("offline") }
        model.refresh()
        runCurrent()
        assertNotNull(model.state.value.error)
        records.read = { if (it.before == next) page("second") else page("first", next) }
        model.more()
        runCurrent()
        assertEquals(listOf("first", "second"), model.state.value.activities.map { it.id })
    }

    @Test
    fun failedNewSearchCannotAppendToPreviousFilter() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = { error("offline") }
        model.search("other")
        runCurrent()
        assertFalse(model.state.value.more)
        assertTrue(model.state.value.activities.isEmpty())
        assertFalse(model.state.value.showEmpty)
        assertNotNull(model.state.value.error)
    }

    @Test
    fun queuedAppendCannotBeReplacedByAnotherTap() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = { page("second") }
        model.more()
        assertTrue(model.state.value.busy)
        model.refresh()
        runCurrent()
        assertEquals(listOf("first", "second"), model.state.value.activities.map { it.id })
    }

    @Test
    fun retryAfterFailedAppendUsesSameCursor() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = { ActivityResult.Failure(ActivityFailure.RevisionConflict) }
        model.more()
        runCurrent()
        assertNotNull(model.state.value.error)
        records.read = { if (it.before == next) page("second") else page("first", next) }
        model.retry()
        runCurrent()
        assertEquals(listOf("first", "second"), model.state.value.activities.map { it.id })
        assertNull(model.state.value.error)
    }

    @Test
    fun replacementSearchRejectsLatePage() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        val release = CompletableDeferred<Unit>()
        records.read = {
            if (it.before != null) {
                withContext(NonCancellable) { release.await() }
                page("late")
            } else page("result")
        }
        model.more()
        runCurrent()
        model.search("new")
        runCurrent()
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("result"), model.state.value.activities.map { it.id })
    }

    @Test
    fun onlySuccessfulEmptyResultShowsEmptyPrompt() = history { model, records ->
        val initial = model.state.value.showEmpty
        records.read = { ActivityResult.Success(ActivityHistoryPage(emptyList(), null)) }
        model.refresh()
        runCurrent()
        assertTrue(model.state.value.showEmpty)
        assertFalse(initial)
    }

    @Test
    fun staleCompletionCannotUnlockPendingSearch() = history { model, records ->
        val release = CompletableDeferred<Unit>()
        records.read = {
            if (it.nameContains.isEmpty()) withContext(NonCancellable) { release.await() }
            else delay(500)
            page("result")
        }
        model.refresh()
        runCurrent()
        model.search("new")
        runCurrent()
        release.complete(Unit)
        runCurrent()
        model.search("x".repeat(121))
        assertTrue(model.state.value.busy)
        assertEquals("new", model.state.value.search)
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
    }

    @Test
    fun returnFromDetailsRefreshesEvenDuringAppend() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = {
            if (it.before == null) page("updated") else {
                delay(1000)
                page("stale")
            }
        }
        model.more()
        runCurrent()
        model.onResume()
        advanceUntilIdle()
        assertEquals(listOf("updated"), model.state.value.activities.map { it.id })
    }

    @Test
    fun retryRefreshKeepsRowsUntilReplacementArrives() = history { model, records ->
        records.read = { page("first", next) }
        model.refresh()
        runCurrent()
        records.read = { error("offline") }
        model.refresh()
        runCurrent()
        records.read = {
            delay(100)
            page("updated")
        }
        model.retry()
        runCurrent()
        assertTrue(model.state.value.busy)
        assertEquals("first", model.state.value.activities.single().id)
        advanceUntilIdle()
        assertEquals("updated", model.state.value.activities.single().id)
        assertFalse(model.state.value.more)
        assertNull(model.state.value.error)
    }

    private fun page(id: String, cursor: ActivityHistoryCursor? = null): ActivityResult<ActivityHistoryPage> {
        val row = ActivitySummary(id, id, ActivityProfile.HIKING, ActivityStatus.COMPLETED, 0, 1000, 1000, null)
        return ActivityResult.Success(ActivityHistoryPage(listOf(row), cursor))
    }

    private fun history(block: TestScope.(HistoryViewModel, Records) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val records = Records()
            val model = HistoryViewModel(records, IdleSession())
            owner.put("history", model)
            block(model, records)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private class Records : ActivityRepository by ReviewRecords() {
        lateinit var read: suspend (ActivityHistoryQuery) -> ActivityResult<ActivityHistoryPage>
        override suspend fun history(query: ActivityHistoryQuery) = read(query)
    }

    private class IdleSession : ActivitySession {
        override val active = MutableStateFlow<ActivityRecord?>(null)
        override val live = MutableStateFlow<ActivityLiveState?>(null)
        override val navigationAlerts = MutableSharedFlow<ActivityNavigationAlert>()
        override fun initialize() = Unit
        override suspend fun navigate(command: ActivityNavigationCommand): ActivityResult<ActivityNavigationState> = error("unused")
        override suspend fun start(request: ActivityStartRequest): ActivityResult<ActivityRecord> = error("unused")
        override suspend fun apply(command: ActivityCommand): ActivityResult<ActivityRecord> = error("unused")
        override suspend fun recover() = ActivityResult.Success<ActivityRecord?>(null)
    }
}
