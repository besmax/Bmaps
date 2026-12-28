/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.shell.settings.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.datastore.DisplayCoordinateSystem
import bes.max.bmaps.core.datastore.ThemePreference
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf

@Immutable
data class PreferencesState(
    val isLoading: Boolean = true,
    val selectedTheme: ThemePreference = ThemePreference.SYSTEM,
    val defaultCoordinateSystem: String = "EPSG:4326",
    val clusterMapObjects: Boolean = true,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DECIMAL_DEGREES,
    val loadFailed: Boolean = false,
    val saving: PersistentSet<PreferenceSetting> = persistentSetOf(),
    val saveErrors: PersistentSet<PreferenceSetting> = persistentSetOf(),
) {
    val ready: Boolean get() = !isLoading && !loadFailed
    val showCoordinateFormat: Boolean get() = DisplayCoordinateSystem.fromIdentifier(defaultCoordinateSystem) != null

    internal val mapSettings: MapSettingsUi
        get() = MapSettingsUi(
            clusterMapObjects = clusterMapObjects,
            clusteringStatus = status(PreferenceSetting.CLUSTERING),
            coordinateSystem = defaultCoordinateSystem,
            systemStatus = status(PreferenceSetting.COORDINATE_SYSTEM),
            coordinateFormat = coordinateFormat.takeIf { showCoordinateFormat },
            formatStatus = status(PreferenceSetting.COORDINATE_FORMAT),
        )

    fun canEdit(setting: PreferenceSetting): Boolean = status(setting).enabled

    internal fun status(setting: PreferenceSetting): PreferenceStatus = when {
        !ready -> PreferenceStatus.DISABLED
        setting in saving -> PreferenceStatus.SAVING
        setting in saveErrors -> PreferenceStatus.FAILED
        else -> PreferenceStatus.AVAILABLE
    }
}
