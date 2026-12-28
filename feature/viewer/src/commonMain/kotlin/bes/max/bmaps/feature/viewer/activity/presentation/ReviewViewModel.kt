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
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.sharing.SharedDocumentStore
import bes.max.bmaps.domain.activity.exchange.ActivityExporter
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ReviewViewModel(
    private val reader: ActivityReviewReader,
    private val activities: ActivityRepository,
    private val exporter: ActivityExporter,
    private val files: SharedDocumentStore,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ReviewState())
    internal val state = mutableState.asStateFlow()
    private val shares = Channel<Pair<Job, ActivityReviewEffect>>(Channel.BUFFERED)
    internal val events = shares.receiveAsFlow().mapNotNull { (owner, event) ->
        event.takeIf { owner.isActive && !state.value.deleted }
    }
    private var session: ReviewSession? = null

    fun open(id: String) {
        if (state.value.activityId != id) load(id)
    }

    fun retry() {
        if (!state.value.busy) state.value.activityId?.let(::load)
    }

    fun actionsMenu(show: Boolean) { mutableState.update { it.copy(actionsMenu = show) } }

    fun renameDialog(show: Boolean) {
        if (state.value.busy || show && !state.value.editable) return
        mutableState.update { it.copy(renaming = show, draftName = it.name, actionError = null) }
    }

    fun draftName(value: String) {
        if (!state.value.busy && value.length <= 120) mutableState.update { it.copy(draftName = value) }
    }

    fun deleteDialog(show: Boolean) {
        if (state.value.busy || show && !state.value.editable) return
        mutableState.update { it.copy(deleting = show, actionError = null) }
    }

    fun rename() {
        session?.rename()
    }

    fun delete() {
        session?.delete()
    }

    fun fitted() { mutableState.update { it.copy(fitPending = false) } }

    fun panel(expanded: Boolean) { mutableState.update { it.copy(panelExpanded = expanded) } }

    fun eventList(show: Boolean) { mutableState.update { it.copy(eventList = show) } }

    fun series(index: Int) {
        mutableState.update {
            val series = it.series.getOrNull(index) ?: return@update it
            val mode = if (it.trackColor == TrackColor.Grade && !series.supportsGrade) {
                TrackColor.Measurement
            } else it.trackColor
            it.copy(selectedSeries = index, trackColor = mode)
        }
    }

    fun selectTime(time: Long, sampleId: String? = null) {
        session?.cursor?.selectTime(time, sampleId)
    }

    fun selectMap(pathId: String, point: MapPoint, pyramid: TilePyramid?) {
        session?.cursor?.selectMap(pathId, point, pyramid)
    }

    fun exportOptions(show: Boolean) {
        session?.exportOptions(show)
    }

    fun nativeFailure() {
        mutableState.update { it.copy(actionError = Res.string.history_share_error) }
    }

    fun export(kind: Int) {
        session?.export(kind)
    }

    internal fun color(mode: TrackColor) {
        mutableState.update {
            if (mode == TrackColor.Grade && it.series.getOrNull(it.selectedSeries)?.supportsGrade != true) it
            else it.copy(trackColor = mode)
        }
    }

    private fun load(id: String) {
        session?.close()
        val next = ReviewSession(viewModelScope, mutableState, activities, exporter, files, shares)
        session = next
        mutableState.value = ReviewState(activityId = id, loading = true)
        next.load(id, reader)
    }
}
