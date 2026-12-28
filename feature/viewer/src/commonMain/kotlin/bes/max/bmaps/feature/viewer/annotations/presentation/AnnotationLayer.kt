/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind

internal sealed class AnnotationLayer(val kind: AnnotationKind) {
    fun visibility(layers: List<AnnotationLayerState>, visible: Boolean) = layers.map { layer ->
        if (layer.kind != kind) layer
        else layer.copy(visible = visible, objectStates = if (visible) layer.objectStates else emptyMap())
    }

    fun openCallout(layers: List<AnnotationLayerState>, id: String, coordinate: GeographicCoordinate) =
        layers.map { layer ->
            if (layer.kind == kind && layer.visible) {
                val callout = AnnotationObjectUiState(calloutOpen = true, calloutCoordinate = coordinate)
                layer.copy(objectStates = mapOf(id to callout))
            } else layer.clearInteractions()
        }

    fun confirmDelete(layers: List<AnnotationLayerState>, id: String, show: Boolean) =
        updateObject(layers, id) { it.copy(deleteConfirmation = show, moving = !show && it.moving) }

    protected fun updateObject(
        layers: List<AnnotationLayerState>,
        id: String,
        change: (AnnotationObjectUiState) -> AnnotationObjectUiState,
    ) = layers.map { layer ->
        val current = layer.objectStates[id]
        if (layer.kind != kind || current == null) layer
        else layer.copy(objectStates = layer.objectStates + (id to change(current)))
    }

    object MarkersLayer : AnnotationLayer(AnnotationKind.MARKER) {
        fun moving(layers: List<AnnotationLayerState>, id: String, moving: Boolean) =
            updateObject(layers, id) { it.copy(moving = moving, invalidMove = false, deleteConfirmation = false) }

        fun rejectMove(layers: List<AnnotationLayerState>, id: String) =
            updateObject(layers, id) { it.copy(moving = false, invalidMove = true) }
    }

    object RouteLayer : AnnotationLayer(AnnotationKind.LINE)
    object PolygonLayer : AnnotationLayer(AnnotationKind.POLYGON)

    companion object {
        fun forKind(kind: AnnotationKind): AnnotationLayer = when (kind) {
            AnnotationKind.MARKER -> MarkersLayer
            AnnotationKind.LINE -> RouteLayer
            AnnotationKind.POLYGON -> PolygonLayer
        }
    }
}

internal fun List<AnnotationLayerState>.clearInteractions() = map { it.clearInteractions() }

internal fun List<AnnotationLayerState>.retainObjects(values: List<Annotation>) = map { layer ->
    if (layer.objectStates.isEmpty()) layer
    else layer.copy(objectStates = layer.objectStates.filterKeys { id ->
        values.any { it.id == id && it.kind == layer.kind }
    })
}

private fun AnnotationLayerState.clearInteractions() =
    if (objectStates.isEmpty()) this else copy(objectStates = emptyMap())
