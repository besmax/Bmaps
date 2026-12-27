/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import bes.max.bmaps.domain.mapbuilder.download.*
import bes.max.bmaps.domain.mapbuilder.model.*
import bes.max.bmaps.domain.mapbuilder.repository.*
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryListingTest {
    private val state = MutableStateFlow(LibraryState())
    private val map = PackageSummary(PackageId("map"), "Map", null, PackageState.READY, 1, 0)
    private val page = PackageResult.Success(PackagePage(listOf(map), null))
    private val failure = PackageResult.Failure(PackageFailure.NotFound)

    @Test
    fun refreshKeepsLoadedCardsAndUsesCurrentQuery() = runTest {
        val pages = MutableSharedFlow<PackageResult<PackagePage>>()
        val queries = mutableListOf<PackageQuery>()
        val listing = LibraryListing(backgroundScope, state, { queries += it; pages }, { emptyFlow() })
        listing.refresh()
        runCurrent()
        pages.emit(page)
        runCurrent()
        assertEquals("map", state.value.maps.single().id)
        listing.refresh()
        runCurrent()
        assertFalse(state.value.loading)
        assertEquals("map", state.value.maps.single().id)
        assertEquals(queries.first(), queries.last())
    }

    @Test
    fun replacingQueryRetiresOldSubscriptionAndResetsPages() = runTest {
        val old = MutableSharedFlow<PackageResult<PackagePage>>()
        val queries = mutableListOf<PackageQuery>()
        val listing = LibraryListing(backgroundScope, state, {
            queries += it
            if (it.nameContains == "Map") flowOf(page) else old
        }, { emptyFlow() })
        state.update { it.copy(pages = 3) }
        listing.refresh()
        runCurrent()
        assertEquals(1, old.subscriptionCount.value)
        listing.changeQuery(search = "Map", filter = LibraryFilter.FAVOURITES)
        assertTrue(state.value.loading)
        assertEquals(1, state.value.pages)
        runCurrent()
        old.emit(failure)
        runCurrent()
        assertEquals(0, old.subscriptionCount.value)
        assertNull(state.value.error)
        assertEquals("map", state.value.maps.single().id)
        assertTrue(queries.last().favouritesOnly)
        assertEquals("Map", queries.last().nameContains)
    }

    @Test
    fun catalogSuccessCannotHideProgressFailureAndRefreshRetriesIt() = runTest {
        val retry = MutableSharedFlow<PackageResult<List<BuildProgress>>>()
        var attempts = 0
        val listing = LibraryListing(backgroundScope, state, { flowOf(page) }) {
            if (++attempts == 1) flowOf(failure) else retry
        }
        listing.refresh()
        runCurrent()
        assertEquals("map", state.value.maps.single().id)
        assertNotNull(state.value.error)
        listing.refresh()
        runCurrent()
        assertEquals(2, attempts)
        assertNull(state.value.error)
        retry.emit(PackageResult.Success(emptyList()))
        runCurrent()
        assertNull(state.value.error)
    }

    @Test
    fun onlyActiveJobsGetRowsAndRecoveryInformationSurvivesFiltering() = runTest {
        val all = BuildJobState.entries.map { status ->
            BuildProgress(BuildJobId(status.name), map.id, status, 10, 2, 0, 0, 0,
                if (status == BuildJobState.FAILED) PackageFailure.ElevationCredentialsRequired else null)
        }
        val listing = LibraryListing(backgroundScope, state, { flowOf(page) }) {
            flowOf(PackageResult.Success(all))
        }
        listing.refresh()
        runCurrent()
        assertEquals(listOf(BuildJobState.QUEUED, BuildJobState.RUNNING, BuildJobState.FINALIZING),
            state.value.activeDownloads.map { it.state })
        assertTrue(state.value.progress.single { it.state == BuildJobState.FAILED }.needsElevationCredentials)
    }

    @Test
    fun paginationPreservesOrderDeduplicatesAndKeepsFirstPageOnFailure() = runTest {
        state.update { it.copy(pages = 2) }
        val first = PackageResult.Success(PackagePage(listOf(map), "more"))
        val second = PackageResult.Success(PackagePage(listOf(map, map.copy(id = PackageId("other"))), null))
        var fail = false
        val listing = LibraryListing(backgroundScope, state, {
            flowOf(if (it.cursor == null) first else if (fail) failure else second)
        }, { emptyFlow() })
        listing.refresh()
        runCurrent()
        assertEquals(listOf("map", "other"), state.value.maps.map { it.id })
        fail = true
        listing.refresh()
        runCurrent()
        assertEquals("map", state.value.maps.single().id)
        assertTrue(state.value.hasMore)
        assertNotNull(state.value.error)
    }

    @Test
    fun moreRetriesTheFailedPageAndStopsWhenExhausted() = runTest {
        val first = PackageResult.Success(PackagePage(listOf(map), "more"))
        var fail = true
        var calls = 0
        val listing = LibraryListing(backgroundScope, state, {
            calls++
            flowOf(if (it.cursor == null) first else if (fail) failure else page)
        }, { emptyFlow() })
        listing.refresh()
        runCurrent()
        listing.more()
        runCurrent()
        assertNotNull(state.value.error)
        fail = false
        listing.more()
        runCurrent()
        assertEquals(2, state.value.pages)
        assertFalse(state.value.hasMore)
        assertNull(state.value.error)
        listing.more()
        runCurrent()
        assertEquals(5, calls)
    }

    @Test
    fun refreshRestartsCompletedProgressFlow() = runTest {
        var attempts = 0
        val listing = LibraryListing(backgroundScope, state, { flowOf(page) }) {
            attempts++
            flowOf(PackageResult.Success(emptyList()))
        }
        repeat(2) {
            listing.refresh()
            runCurrent()
        }
        assertEquals(2, attempts)
    }
}
