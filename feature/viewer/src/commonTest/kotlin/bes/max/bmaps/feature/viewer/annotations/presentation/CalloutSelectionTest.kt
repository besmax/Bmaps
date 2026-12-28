/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.datastore.*
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.projection.ProjTransformerFactory
import bes.max.bmaps.feature.viewer.map.presentation.LocalOnlyRepository
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CalloutSelectionTest {
    @Test
    fun reselectingSamePointWithinOneFrameRestartsClearedLookup() = runTest {
        withAnnotationOwner { owner ->
            val repository = LocalOnlyRepository()
            val model = CalloutLocationViewModel(repository, Preferences(), ProjTransformerFactory())
            owner.attach(model)
            val point = GeographicCoordinate(10.0, 10.0)
            model.select(repository.id, point, true)
            runCurrent()
            assertEquals(listOf("open", "close"), repository.operations)
            model.select(null, null, false)
            model.select(repository.id, point, true)
            runCurrent()
            assertEquals(listOf("open", "close", "open", "close"), repository.operations)
        }
    }

    private class Preferences : UserPreferencesRepository {
        private val values = MutableStateFlow(UserPreferences())
        override val preferences = values.asStateFlow()
        override suspend fun setDefaultCoordinateSystem(identifier: String) { values.update { it.copy(defaultCoordinateSystem = identifier) } }
        override suspend fun setCoordinateFormat(format: CoordinateFormat) { values.update { it.copy(coordinateFormat = format) } }
        override suspend fun setTheme(theme: ThemePreference) { values.update { it.copy(theme = theme) } }
        override suspend fun setClusterMapObjects(enabled: Boolean) { values.update { it.copy(clusterMapObjects = enabled) } }
        override suspend fun setDisplayPreferences(theme: ThemePreference, clusterMapObjects: Boolean,
            coordinateFormat: CoordinateFormat, defaultCoordinateSystem: String) {
            values.value = UserPreferences(theme, defaultCoordinateSystem, clusterMapObjects, coordinateFormat)
        }
    }
}
