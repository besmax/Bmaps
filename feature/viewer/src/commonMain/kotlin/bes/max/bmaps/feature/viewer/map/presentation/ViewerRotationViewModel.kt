/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import bes.max.bmaps.core.di.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ViewerRotationViewModel(
    private val preferences: UserPreferencesRepository,
) : ViewModel() {
    private val failures = Channel<Unit>(Channel.CONFLATED)
    val errors = failures.receiveAsFlow()
    val enabled = setting { it.offlineMapRotation }
    val tiltEnabled = setting { it.offlineMapTilt }

    private fun setting(read: (bes.max.bmaps.core.datastore.UserPreferences) -> Boolean) =
        preferences.preferences.map { read(it) }
        .retryWhen { _, attempt ->
            if (attempt == 0L) failures.trySend(Unit)
            emit(false)
            delay(1000)
            true
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setEnabled(enabled: Boolean) = save { preferences.setOfflineMapRotation(enabled) }

    fun setTiltEnabled(enabled: Boolean) = save { preferences.setOfflineMapTilt(enabled) }

    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failures.trySend(Unit)
            }
        }
    }
}

internal fun northRotation(start: Double, progress: Double): Double {
    if (progress >= 1.0) return 0.0
    val signed = ((start % 360.0 + 540.0) % 360.0) - 180.0
    return signed * (1.0 - progress)
}
