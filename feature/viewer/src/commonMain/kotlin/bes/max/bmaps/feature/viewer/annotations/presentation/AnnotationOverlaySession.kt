/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class AnnotationOverlaySession(
    scope: CoroutineScope,
    private val state: MutableStateFlow<AnnotationEditorState>,
) {
    private val display = MutableStateFlow(AnnotationDisplay())
    val clusters = AnnotationClusterSelection(scope, state, display)
    var mapPyramid: TilePyramid? = null
        private set
    var awaitingRenderer = false
        private set

    fun reset() {
        clusters.cancel()
        display.value = AnnotationDisplay()
        mapPyramid = null
        awaitingRenderer = false
    }

    suspend fun observe() {
        var preparedKey: Pair<AnnotationRenderData, TilePyramid>? = null
        var prepared: AnnotationClusterer? = null
        var groupKey: Triple<Double, Double, Float>? = null
        var groups = emptyList<AnnotationGroup>()
        combine(state.map { it.renderData() }.distinctUntilChanged(), display) { data, view -> data to view }
            .sample(50).collectLatest { (data, view) ->
                val camera = view.camera
                val pyramid = view.pyramid
                if (!data.cluster || camera == null || camera.pyramid != pyramid) {
                    preparedKey = null
                    prepared = null
                    groupKey = null
                    groups = emptyList()
                }
                if (pyramid == null) return@collectLatest
                val overlays = withContext(Dispatchers.Default) {
                    if (data.cluster && camera != null && camera.pyramid == pyramid) {
                        val key = data to pyramid
                        val clusterer = prepared?.takeIf { preparedKey == key }
                            ?: AnnotationClusterer(data.values, pyramid, data.visible, data.selectedId).also {
                                prepared = it
                                preparedKey = key
                                groupKey = null
                            }
                        val nextGroupKey = Triple(camera.viewport.scale, camera.fitScale, view.density)
                        if (groupKey != nextGroupKey) {
                            val context = currentCoroutineContext()
                            groups = clusterer.groups(camera, view.density) { context.ensureActive() }
                            groupKey = nextGroupKey
                        }
                        clusterer.render(groups, data.overlayRevision)
                    } else {
                        annotationOverlays(AnnotationEditorState(items = data.values,
                            layers = AnnotationKind.entries.map { AnnotationLayerState(it, it in data.visible) },
                            draft = data.draft, overlayRevision = data.overlayRevision), pyramid, data.selectedId)
                    }
                }
                if (state.value.renderData() == data && display.value.camera?.session == camera?.session &&
                    display.value.camera?.generation == camera?.generation && display.value.pyramid == pyramid) {
                    state.update { it.copy(presentation = AnnotationPresentation(data, view, overlays)) }
                }
            }
    }

    fun cameraChanged(
        pyramid: TilePyramid?,
        camera: MapCameraSnapshot?,
        density: Float,
        switchingRenderer: Boolean,
        queries: AnnotationQueries,
    ) {
        val previous = display.value
        val current = camera?.takeIf { it.pyramid == pyramid }
        mapPyramid = pyramid
        awaitingRenderer = current == null && (switchingRenderer || awaitingRenderer)
        if (switchingRenderer || previous.pyramid != pyramid || previous.camera?.session != current?.session ||
            previous.camera?.generation != current?.generation) {
            clusters.cancel()
            state.update { it.copy(overlayRevision = it.overlayRevision + 1, presentation = null,
                clusterMembers = if (switchingRenderer) it.clusterMembers else emptyList()) }
        }
        display.value = AnnotationDisplay(pyramid, current, density)
        if (current != null && (current.transformed || previous.camera?.transformed != false)) {
            queries.updateBounds(current.pyramid, current.coverageWindow)
        }
    }

    fun accept(pyramid: TilePyramid): Boolean {
        if (display.value.pyramid?.let { it != pyramid } == true) return false
        mapPyramid = pyramid
        return true
    }

    fun window(event: MapEvent.ViewportChanged): MapWindow? {
        val camera = display.value.camera
        return if (camera != null && camera.transformed) camera.coverageWindow else event.visibleWindow
    }
}

private val MapCameraSnapshot.transformed get() = pitch != 0 || viewport.rotation != 0.0
