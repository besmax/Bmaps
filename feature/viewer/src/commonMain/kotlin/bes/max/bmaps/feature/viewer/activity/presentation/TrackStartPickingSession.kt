/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.track_pick_miss
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class TrackStartPickingSession(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<TrackState>,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    private var scan: Job? = null

    fun begin() {
        state.update {
            if (it.busy || it.pickingStart || it.start == null || (!it.preparing && !it.correcting)) it
            else it.copy(draft = TrackStartDraft(), expanded = false, following = false, error = null)
        }
    }

    fun pick(route: ActivityRoute, point: MapPoint, camera: MapCameraSnapshot, density: Float) {
        val draft = state.value.draft ?: return
        scan?.cancel()
        state.update { it.copy(draft = draft.copy(loading = true), error = null) }
        scan = scope.launch {
            val options = withContext(worker) {
                pickRouteStart(route, point, camera, 24.0 * density)
                    .map(route::startSelection).toImmutableList()
            }
            val result = if (options.isEmpty()) {
                TrackStartDraft(lastHitOnMiss = draft.selection ?: draft.lastHitOnMiss)
            } else {
                TrackStartDraft(options = options)
            }
            state.update {
                it.copy(
                    draft = result,
                    error = if (options.isEmpty()) Res.string.track_pick_miss else null
                )
            }
        }
    }

    fun next() {
        state.update {
            val draft = it.draft ?: return@update it
            if (draft.loading || draft.options.size < 2) it
            else it.copy(draft = draft.copy(index = (draft.index + 1) % draft.options.size))
        }
    }

    fun close(confirm: Boolean) {
        val draft = state.value.draft ?: return
        if (confirm && (draft.loading || draft.selection == null)) return
        cancelScan()
        state.update {
            it.copy(start = if (confirm) draft.selection else it.start, draft = null, expanded = true, error = null)
        }
    }

    fun discard() {
        if (!state.value.pickingStart) return
        cancelScan()
        state.update { it.copy(draft = null, error = null) }
    }

    private fun cancelScan() {
        scan?.cancel()
        scan = null
    }
}
