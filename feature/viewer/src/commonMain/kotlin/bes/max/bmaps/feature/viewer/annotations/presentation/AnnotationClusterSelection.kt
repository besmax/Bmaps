/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.camera.MapController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class AnnotationClusterSelection(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AnnotationEditorState>,
    private val display: StateFlow<AnnotationDisplay>,
) {
    private var work: Job? = null
    private var move: PendingMove? = null
    private var requestId = 0L

    fun expand(target: AnnotationHit.Cluster, position: MapPoint, controller: MapController) {
        if (move != null || work?.isActive == true) return
        val view = display.value
        val camera = view.camera ?: return
        val data = state.value.renderData()
        if (!data.cluster || !data.values.map { it.id }.containsAll(target.ids)) return
        val pending = ClusterExpansion(++requestId, target.ids, data, view)
        work = scope.launch {
            val destination = withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                val clusterer = AnnotationClusterer(data.values, camera.pyramid, data.visible, data.selectedId)
                clusterer.splittingScale(target.ids, camera, view.density) { context.ensureActive() }
                    ?.let { camera.viewport.copy(center = clusterer.focus(target.ids, position, camera), scale = it) }
            }
            if (state.value.renderData() != data || display.value != view) return@launch
            if (destination == null) {
                showClusterMembers(target.ids)
            } else {
                move = PendingMove(pending, controller, camera.session)
                controller.moveTo(camera.session, pending.requestId, destination)
            }
        }
    }

    fun cameraResult(result: CameraMoveResult) {
        val current = move ?: return
        val pending = current.expansion
        if (current.session != result.session || pending.requestId != result.requestId) return
        move = null
        if (result.outcome == CameraMoveOutcome.CANCELLED || state.value.renderData() != pending.data) return
        val camera = result.camera
        work = scope.launch {
            val stillGrouped = camera == null || withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                val data = pending.data
                AnnotationClusterer(data.values, camera.pyramid, data.visible, data.selectedId)
                    .groups(camera, pending.display.density) { context.ensureActive() }
                    .any { it.ids.containsAll(pending.ids) }
            }
            if (stillGrouped && state.value.renderData() == pending.data && display.value.camera?.session == result.session) {
                showClusterMembers(pending.ids)
            }
        }
    }

    fun cancel() {
        work?.cancel()
        work = null
        val current = move ?: return
        move = null
        current.controller.cancelMoveIfCurrent(current.session, current.expansion.requestId)
    }

    private fun showClusterMembers(ids: List<String>) {
        state.update { editor ->
            editor.copy(clusterMembers = editor.catalog.filter { it.id in ids }.sortedBy { it.id })
        }
    }

    private class PendingMove(val expansion: ClusterExpansion, val controller: MapController, val session: Long)
}
