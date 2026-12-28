/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.shell.navigation.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.datastore.ThemePreference
import bes.max.bmaps.core.datastore.UserPreferences
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ShellThemeStateTest {
    @Test
    fun changingMapPreferencesLeavesTheShellSnapshotUnchanged() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = ShellPreferencesSource()
            val model = ShellViewModel(repository)
            owner.put("shell", model)
            runCurrent()
            val original = model.state.value
            repository.preferences.value = UserPreferences(clusterMapObjects = false)
            runCurrent()
            assertEquals(original, model.state.value)
            repository.preferences.value = UserPreferences(theme = ThemePreference.DARK)
            runCurrent()
            assertEquals(ThemePreference.DARK, model.state.value.preferences?.theme)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}

private class ShellPreferencesSource : UserPreferencesRepository {
    override val preferences = MutableStateFlow(UserPreferences())
    override suspend fun setTheme(theme: ThemePreference) = error("Unexpected write")
    override suspend fun setClusterMapObjects(enabled: Boolean) = error("Unexpected write")
    override suspend fun setCoordinateFormat(format: CoordinateFormat) = error("Unexpected write")
    override suspend fun setDefaultCoordinateSystem(identifier: String) = error("Unexpected write")
    override suspend fun setDisplayPreferences(
        theme: ThemePreference,
        clusterMapObjects: Boolean,
        coordinateFormat: CoordinateFormat,
        defaultCoordinateSystem: String,
    ) = error("Unexpected write")
}
