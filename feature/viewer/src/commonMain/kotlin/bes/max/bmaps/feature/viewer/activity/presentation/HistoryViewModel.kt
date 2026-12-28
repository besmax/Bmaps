/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.recording.ActivitySession
import bes.max.bmaps.domain.activity.repository.ActivityHistoryCursor
import bes.max.bmaps.domain.activity.repository.ActivityHistoryPage
import bes.max.bmaps.domain.activity.repository.ActivityHistoryQuery
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class HistoryViewModel(private val activities: ActivityRepository, private val session: ActivitySession) : ViewModel() {
    private val mutableState = MutableStateFlow(HistoryState())
    internal val state = mutableState.asStateFlow()
    private var request: Job? = null

    init {
        session.initialize()
        observeLoadingIndicator()
        viewModelScope.launch {
            session.active.collect { record ->
                val item = record?.takeIf { it.status != ActivityStatus.COMPLETED }?.let {
                    HistoryItem(it.id, it.name, activityTimeText(it.startedAt.epochMillis),
                        historyStatus(it.status), historyProfile(it.profile))
                }
                mutableState.update { it.copy(activeItem = item) }
            }
        }
    }

    fun refresh() {
        if (!state.value.busy) load(state.value.search)
    }

    fun search(value: String) {
        if (value.length <= 120) load(value)
    }

    fun more() {
        val current = state.value
        if (!current.busy) current.next?.let { load(current.search, it) }
    }

    internal fun onResume() = load(state.value.search)

    internal fun retry() {
        when (state.value.failure) {
            HistoryState.Failure.Refresh -> refresh()
            HistoryState.Failure.Append -> more()
            null -> Unit
        }
    }

    private fun load(search: String, before: HistoryState.Cursor? = null) {
        val query = ActivityHistoryQuery(
            before?.let { ActivityHistoryCursor(it.time, it.id) }, 50, search,
            statuses = setOf(ActivityStatus.COMPLETED),
        )
        if (ActivityValidation.history(query) != null) return
        val previous = request
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = activities.history(query)
                ensureActive()
                when (result) {
                    is ActivityResult.Success -> applyPage(result.value, append = before != null)
                    is ActivityResult.Failure -> showFailure(before)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                showFailure(before)
            } finally {
                if (request === coroutineContext.job) {
                    request = null
                    mutableState.update { it.copy(busy = false) }
                }
            }
        }
        request = job
        previous?.cancel()
        mutableState.update {
            if (it.search == search) it.copy(busy = true, failure = null)
            else HistoryState(search = search, busy = true, loadingVisible = it.loadingVisible, activeItem = it.activeItem)
        }
        job.start()
    }

    private fun applyPage(page: ActivityHistoryPage, append: Boolean) {
        val rows = page.items.map {
            HistoryItem(it.id, it.name, activityTimeText(it.startedAtEpochMillis),
                historyStatus(it.status), historyProfile(it.profile))
        }
        val next = page.next?.let { HistoryState.Cursor(it.startedAtEpochMillis, it.id) }
        mutableState.update {
            it.copy(loaded = (if (append) it.activities + rows else rows).toImmutableList(), next = next)
        }
    }

    private fun showFailure(before: HistoryState.Cursor?) {
        val failure = if (before == null) HistoryState.Failure.Refresh else HistoryState.Failure.Append
        mutableState.update { it.copy(failure = failure) }
    }

    private fun observeLoadingIndicator() {
        viewModelScope.launch {
            var indicator: Job? = null
            state.map { it.busy }.distinctUntilChanged().collect { busy ->
                if (busy) {
                    if (!state.value.loadingVisible) {
                        indicator?.cancel()
                        indicator = launch {
                            delay(250)
                            mutableState.update { it.copy(loadingVisible = true) }
                            delay(350)
                            if (!state.value.busy) mutableState.update { it.copy(loadingVisible = false) }
                        }
                    }
                } else if (!state.value.loadingVisible) {
                    indicator?.cancel()
                } else if (indicator?.isActive != true) {
                    mutableState.update { it.copy(loadingVisible = false) }
                }
            }
        }
    }
}
