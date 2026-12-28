/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import bes.max.bmaps.domain.mapbuilder.download.BuildProgress
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import bes.max.bmaps.domain.mapbuilder.repository.PackagePage
import bes.max.bmaps.domain.mapbuilder.repository.PackageQuery
import bmaps.feature.library.generated.resources.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal class LibraryListing(
    private val viewModelScope: CoroutineScope,
    private val mutableState: MutableStateFlow<LibraryState>,
    private val observe: (PackageQuery) -> Flow<PackageResult<PackagePage>>,
    private val observeProgress: () -> Flow<PackageResult<List<BuildProgress>>>,
) {
    private var listing: Job? = null
    private var downloads: Job? = null

    fun changeQuery(search: String = mutableState.value.search, filter: LibraryFilter = mutableState.value.filter) {
        val current = mutableState.value
        if (search == current.search && filter == current.filter) return
        mutableState.update {
            it.copy(search = search, filter = filter, pages = 1, loading = true, maps = persistentListOf(), hasMore = false)
        }
        refresh()
    }

    fun more() {
        val current = mutableState.value
        if (current.loading || !current.hasMore) return
        if (current.catalogError == null) {
            mutableState.update { it.copy(pages = it.pages + 1, loading = true) }
        }
        refresh()
    }

    fun refresh() {
        val snapshot = mutableState.value
        if (downloads?.isActive != true || snapshot.progressError != null) {
            downloads?.cancel()
            mutableState.update { it.copy(progressError = null) }
            downloads = viewModelScope.launch { observeProgress().collect(::updateDownloads) }
        }
        listing?.cancel()
        if (snapshot.catalogError != null) {
            mutableState.update { it.copy(loading = true, catalogError = null) }
        }
        val pageCount = snapshot.pages
        val query = PackageQuery(
            nameContains = snapshot.search,
            favouritesOnly = snapshot.filter == LibraryFilter.FAVOURITES,
            states = when (snapshot.filter) {
                LibraryFilter.READY -> setOf(PackageState.READY)
                LibraryFilter.INCOMPLETE -> PackageState.entries.toSet() - PackageState.READY
                else -> PackageState.entries.toSet()
            }
        )
        listing = viewModelScope.launch {
            observe(query).collectLatest { result ->
                when (result) {
                    is PackageResult.Success -> loadPages(result.value, query, pageCount)
                    is PackageResult.Failure -> mutableState.update {
                        it.copy(catalogError = Res.string.library_load_failed, loading = false)
                    }
                }
            }
        }
    }

    private suspend fun updateDownloads(result: PackageResult<List<BuildProgress>>) {
        currentCoroutineContext().ensureActive()
        when (result) {
            is PackageResult.Success -> {
                val progress = result.value.map { it.toLibraryUi() }.toImmutableList()
                mutableState.update { it.copy(progress = progress, progressError = null) }
            }
            is PackageResult.Failure -> mutableState.update { it.copy(progressError = Res.string.library_load_failed) }
        }
    }

    private suspend fun loadPages(first: PackagePage, query: PackageQuery, count: Int) {
        val maps = first.items.toMutableList()
        var cursor = first.nextCursor
        var failed = false
        for (page in 1 until count) {
            val next = cursor ?: break
            when (val more = observe(query.copy(cursor = next)).first()) {
                is PackageResult.Success -> {
                    maps.addAll(more.value.items)
                    cursor = more.value.nextCursor
                }
                is PackageResult.Failure -> {
                    failed = true
                    break
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val cards = maps.distinctBy { it.id }.map { it.toLibraryUi() }.toImmutableList()
        mutableState.update {
            it.copy(
                maps = cards,
                hasMore = cursor != null,
                catalogError = if (failed) Res.string.library_load_failed else null,
                loading = false
            )
        }
    }
}
