/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.datastore.*
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.projection.ProjTransformerFactory
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.feature.viewer.map.presentation.LocalOnlyRepository
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MapPositionLifetimeTest {
    @Test
    fun replacingCameraForTheSamePackageMovesObservationToNewSource() = fixture { model, preferences ->
        val id = PackageId("a")
        val previous = camera(.25)
        val current = camera(.75)
        preferences.release.complete(Unit)
        model.open(id, previous)
        runCurrent()
        model.open(id, current)
        previous.value = null
        preferences.reopened.await()
        model.state.first { it.coordinate != null }
        assertTrue(assertNotNull(model.state.value.coordinate).longitude > 0)
    }

    @Test
    fun rapidRetryWaitsForOriginalObserverToFinishCleanup() = fixture { model, preferences ->
        val id = PackageId("a")
        val camera = camera(.5)
        model.open(id, camera)
        runCurrent()
        assertEquals(1, preferences.started)
        model.open(id, camera(.25), retry = true)
        runCurrent()
        model.open(id, camera(.75), retry = true)
        runCurrent()
        assertEquals(1, preferences.started)
        preferences.release.complete(Unit)
        preferences.reopened.await()
        model.state.first { it.coordinate != null }
        assertTrue(assertNotNull(model.state.value.coordinate).longitude > 0)
        runCurrent()
        assertEquals(2, preferences.started)
    }

    @Test
    fun identicalOpenPreservesObservationAndNullCenterClearsCoordinates() = fixture { model, preferences ->
        val id = PackageId("a")
        val camera = camera(.5)
        model.open(id, camera)
        runCurrent()
        assertNotNull(model.state.value.coordinate)
        model.open(id, camera)
        camera.value = null
        runCurrent()
        assertEquals(1, preferences.started)
        assertNull(model.state.value.coordinate)
        assertFalse(model.state.value.sampling)
    }

    @Test
    fun retryClosesPackageDeliveredAfterCancellation() = runTest {
        val local = LocalOnlyRepository()
        val acquired = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val packages = object : PackageRepository by local {
            override suspend fun open(id: PackageId) = withContext(NonCancellable) {
                val result = local.open(id)
                acquired.complete(Unit)
                release.await()
                result
            }
        }
        observe(packages) { model, preferences ->
            preferences.release.complete(Unit)
            model.open(local.id, camera(.5))
            acquired.await()
            try {
                model.open(local.id, MutableStateFlow(null), retry = true)
                runCurrent()
            } finally {
                release.complete(Unit)
            }
            preferences.reopened.await()
            assertEquals(listOf("open", "close"), local.operations)
            assertNull(model.state.value.displayCoordinate)
        }
    }

    private fun camera(x: Double) = MutableStateFlow<MapCameraSnapshot?>(
        MapCameraSnapshot(
            1, TilePyramid(ZoomRange(0, 10)), MapViewport(MapPoint(x, .5), 2.0),
            MapWindow(.25, .375, .75, .625), IntSize(800, 400), 1.0, 10.0,
        ),
    )

    private fun fixture(block: suspend TestScope.(MapPositionViewModel, Preferences) -> Unit) = runTest {
        observe(LocalOnlyRepository(), block)
    }

    private suspend fun TestScope.observe(
        packages: PackageRepository,
        block: suspend TestScope.(MapPositionViewModel, Preferences) -> Unit,
    ) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        val preferences = Preferences()
        val model = MapPositionViewModel(packages, preferences, ProjTransformerFactory())
        val owner = model.viewModelScope.coroutineContext.job
        store.put("position", model)
        try {
            block(model, preferences)
        } finally {
            preferences.release.complete(Unit)
            store.clear()
            owner.join()
            Dispatchers.resetMain()
        }
    }

    private class Preferences : UserPreferencesRepository {
        val release = CompletableDeferred<Unit>()
        val reopened = CompletableDeferred<Unit>()
        var started = 0
        override val preferences = flow {
            if (++started == 2) reopened.complete(Unit)
            emit(UserPreferences())
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { release.await() }
            }
        }

        override suspend fun setTheme(theme: ThemePreference) = error("Unexpected write")
        override suspend fun setClusterMapObjects(enabled: Boolean) = error("Unexpected write")
        override suspend fun setCoordinateFormat(format: CoordinateFormat) = error("Unexpected write")
        override suspend fun setDisplayPreferences(
            theme: ThemePreference,
            clusterMapObjects: Boolean,
            coordinateFormat: CoordinateFormat,
            defaultCoordinateSystem: String,
        ) = error("Unexpected write")
        override suspend fun setDefaultCoordinateSystem(identifier: String) = error("Unexpected write")
    }
}
