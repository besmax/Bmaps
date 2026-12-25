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
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.StringResource

internal data class AnnotationEditorState(
    val items: List<Annotation> = emptyList(),
    val catalog: List<Annotation> = emptyList(),
    val catalogReady: Boolean = false,
    val catalogTooMany: Boolean = false,
    val catalogFailed: Boolean = false,
    val clusteringEnabled: Boolean = true,
    val presentation: AnnotationPresentation? = null,
    val overlayRevision: Long = 0,
    val layers: List<AnnotationLayerState> = AnnotationKind.entries.map { AnnotationLayerState(it) },
    val panel: Boolean = false,
    val draft: Annotation? = null,
    val markerPlacementVersion: Long = 0,
    val history: List<Annotation> = emptyList(),
    val redoHistory: List<Annotation> = emptyList(),
    val centerMode: Boolean = false,
    val newMarker: Boolean = false,
    val undoMarkerId: String? = null,
    val choosing: Boolean = false,
    val pressedPoint: GeographicCoordinate? = null,
    val enteredPoint: GeographicCoordinate? = null,
    val discardRequested: Boolean = false,
    val propertiesOpen: Boolean = false,
    val clusterMembers: List<Annotation> = emptyList(),
    val replacingVertex: Int? = null,
    val busy: Boolean = false,
    val truncated: Boolean = false,
    val error: StringResource? = null,
    val geoJsonOpen: Boolean = false,
    val geoJson: String = "",
    val geoJsonExport: Boolean = false,
) {
    val source: List<Annotation> get() = if (catalogReady) catalog else items
    val objectItems = items.filter { it.kind != AnnotationKind.LINE }.map {
        MapAnnotationItem(it.id, it.name, it.kind)
    }.toImmutableList()
    val routeItems = source.filter { it.kind == AnnotationKind.LINE }.map {
        MapRouteItem(it.id, it.name, 1, it.coordinates.size)
    }.toImmutableList()
    val activeObjectId: String? get() = layers.firstNotNullOfOrNull { layer ->
        layer.objectStates.entries.firstOrNull { it.value.calloutOpen }?.key
    }
    val activeObject: Annotation? get() = activeObjectId?.let { id -> source.firstOrNull { it.id == id } }
    val calloutDisplay: MapObjectCalloutDisplay? get() = activeObject?.calloutDisplay()
    val activeObjectUi: AnnotationObjectUiState? get() = activeObjectId?.let(::objectUi)
    val hasMovingObject: Boolean get() = activeObject != null && activeObjectUi?.moving == true
    fun objectUi(id: String): AnnotationObjectUiState? = layers.firstNotNullOfOrNull { it.objectStates[id] }
}
