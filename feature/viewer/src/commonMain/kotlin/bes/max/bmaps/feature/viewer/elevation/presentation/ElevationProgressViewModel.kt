/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.elevation.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationGenerationController
import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationLayerGenerator
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ElevationProgressViewModel(generator: ElevationLayerGenerator, controller: ElevationGenerationController) : ViewModel() {
    private val progress = ElevationProgress(viewModelScope, generator::observe, controller::cancel)
    val state = progress.state

    fun open(id: PackageId) = progress.open(id)

    fun cancel() = progress.cancel()
}
