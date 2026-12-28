/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.selection.presentation

import bes.max.bmaps.feature.constructor.download.presentation.MapSaveSettings
import androidx.lifecycle.ViewModel
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.collections.immutable.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class AreaSelectionViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(AreaSelectionState())
    val state = mutableState.asStateFlow()
    private val eventChannel = Channel<Unit>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()
    private var projection: SelectionProjection? = null

    fun updateWindow(value: MapWindow?, rotation: Double = 0.0) {
        val next = value?.let { SelectionProjection(it, rotation) }
        if (next == projection) return
        projection = next
        val current = state.value
        if (!current.selecting) return
        if (current.drawing) cancelDrawing()
        else mutableState.value = current.copy(bounds = current.frame?.let { next?.bounds(it) })
    }

    fun choose() {
        mutableState.value = state.value.clearDraft(selecting = true)
    }

    fun cancel() {
        mutableState.value = state.value.clearDraft(selecting = false)
    }

    fun startDrawing(x: Float, y: Float) {
        if (!state.value.selecting || projection == null || !x.isFinite() || !y.isFinite()) return
        append(state.value.clearDraft(selecting = true), x, y)
    }

    fun draw(x: Float, y: Float) {
        val current = state.value
        if (current.drawing && x.isFinite() && y.isFinite()) append(current, x, y)
    }

    fun finishDrawing() {
        val current = state.value
        if (!current.drawing) return
        mutableState.value = current.copy(
            points = persistentListOf(),
            bounds = current.frame?.let { projection?.bounds(it) },
        )
    }

    fun cancelDrawing() {
        val current = state.value
        if (current.drawing) mutableState.value = current.clearDraft(current.selecting)
    }

    fun accept() {
        val current = state.value
        if (!current.canAccept) return
        mutableState.value = current.copy(acceptedBounds = current.bounds)
        eventChannel.trySend(Unit)
    }

    fun retain(settings: MapSaveSettings) {
        val snapshot = settings.copy(levels = settings.levels.toImmutableSet(), layers = settings.layers.toImmutableList())
        mutableState.value = state.value.clearDraft(selecting = false).copy(settings = snapshot)
    }

    private fun append(current: AreaSelectionState, x: Float, y: Float) {
        val px = x.coerceIn(0f, 1f)
        val py = y.coerceIn(0f, 1f)
        val frame = current.frame
        mutableState.value = current.copy(
            points = current.points.add(MapPoint(px.toDouble(), py.toDouble())),
            frame = SelectionRectangle(
                minOf(frame?.left ?: px, px), minOf(frame?.top ?: py, py),
                maxOf(frame?.right ?: px, px), maxOf(frame?.bottom ?: py, py),
            ),
        )
    }
}
