/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationImport
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import kotlin.uuid.Uuid
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class AnnotationExchange(
    private val state: MutableStateFlow<AnnotationEditorState>,
    private val repository: AnnotationRepository,
) {
    private var pending: List<Annotation>? = null

    fun reset() {
        pending = null
    }

    fun geoJson(show: Boolean) {
        if (state.value.busy) return
        reset()
        state.update {
            it.copy(document = if (show) AnnotationDocument.Import() else null, panel = false)
        }
    }

    fun geoJsonText(value: String) {
        if (state.value.document !is AnnotationDocument.Import || state.value.busy || value.length > AnnotationGeoJson.MAX_BYTES) return
        if (state.value.geoJson == value) return
        reset()
        state.update { it.copy(document = AnnotationDocument.Import(value)) }
    }

    suspend fun prepareImport(): List<Annotation>? {
        val document = state.value.document as? AnnotationDocument.Import ?: return null
        pending?.let { return it }
        val text = document.text
        return try {
            withContext(Dispatchers.Default) {
                val decoded = AnnotationImport.decode(text)
                require(decoded.isNotEmpty() && decoded.all { AnnotationValidation.error(it) == null })
                decoded.map { it.copy(id = Uuid.random().toString()) }
            }.also { currentCoroutineContext().ensureActive() }
                .takeIf { state.value.document === document }
                ?.also { pending = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            state.update { if (it.document === document) it.copy(document = document.copy(invalid = true)) else it }
            null
        }
    }

    suspend fun export(id: PackageId) {
        val values = mutableListOf<Annotation>()
        var cursor: String? = null
        val cursors = mutableSetOf<String>()
        do {
            val result = repository.annotations(id, after = cursor)
            currentCoroutineContext().ensureActive()
            val page = (result as? PackageResult.Success)?.value ?: error("Read failed")
            values += page.items
            require(values.size <= AnnotationGeoJson.MAX_FEATURES)
            cursor = page.nextCursor
            require(cursor == null || cursors.add(cursor))
        } while (cursor != null)
        val text = withContext(Dispatchers.Default) { AnnotationGeoJson.encode(values) }
        currentCoroutineContext().ensureActive()
        reset()
        state.update { it.copy(document = AnnotationDocument.Export(text), panel = false) }
    }
}
