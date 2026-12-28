/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.sharing.PickedDocument
import bes.max.bmaps.domain.activity.exchange.ActivityRouteGpx
import bes.max.bmaps.domain.activity.model.ActivityLimits
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.model.packageRouteId
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationImport
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.viewer.generated.resources.*
import kotlin.uuid.Uuid
import kotlinx.coroutines.*
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

internal class MapObjectImport(
    private val session: MapObjectsSession,
    private val routes: ActivityRouteRepository,
    private val annotations: AnnotationRepository,
    private val elevations: AnnotationElevationResolver,
    private val routesCommitted: (PackageId) -> Unit,
) {
    private var markerRetry: MapMarkerRetry? = null
    private var importJob: Job? = null
    private var pending: Pending? = null

    fun retire(keep: (PackageId, MapMarkerRetry) -> Unit) {
        val owner = session.id ?: return
        fun handOff() {
            val retry = markerRetry ?: return
            markerRetry = null
            keep(owner, retry)
        }
        val job = importJob
        if (job == null) handOff() else job.invokeOnCompletion { handOff() }
    }

    fun restore(retry: MapMarkerRetry) {
        markerRetry = retry
        session.update { retry.summary(it) }
    }

    fun beginImport() {
        if (session.current.busy || session.current.partial) return
        pending = null
        session.update { it.resetImport().copy(importOpen = true) }
    }

    fun text(value: String) {
        if (session.current.busy || session.current.partial) return
        pending = null
        session.update { it.resetImport().copy(importOpen = it.importOpen, text = value) }
    }

    fun closeImport() {
        if (session.current.busy) return
        pending = null
        markerRetry = null
        session.update { it.resetImport() }
    }

    fun cancel() {
        importJob?.cancel()
    }

    fun nativeFailure() {
        session.update { it.copy(importOpen = true, error = Res.string.objects_import_error) }
    }

    fun pick(document: PickedDocument) {
        if (session.current.busy || session.current.partial) {
            document.dispose()
            return
        }
        beginImport()
        work(document.dispose) {
            val text = withContext(Dispatchers.IO) {
                document.open().use { source ->
                    val buffer = Buffer()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.readAtMostTo(buffer, 65_536)
                        if (count == -1L) break
                        require(count > 0 && buffer.size <= ActivityLimits.MAX_IMPORT_BYTES)
                    }
                    buffer.readByteArray().decodeToString(throwOnInvalidSequence = true)
                }
            }
            prepare(text)
        }
    }

    fun prepareText() {
        if (session.current.prepared) return
        val text = session.current.text
        work { prepare(text) }
    }

    fun confirmImport() = work {
        val id = session.id ?: return@work
        val retry = markerRetry
        val draft = pending
        val markers = retry?.markers ?: draft?.annotations ?: return@work
        val selected = retry?.selectedRouteId ?: draft?.routes?.singleOrNull()?.id
        if (draft != null && draft.routes.isNotEmpty()) {
            when (routes.saveImported(draft.routes)) {
                is ActivityResult.Failure -> return@work reportFailure()
                is ActivityResult.Success -> {
                    pending = null
                    if (markers.isNotEmpty()) {
                        markerRetry = MapMarkerRetry(markers, selected, draft.routes.size, draft.pointCount)
                        session.update { it.copy(partial = true) }
                    }
                    routesCommitted(id)
                }
            }
        }
        if (markers.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val resolved = elevations.resolve(id, markers)
            currentCoroutineContext().ensureActive()
            require(resolved.all { AnnotationValidation.error(it) == null })
            when (annotations.saveAnnotations(id, resolved)) {
                is PackageResult.Failure -> return@work reportFailure()
                is PackageResult.Success -> markerRetry = null
            }
        }
        pending = null
        session.update { it.resetImport() }
        // An acknowledged commit belongs to the map even if the user cancelled the request.
        session.scope.launch {
            session.send(MapObjectsEvent.Imported)
            selected?.let { session.selection.select(it, fit = true) }
        }
    }

    private suspend fun prepare(text: String) {
        val target = session.id
        val value = withContext(Dispatchers.Default) {
            val bytes = text.encodeToByteArray()
            require(bytes.size <= ActivityLimits.MAX_IMPORT_BYTES)
            if (text.removePrefix("\uFEFF").trimStart().startsWith('<')) {
                val document = ActivityRouteGpx.decodeDocument(Buffer().apply { write(bytes) })
                val markers = document.waypoints.map { point -> Annotation(
                    id = Uuid.random().toString(), kind = AnnotationKind.MARKER,
                    coordinates = listOf(point.coordinate), name = point.name, description = point.description,
                    elevations = point.elevation?.let { listOf(AnnotationElevation(it.meters, it.verticalReference)) }.orEmpty()) }
                Pending(document.routes.map { it.copy(id = target?.value?.let { owner -> packageRouteId(owner, it.id) } ?: it.id) }, markers)
            } else {
                require(bytes.size <= AnnotationGeoJson.MAX_BYTES)
                Pending(emptyList(), AnnotationImport.decode(text).map { it.copy(id = Uuid.random().toString()) })
            }.also { imported ->
                require(imported.routes.isNotEmpty() || imported.annotations.isNotEmpty())
                require(imported.routes.all { ActivityValidation.route(it) == null })
                require(imported.annotations.all { AnnotationValidation.error(it) == null })
            }
        }
        if (target == null) {
            session.update { it.copy(error = Res.string.objects_import_needs_map) }
            return
        }
        pending = value
        session.update { it.copy(importOpen = true, text = "", error = null,
            routeCount = value.routes.size, objectCount = value.annotations.size,
            pointCount = value.pointCount) }
    }

    private fun work(release: () -> Unit = {}, block: suspend () -> Unit) {
        if (session.current.busy) {
            release()
            return
        }
        val job = session.scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                reportFailure()
            }
        }
        importJob = job
        session.update { it.copy(busy = true, error = null) }
        job.invokeOnCompletion {
            try {
                release()
            } finally {
                importJob = null
                session.finishWork()
            }
        }
        job.start()
    }

    private suspend fun reportFailure() {
        currentCoroutineContext().ensureActive()
        session.update { it.copy(error = if (it.partial) Res.string.objects_import_partial else Res.string.objects_import_error) }
    }

    private fun MapObjectsState.resetImport() = copy(
        importOpen = false,
        text = "",
        partial = false,
        error = null,
        routeCount = 0,
        objectCount = 0,
        pointCount = 0,
    )

    private data class Pending(
        val routes: List<ActivityRoute>,
        val annotations: List<Annotation>,
    ) {
        val pointCount = routes.sumOf { route -> route.segments.sumOf { it.vertices.size } } +
            annotations.sumOf { it.coordinates.size }
    }
}
