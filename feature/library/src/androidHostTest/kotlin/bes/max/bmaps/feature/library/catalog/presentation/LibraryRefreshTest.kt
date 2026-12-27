/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.domain.mapbuilder.download.DownloadExecutor
import bes.max.bmaps.domain.mapbuilder.download.PackageBuildStorage
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import bes.max.bmaps.domain.mapbuilder.repository.PackagePage
import bes.max.bmaps.domain.mapbuilder.repository.PackageQuery
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import java.lang.reflect.Proxy
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRefreshTest {
    @Test
    fun resumeKeepsCardsInPlaceUntilFreshSizesArrive() = checkRefresh(listOf(
        PackageSummary(PackageId("city"), "City", null, PackageState.READY, 42, 0)
    ))

    @Test
    fun resumeKeepsAnEmptyLibraryVisible() = checkRefresh(emptyList())

    private fun checkRefresh(items: List<PackageSummary>) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val pages = MutableSharedFlow<PackageResult<PackagePage>>()
            val queries = mutableListOf<PackageQuery>()
            val model = LibraryViewModel(
                stub<PackageRepository> { args ->
                    queries.add(args.single() as PackageQuery)
                    pages
                },
                stub<PackageBuildStorage> { emptyFlow<Nothing>() },
                stub<DownloadExecutor> { error("Unexpected download") },
            )
            owner.put("library", model)
            runCurrent()
            assertTrue(model.state.value.loading)
            pages.emit(PackageResult.Success(PackagePage(items, null)))
            runCurrent()
            val loaded = model.state.value
            assertFalse(loaded.loading)
            assertEquals(items.size, loaded.maps.size)

            model.refresh()
            runCurrent()
            assertEquals(2, queries.size)
            assertEquals(queries.first(), queries.last())
            assertEquals(loaded, model.state.value)
            val updated = PackageSummary(PackageId("city"), "City", null, PackageState.READY, 64, 0)
            pages.emit(PackageResult.Success(PackagePage(listOf(updated), null)))
            runCurrent()
            assertEquals(64L, model.state.value.maps.single().sizeBytes)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private inline fun <reified T> stub(crossinline call: (Array<out Any?>) -> Any): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, args ->
            call(args ?: emptyArray())
        } as T
}
