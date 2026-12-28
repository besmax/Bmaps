/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

internal class AnnotationOperations(
    private val scope: CoroutineScope,
    private val repository: AnnotationRepository,
    private val elevations: AnnotationElevationResolver,
    private val state: MutableStateFlow<AnnotationEditorState>,
    private val channel: Channel<StringResource>,
    private val queries: AnnotationQueries,
    private val onSaved: (Annotation?) -> Unit,
) {
    private var operation: Job? = null
    val exchange = AnnotationExchange(state, repository)

    fun detach() {
        operation?.cancel()
        operation = null
        exchange.reset()
    }

    fun save(value: Annotation, rememberMarker: Boolean = false) {
        execute { id ->
            val marker = value.takeIf { rememberMarker && it.kind == AnnotationKind.MARKER }
            persist(id, listOf(value), marker)
        }
    }

    fun delete(objectId: String) {
        execute { id -> complete(repository.deleteAnnotation(id, objectId), null) }
    }

    fun importAnnotations() {
        execute { id ->
            val values = exchange.prepareImport() ?: return@execute
            persist(id, values, null)
        }
    }

    fun exportGeoJson() {
        execute(Res.string.annotations_export_error, exchange::export)
    }

    private suspend fun persist(id: PackageId, values: List<Annotation>, marker: Annotation?) {
        val resolved = elevations.resolve(id, values)
        currentCoroutineContext().ensureActive()
        complete(repository.saveAnnotations(id, resolved), marker)
    }

    private suspend fun complete(result: PackageResult<Unit>, marker: Annotation?) {
        currentCoroutineContext().ensureActive()
        when (result) {
            is PackageResult.Success -> {
                exchange.reset()
                onSaved(marker)
                queries.reload()
            }
            is PackageResult.Failure -> channel.send(Res.string.annotations_save_error)
        }
    }

    private fun execute(
        failure: StringResource = Res.string.annotations_save_error,
        action: suspend (PackageId) -> Unit,
    ) {
        val id = queries.packageId ?: return
        if (state.value.busy) return
        state.update { it.copy(busy = true) }
        operation = scope.launch {
            try {
                action(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                channel.send(failure)
            } finally {
                if (isActive) state.update { it.copy(busy = false) }
            }
        }
    }
}
