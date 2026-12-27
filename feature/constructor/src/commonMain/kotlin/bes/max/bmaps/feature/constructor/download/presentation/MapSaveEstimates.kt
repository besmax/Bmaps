/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.download.BuildLayerRequest
import bes.max.bmaps.domain.mapbuilder.download.BuildRequest
import bes.max.bmaps.domain.mapbuilder.download.DownloadSizeEstimator
import bes.max.bmaps.domain.mapbuilder.download.TileAreaEstimate
import bes.max.bmaps.domain.mapbuilder.elevation.estimatedTileBytes
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.feature.constructor.map.presentation.MapChoice
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch

internal class MapSaveEstimates(
    private val viewModelScope: CoroutineScope,
    private val estimator: DownloadSizeEstimator,
    private val mutableState: MutableStateFlow<MapSaveSettingsState>,
) {
    private var estimateJob: Job? = null

    fun update(sources: MapSaveSources, next: MapSaveSettingsState) {
        estimateJob?.cancel()
        val fallback = fallback(sources.area, next)
        val choice = sources.root
        val request = choice?.let { request(sources.snapshot(next), it) }
        mutableState.value = next.copy(estimate = fallback, estimating = request != null)
        estimateJob = request?.let { sample(it) }
    }

    private fun fallback(area: BoundingBox, state: MapSaveSettingsState): SaveEstimateUi {
        val single = TileAreaEstimate.estimate(area, state.selectedLevels, 32_000)
        val count = state.layers.size + 1
        val total = if (single.tileCount <= Long.MAX_VALUE / count) single.tileCount * count else Long.MAX_VALUE
        val tiles = TileAreaEstimate.estimate(total)
        val elevation = state.elevationDataset.estimatedTileBytes(area, state.selectedLevels)
        val bytes = elevation?.let { dem ->
            tiles.estimatedPackageBytes?.takeIf { it <= Long.MAX_VALUE - dem }?.plus(dem)
        }
        return SaveEstimateUi(tiles.tileCount, bytes, single.estimatedPackageBytes)
    }

    private fun request(settings: MapSaveSettings, choice: MapChoice): BuildRequest? {
        if (validateComposition(settings.copy(name = "estimate"), choice) != null) return null
        val range = ZoomRange(settings.levels.min(), settings.levels.max())
        val layers = (listOf(choice) + settings.layers.map { it.choice }).mapIndexed { index, source ->
            BuildLayerRequest(
                LayerId(index.toString()), source.id, source.provider.configFor(source.style),
                range, zoomLevels = settings.levels
            )
        }
        return BuildRequest(
            PackageId("estimate"), settings.name, settings.bounds, layers, elevationDataset = settings.elevationDataset
        )
    }

    private fun sample(request: BuildRequest) = viewModelScope.launch {
        val owner = currentCoroutineContext()
        try {
            delay(350)
            estimator.estimates(request).catch { failure ->
                if (failure is CancellationException) throw failure
            }.collect { result ->
                owner.ensureActive()
                mutableState.value = mutableState.value.copy(estimate = result.displayEstimate())
            }
        } finally {
            if (owner.isActive) mutableState.value = mutableState.value.copy(estimating = false)
        }
    }
}
