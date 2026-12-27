/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationPage
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationFailureOwnershipTest {
    private val map = PackageId("first")

    @Test
    fun failedReadCannotReplaceImportValidationAndRemainsRetryable() = runTest {
        val state = MutableStateFlow(AnnotationEditorState())
        val repository = Pages()
        val queries = AnnotationQueries(this, repository, state) {}
        val exchange = AnnotationExchange(state, repository)
        exchange.geoJson(true)
        exchange.geoJsonText("not GeoJSON")
        assertNull(exchange.prepareImport())
        queries.open(map)
        runCurrent()
        assertEquals(Res.string.annotations_geojson_error, state.value.error)
        exchange.geoJson(false)
        assertEquals(Res.string.annotations_load_error, state.value.error)
        repository.available = true
        queries.reload()
        runCurrent()
        assertNull(state.value.error)
    }

    @Test
    fun viewportErrorStaysOutOfTheDocumentDialog() {
        val state = MutableStateFlow(AnnotationEditorState(viewportFailed = true))
        val exchange = AnnotationExchange(state, Pages())
        exchange.geoJson(true)
        assertNull(state.value.error)
        exchange.geoJson(false)
        assertEquals(Res.string.annotations_load_error, state.value.error)
    }

    @Test
    fun exportTextCannotBecomeAnImportByEditingIt() = runTest {
        val initial = AnnotationEditorState(document = AnnotationDocument.Export("export"))
        val state = MutableStateFlow(initial)
        val exchange = AnnotationExchange(state, Pages())
        exchange.geoJsonText("new input")
        assertNull(exchange.prepareImport())
        assertEquals(initial, state.value)
    }

    @Test
    fun refreshingViewportCannotClearGeometryValidation() = runTest {
        val draft = Annotation(kind = AnnotationKind.LINE, coordinates = emptyList())
        val state = MutableStateFlow(AnnotationEditorState(draft = draft, invalidGeometry = true))
        val repository = Pages()
        val queries = AnnotationQueries(this, repository, state) {}
        queries.open(map)
        runCurrent()
        assertEquals(Res.string.annotations_invalid, state.value.error)
        repository.available = true
        queries.reload()
        runCurrent()
        assertEquals(Res.string.annotations_invalid, state.value.error)
    }

    @Test
    fun unchangedTextKeepsValidationUntilEdited() = runTest {
        val state = MutableStateFlow(AnnotationEditorState())
        val exchange = AnnotationExchange(state, Pages())
        exchange.geoJson(true)
        exchange.geoJsonText("bad")
        assertNull(exchange.prepareImport())
        exchange.geoJsonText("bad")
        assertEquals(Res.string.annotations_geojson_error, state.value.error)
        exchange.geoJsonText("changed")
        assertNull(state.value.error)
    }

    @Test
    fun clearingFailedMoveRestoresUnderlyingReadError() {
        val layer = AnnotationLayerState(AnnotationKind.MARKER, objectStates = mapOf(
            "marker" to AnnotationObjectUiState(calloutOpen = true, invalidMove = true)
        ))
        val state = AnnotationEditorState(layers = listOf(layer), viewportFailed = true)
        assertEquals(Res.string.annotations_invalid, state.error)
        val hidden = AnnotationLayer.MarkersLayer.visibility(state.layers, false)
        assertEquals(Res.string.annotations_load_error, state.copy(layers = hidden).error)
        assertEquals(Res.string.annotations_load_error, state.copy(layers = state.layers.retainObjects(emptyList())).error)
    }

    @Test
    fun cancelledExportCannotOpenDialogInNextSession() = runTest {
        val state = MutableStateFlow(AnnotationEditorState())
        val gate = CompletableDeferred<Unit>()
        val exchange = AnnotationExchange(state, Pages(gate))
        val export = launch { exchange.export(map) }
        runCurrent()
        export.cancel()
        val next = AnnotationEditorState(panel = true)
        state.value = next
        gate.complete(Unit)
        export.join()
        assertEquals(next, state.value)
    }

    private class Pages(private val gate: CompletableDeferred<Unit>? = null) : AnnotationRepository {
        var available = gate != null

        override suspend fun annotations(
            packageId: PackageId,
            bounds: BoundingBox?,
            after: String?,
        ): PackageResult<AnnotationPage> {
            withContext(NonCancellable) { gate?.await() }
            return if (available) PackageResult.Success(AnnotationPage(emptyList(), null))
            else PackageResult.Failure(PackageFailure.Io)
        }

        override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>) = error("Unexpected save")
        override suspend fun deleteAnnotation(packageId: PackageId, id: String) = error("Unexpected deletion")
    }
}
