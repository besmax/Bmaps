/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.shell.settings.presentation

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentSetOf

class PreferenceAvailabilityTest {
    @Test
    fun onlyPendingSettingIsDisabledAfterLoading() {
        val loaded = PreferencesState(isLoading = false)
        val saving = loaded.copy(saving = persistentSetOf(PreferenceSetting.THEME))
        assertFalse(PreferencesState().canEdit(PreferenceSetting.THEME))
        assertFalse(loaded.copy(loadFailed = true).canEdit(PreferenceSetting.THEME))
        assertFalse(saving.canEdit(PreferenceSetting.THEME))
        assertTrue(saving.canEdit(PreferenceSetting.CLUSTERING))
        assertTrue(loaded.copy(saveErrors = persistentSetOf(PreferenceSetting.THEME)).canEdit(PreferenceSetting.THEME))
    }

    @Test
    fun unknownCoordinateSystemHidesFormatChoices() {
        val state = PreferencesState(isLoading = false)
        assertTrue(state.showCoordinateFormat)
        assertFalse(state.copy(defaultCoordinateSystem = "unknown").showCoordinateFormat)
    }
}
