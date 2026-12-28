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
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

internal class AnnotationDraftEditor(
    private val state: MutableStateFlow<AnnotationEditorState>,
    private val channel: Channel<StringResource>,
    private val operations: AnnotationOperations,
    private val cancelExpansion: () -> Unit,
) {
    private var style = MarkerStyle("#E53935", "place")

    fun updateStyle(color: String, icon: String): Boolean {
        val next = MarkerStyle(color, icon)
        if (style == next) return false
        style = next
        return true
    }

    fun create(kind: AnnotationKind) {
        val point = state.value.pressedPoint
        if (!state.value.choosing || state.value.busy) return
        if (kind == AnnotationKind.MARKER && point != null) {
            quickMarker(point)
            return
        }
        start(kind)
        centerMode(kind == AnnotationKind.MARKER)
        if (point != null) addPoint(point)
    }

    fun centerMode(enabled: Boolean) {
        if (state.value.busy || state.value.draft == null) return
        state.update { it.copy(centerMode = enabled, enteredPoint = null) }
    }

    fun manualPoint(point: GeographicCoordinate?) {
        if (!state.value.centerMode || !state.value.newMarker || state.value.busy) return
        if (point != null && !point.isValidMarkerPoint()) return
        state.update { it.copy(enteredPoint = point) }
    }

    fun markerProperties(point: GeographicCoordinate) {
        if (state.value.busy || state.value.draft?.kind != AnnotationKind.MARKER) return
        if (state.value.centerMode) {
            centerMode(false)
            addPoint(point)
        }
        properties(true)
    }

    fun quickMarker(point: GeographicCoordinate) {
        if (state.value.busy || state.value.draft != null || !point.isValidMarkerPoint()) return
        start(AnnotationKind.MARKER)
        placeMarker(point)
    }

    fun placeMarker(point: GeographicCoordinate) {
        if (!state.value.newMarker || state.value.busy || !point.isValidMarkerPoint()) return
        centerMode(false)
        if (state.value.draft?.coordinates?.singleOrNull() != point) addPoint(point)
        save()
    }

    fun repeatMarker(id: String) {
        if (state.value.busy || state.value.undoMarkerId != id || state.value.draft != null) return
        start(AnnotationKind.MARKER)
        centerMode(true)
    }

    fun undoMarker(id: String) {
        if (state.value.undoMarkerId != id) return
        expireUndo(id)
        if (state.value.busy || state.value.draft != null) return
        operations.delete(id)
    }

    fun expireUndo(id: String) {
        state.update { if (it.undoMarkerId == id) it.copy(undoMarkerId = null) else it }
    }

    fun start(kind: AnnotationKind) {
        if (state.value.busy) return
        val draft = if (kind == AnnotationKind.MARKER) {
            Annotation(kind = kind, coordinates = emptyList(), color = style.color, icon = style.icon)
        } else Annotation(kind = kind, coordinates = emptyList())
        begin(draft, editing = false)
    }

    fun edit(id: String?) {
        if (id == null || state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        begin(value, editing = true)
    }

    fun addPoint(point: GeographicCoordinate) {
        if (state.value.busy || state.value.propertiesOpen) return
        val draft = state.value.draft ?: return
        val index = state.value.replacingVertex
        val points = when {
            index != null -> draft.coordinates.mapIndexed { i, old -> if (i == index) point else old }
            draft.kind == AnnotationKind.MARKER -> listOf(point)
            draft.coordinates.size < AnnotationValidation.MAX_VERTICES -> draft.coordinates + point
            else -> {
                channel.trySend(Res.string.annotations_vertex_limit); return
            }
        }
        val heights = points.mapIndexed { i, coordinate ->
            draft.elevations.getOrNull(i).takeIf { draft.coordinates.getOrNull(i) == coordinate }
        }
        change(draft.copy(coordinates = points, elevations = heights.takeIf { it.any { height -> height != null } }.orEmpty()))
        state.update { it.copy(
            replacingVertex = null,
            markerPlacementVersion = if (draft.kind == AnnotationKind.MARKER && draft.coordinates != points)
                it.markerPlacementVersion + 1 else it.markerPlacementVersion,
        ) }
    }

    fun name(value: String) {
        state.value.draft?.let { change(it.copy(name = value.take(120))) }
    }

    fun description(value: String) {
        state.value.draft?.let { change(it.copy(description = value.take(4000))) }
    }

    fun color(value: String) {
        if (Regex("#[0-9a-fA-F]{6}").matches(value)) state.value.draft?.let { change(it.copy(color = value)) }
    }

    fun icon(value: String) {
        if (MarkerIconDefinition.entries.any { it.id == value }) state.value.draft?.let { change(it.copy(icon = value)) }
    }

    fun undo() {
        if (state.value.busy) return
        val previous = state.value.history.lastOrNull() ?: return
        state.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = previous,
                history = it.history.dropLast(1),
                redoHistory = it.redoHistory + listOfNotNull(it.draft),
                replacingVertex = null,
                invalidGeometry = false
            )
        }
    }

    fun redo() {
        if (state.value.busy) return
        val next = state.value.redoHistory.lastOrNull() ?: return
        state.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = next,
                redoHistory = it.redoHistory.dropLast(1),
                history = it.history + listOfNotNull(it.draft),
                replacingVertex = null,
                invalidGeometry = false,
            )
        }
    }

    fun requestDiscard(show: Boolean = true) {
        if (state.value.busy) return
        if (show && state.value.history.isEmpty() && state.value.draft?.coordinates.isNullOrEmpty()) cancel()
        else state.update { it.copy(discardRequested = show) }
    }

    fun removeVertex(index: Int) {
        state.value.draft?.let { value -> change(value.copy(coordinates = value.coordinates.filterIndexed { i, _ -> i != index },
            elevations = value.elevations.filterIndexed { i, _ -> i != index }
                .takeIf { it.any { height -> height != null } }.orEmpty())) }
    }

    fun replaceVertex(index: Int) {
        if (state.value.busy || index !in state.value.draft?.coordinates.orEmpty().indices) return
        state.update { it.copy(replacingVertex = index, propertiesOpen = false) }
    }

    fun properties(show: Boolean) {
        state.update { it.copy(propertiesOpen = show, replacingVertex = null) }
    }

    fun cancel() {
        if (!state.value.busy) state.update { it.withoutDraft() }
    }

    fun save() {
        val draft = state.value.draft ?: return
        if (AnnotationValidation.error(draft) != null) {
            state.update { it.copy(invalidGeometry = true) }; return
        }
        operations.save(draft, rememberMarker = true)
    }

    private fun begin(value: Annotation, editing: Boolean) {
        cancelExpansion()
        state.update {
            it.copy(
                layers = it.layers.clearInteractions(),
                overlayRevision = it.overlayRevision + 1,
                draft = value,
                newMarker = !editing && value.kind == AnnotationKind.MARKER,
                undoMarkerId = null,
                choosing = false,
                pressedPoint = null,
                history = emptyList(),
                redoHistory = emptyList(),
                centerMode = false,
                enteredPoint = null,
                discardRequested = false,
                panel = false,
                clusterMembers = emptyList(),
                propertiesOpen = editing,
                replacingVertex = null,
                invalidGeometry = false,
            )
        }
    }

    private fun GeographicCoordinate.isValidMarkerPoint() =
        latitude in -90.0..90.0 && longitude in -180.0..180.0

    private fun change(value: Annotation) {
        val previous = state.value.draft ?: return
        if (state.value.busy || previous == value) return
        state.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = value,
                history = (it.history + previous).takeLast(1000),
                redoHistory = emptyList(),
                invalidGeometry = false
            )
        }
    }

    private data class MarkerStyle(val color: String, val icon: String)
}

internal fun AnnotationEditorState.withoutDraft() = copy(
    overlayRevision = overlayRevision + 1,
    draft = null,
    newMarker = false,
    history = emptyList(),
    redoHistory = emptyList(),
    centerMode = false,
    enteredPoint = null,
    discardRequested = false,
    propertiesOpen = false,
    replacingVertex = null,
    invalidGeometry = false,
)
