/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.shell.settings.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.datastore.ThemePreference
import bes.max.bmaps.core.datastore.UserPreferences
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class PreferenceRollbackTest {
    @Test
    fun failedEditRestoresLatestObservationAndKeepsOtherFields() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val repository = DelayedThemeRepository()
        try {
            val model = PreferencesViewModel(repository)
            owner.put("settings", model)
            runCurrent()
            model.selectTheme(ThemePreference.DARK)
            repository.preferences.value = UserPreferences(theme = ThemePreference.LIGHT, clusterMapObjects = false)
            runCurrent()
            assertEquals(ThemePreference.DARK, model.state.value.selectedTheme)
            assertFalse(model.state.value.clusterMapObjects)
            repository.finish.complete(Unit)
            runCurrent()
            assertEquals(ThemePreference.LIGHT, model.state.value.selectedTheme)
            assertFalse(model.state.value.clusterMapObjects)
            assertTrue(model.state.value.saving.isEmpty())
            assertEquals(setOf(PreferenceSetting.THEME), model.state.value.saveErrors)
        } finally {
            repository.finish.complete(Unit)
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}

private class DelayedThemeRepository : UserPreferencesRepository {
    override val preferences = MutableStateFlow(UserPreferences())
    val finish = CompletableDeferred<Unit>()

    override suspend fun setTheme(theme: ThemePreference) {
        finish.await()
        error("Write failed")
    }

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
