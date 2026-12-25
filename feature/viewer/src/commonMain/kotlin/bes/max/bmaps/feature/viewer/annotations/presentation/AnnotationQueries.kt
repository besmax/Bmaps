/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.tiles.worldWindow
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationPage
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class AnnotationQueries(
    private val scope: CoroutineScope,
    private val repository: AnnotationRepository,
    private val state: MutableStateFlow<AnnotationEditorState>,
    private val managers: List<AnnotationLayer>,
    private val cancelExpansion: () -> Unit,
) {
    private var bounds: BoundingBox? = null
    private var query: Job? = null
    private var catalogQuery: Job? = null
    var packageId: PackageId? = null
        private set

    fun open(id: PackageId) {
        packageId = id
        bounds = null
        reload()
    }

    fun reload() {
        refresh()
        loadCatalog()
    }

    fun updateBounds(pyramid: TilePyramid, window: MapWindow) {
        val world = pyramid.worldWindow(window)
        val nw = WebMercator.geographic(MapPoint(world.left.coerceIn(0.0, 1.0), world.top.coerceIn(0.0, 1.0))) ?: return
        val se = WebMercator.geographic(MapPoint(world.right.coerceIn(0.0, 1.0), world.bottom.coerceIn(0.0, 1.0))) ?: return
        val next = BoundingBox(nw.longitude, se.latitude, se.longitude, nw.latitude)
        if (bounds == next) return
        bounds = next
        refresh(debounce = true)
    }

    private fun refresh(debounce: Boolean = false) {
        val id = packageId ?: return
        val box = bounds
        query?.cancel()
        query = scope.launch {
            if (debounce) delay(180)
            try {
                val items = mutableListOf<Annotation>()
                var cursor: String? = null
                val cursors = mutableSetOf<String>()
                do {
                    val page = readPage(id, box, cursor)
                    items += page.items
                    cursor = page.nextCursor
                    require(cursor == null || cursors.add(cursor))
                } while (cursor != null && items.size < AnnotationGeoJson.MAX_FEATURES)
                if (!state.value.catalogReady) managers.forEach { it.retainObjects(items) }
                state.update {
                    it.copy(
                        items = items,
                        layers = managers.map { layer -> layer.state },
                        truncated = cursor != null,
                        error = it.error.takeUnless { message -> message == Res.string.annotations_load_error }
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                state.update { it.copy(error = Res.string.annotations_load_error) }
            }
        }
    }

    private fun loadCatalog() {
        val id = packageId ?: return
        catalogQuery?.cancel()
        cancelExpansion()
        state.update {
            it.copy(
                catalog = emptyList(),
                catalogReady = false,
                catalogFailed = false,
                catalogTooMany = false,
                clusterMembers = emptyList(),
                presentation = null
            )
        }
        catalogQuery = scope.launch {
            try {
                val values = mutableListOf<Annotation>()
                val ids = mutableSetOf<String>()
                val cursors = mutableSetOf<String>()
                var cursor: String? = null
                do {
                    val page = readPage(id, null, cursor)
                    require(page.items.all { ids.add(it.id) })
                    values += page.items
                    cursor = page.nextCursor
                    require(cursor == null || cursors.add(cursor))
                    if (values.size > MAX_CLUSTER_OBJECTS || (cursor != null && values.size == MAX_CLUSTER_OBJECTS)) {
                        state.update { it.copy(catalogTooMany = true) }
                        return@launch
                    }
                } while (cursor != null)
                managers.forEach { it.retainObjects(values) }
                state.update {
                    it.copy(catalog = values, catalogReady = true, layers = managers.map { layer -> layer.state })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                state.update { it.copy(catalogFailed = true) }
            }
        }
    }

    private suspend fun readPage(id: PackageId, box: BoundingBox?, cursor: String?): AnnotationPage {
        val result = repository.annotations(id, box, cursor)
        currentCoroutineContext().ensureActive()
        return when (result) {
            is PackageResult.Success -> result.value
            is PackageResult.Failure -> error("Annotation page unavailable")
        }
    }
}
