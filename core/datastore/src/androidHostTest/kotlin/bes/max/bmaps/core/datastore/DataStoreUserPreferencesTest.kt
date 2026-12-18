/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class DataStoreUserPreferencesTest {
    @Test
    fun preferencesSurviveClosingAndReopeningTheFile() = runTest {
        val directory = Files.createTempDirectory("bmaps-preferences").toFile()
        val file = directory.resolve("test.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repository = DataStoreUserPreferences(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertEquals(UserPreferences(), repository.preferences.first())
            assertEquals(false, repository.preferences.first().offlineMapRotation)
            assertEquals("#E53935", repository.preferences.first().markerColor)
            assertEquals("place", repository.preferences.first().markerIcon)
            repository.setMarkerStyle("#112233", "camp")
            repository.setOfflineMapRotation(true)
            repository.setTheme(ThemePreference.DARK)
            repository.setDefaultCoordinateSystem("EPSG:3857")
            repository.setDisplayPreferences(ThemePreference.DARK, false, CoordinateFormat.DECIMAL_DEGREES, "EPSG:3857")
            coroutineScope {
                launch { repository.setClusterMapObjects(true) }
                launch { repository.setCoordinateFormat(CoordinateFormat.DEGREES_MINUTES) }
            }
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val reopened = DataStoreUserPreferences(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertEquals(UserPreferences(ThemePreference.DARK, "EPSG:3857", true, CoordinateFormat.DEGREES_MINUTES,
                offlineMapRotation = true, markerColor = "#112233", markerIcon = "camp"), reopened.preferences.first())
            reopened.setOfflineMapRotation(false)
            assertEquals(false, reopened.preferences.first().offlineMapRotation)
            assertEquals("camp", reopened.preferences.first().markerIcon)
            reopened.setTheme(ThemePreference.LIGHT)
            assertEquals("EPSG:3857", reopened.preferences.first().defaultCoordinateSystem)
            assertEquals(true, reopened.preferences.first().clusterMapObjects)
            assertEquals(CoordinateFormat.DEGREES_MINUTES, reopened.preferences.first().coordinateFormat)
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            directory.deleteRecursively()
        }
    }

    @Test
    fun unknownThemeFallsBackWithoutDiscardingOtherPreferences() = runTest {
        val directory = Files.createTempDirectory("bmaps-preferences").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { directory.resolve("test.preferences_pb") }
            store.edit {
                it[stringPreferencesKey("theme")] = "FUTURE_THEME"
                it[stringPreferencesKey("default_coordinate_system")] = "local:custom"
            }
            assertEquals(
                UserPreferences(ThemePreference.SYSTEM, "local:custom"),
                DataStoreUserPreferences(store).preferences.first(),
            )
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            directory.deleteRecursively()
        }
    }
}
