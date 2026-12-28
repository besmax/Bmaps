/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.projection.ProjTransformerFactory
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MapPositionViewModel(
    private val packages: PackageRepository,
    private val preferences: UserPreferencesRepository,
    private val transformers: ProjTransformerFactory,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MapPositionState())
    val state = mutableState.asStateFlow()
    private val sessions = Mutex()
    private var observation: MapPositionObservation? = null

    fun open(id: PackageId, camera: StateFlow<MapCameraSnapshot?>, retry: Boolean = false) {
        if (!retry && observation?.matches(id, camera) == true) return
        observation?.cancel()
        val next = MapPositionObservation(id, camera, packages, preferences, transformers, mutableState, viewModelScope, sessions)
        observation = next
        mutableState.value = MapPositionState()
        next.start()
    }
}
