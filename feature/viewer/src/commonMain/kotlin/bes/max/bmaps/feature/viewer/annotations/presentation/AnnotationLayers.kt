/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapPath
import androidx.compose.ui.graphics.Color
import bes.max.bmaps.core.mapengine.*

internal data class AnnotationOverlays(
    val markers: List<MapMarker> = emptyList(),
    val paths: List<MapPath> = emptyList(),
    val targets: Map<String, AnnotationHit> = emptyMap(),
)

internal fun annotationOverlays(state: AnnotationEditorState, pyramid: TilePyramid?, selectedId: String? = state.activeObjectId): AnnotationOverlays {
    if (pyramid == null) return AnnotationOverlays()
    val markers = mutableListOf<MapMarker>()
    val paths = mutableListOf<MapPath>()
    val targets = mutableMapOf<String, AnnotationHit>()
    val visible = state.layers.filter { it.visible }.map { it.kind }
    val source = if (state.catalogReady) state.catalog else state.items
    val values = source.filter { it.kind in visible && it.id != state.draft?.id } + listOfNotNull(state.draft)
    for (value in values) {
        val projected = projectAnnotation(value, pyramid, value.id == selectedId || value.id == state.draft?.id) ?: continue
        projected.marker?.let(markers::add)
        projected.path?.let(paths::add)
        targets[objectOverlayId(value.id)] = AnnotationHit.Object(value.id, state.overlayRevision)
    }
    state.draft?.coordinates?.forEachIndexed { index, coordinate ->
        if (pyramid.levels.min > 52 || coordinate.latitude !in -WebMercator.MAX_LATITUDE..WebMercator.MAX_LATITUDE) {
            return@forEachIndexed
        }
        pyramid.annotationPosition(coordinate).takeIf { it.isValid }?.let {
            val id = "draft-vertex:$index"
            markers += MapMarker(id, it, "place", Color(0xFF1565C0), (index + 1).toString(), zIndex = 2f)
            targets[id] = AnnotationHit.Vertex(index, state.overlayRevision)
        }
    }
    return AnnotationOverlays(markers, paths, targets)
}
