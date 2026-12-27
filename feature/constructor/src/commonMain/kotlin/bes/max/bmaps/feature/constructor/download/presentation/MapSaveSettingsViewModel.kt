/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package bes.max.bmaps.feature.constructor.download.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.download.DownloadSizeEstimator
import bes.max.bmaps.domain.mapbuilder.elevation.supportsTileRequest
import bes.max.bmaps.domain.providers.ElevationDataset
import bes.max.bmaps.feature.constructor.map.presentation.MapChoice
import bmaps.feature.constructor.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.time.Clock
import kotlinx.collections.immutable.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MapSaveSettingsViewModel(estimator: DownloadSizeEstimator) : ViewModel() {
    private val mutableState = MutableStateFlow(MapSaveSettingsState())
    val state = mutableState.asStateFlow()
    private val eventChannel = Channel<MapSaveSettings>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()
    private val estimates = MapSaveEstimates(viewModelScope, estimator, mutableState)
    private var sources: MapSaveSources? = null
    internal val source: MapChoice? get() = sources?.root

    fun initialize(area: BoundingBox, range: ZoomRange, previous: MapSaveSettings? = null, choice: MapChoice? = null) {
        if (sources != null) return
        if (WebMercator.splitBounds(area) == null || range.min !in 0..52 || range.max !in range.min..52) {
            mutableState.value = state.value.copy(error = Res.string.unsupported_area_or_zoom)
            return
        }
        val ids = mutableSetOf("base")
        val restored = previous?.layers.orEmpty().map { layer ->
            if (ids.add(layer.id)) layer else layer.copy(id = kotlin.uuid.Uuid.random().toString())
        }
        val session = MapSaveSources(area, choice, restored)
        sources = session
        val available = range.min..range.max
        val selected = previous?.levels?.filter { it in available }.orEmpty()
        val levels = when {
            previous == null -> 13.coerceIn(available)..15.coerceIn(available)
            selected.isEmpty() -> range.min..range.min
            else -> selected.min()..selected.max()
        }
        val initial = MapSaveSettingsState(
            name = previous?.name ?: defaultMapName(),
            availableLevels = available.toImmutableList(),
            selectedLevels = levels.toImmutableSet(),
            layers = restored.map { it.choice.displayLayer(it.id, it.visible) }.toPersistentList(),
            root = choice?.displaySource(),
            rootVisible = previous?.rootVisible ?: true,
            vector = choice?.style?.content?.isBasicVector == true,
            elevationDataset = previous?.elevationDataset ?: ElevationDataset.NONE,
        )
        estimates.update(session, initial)
    }

    fun showLayerPicker(show: Boolean) {
        mutableState.value = state.value.copy(addingLayer = show)
    }

    fun addLayer(choice: MapChoice) {
        val session = sources ?: return
        val current = state.value
        if (current.layers.size >= 31) {
            mutableState.value = current.copy(error = Res.string.layer_limit, addingLayer = false)
            return
        }
        val layer = AdditionalLayer(kotlin.uuid.Uuid.random().toString(), choice)
        val settings = session.snapshot(current)
        val composition = settings.copy(layers = settings.layers + layer, elevationDataset = ElevationDataset.NONE)
        val error = validateComposition(composition, session.root ?: return)
        if (error != null) {
            mutableState.value = current.copy(error = error, addingLayer = false)
            return
        }
        session.attach(layer)
        val layers = current.layers.add(choice.displayLayer(layer.id, true))
        estimates.update(session, current.copy(layers = layers, addingLayer = false, error = null))
    }

    fun removeLayer(id: String) {
        val session = sources ?: return
        val current = state.value
        session.remove(id)
        estimates.update(session, current.copy(layers = current.layers.removeAll { it.id == id }))
    }

    fun moveLayer(id: String, offset: Int) {
        val layers = state.value.layers
        val index = layers.indexOfFirst { it.id == id }
        if (index < 0 || index + offset !in layers.indices) return
        mutableState.value = state.value.copy(layers = layers.removeAt(index).add(index + offset, layers[index]))
    }

    fun layerVisibility(id: String?, visible: Boolean) {
        val current = state.value
        if (id == null) {
            mutableState.value = current.copy(rootVisible = visible)
            return
        }
        val index = current.layers.indexOfFirst { it.id == id }
        if (index < 0) return
        val layer = current.layers[index].copy(visible = visible)
        mutableState.value = current.copy(layers = current.layers.set(index, layer))
    }

    fun elevation(dataset: ElevationDataset) {
        val session = sources ?: return
        estimates.update(session, state.value.copy(elevationDataset = dataset, error = null))
    }

    fun name(value: String) {
        mutableState.value = state.value.copy(name = value.take(120), error = null)
    }

    fun selectZoomRange(minimum: Int, maximum: Int) {
        val available = state.value.availableLevels
        if (minimum > maximum || minimum !in available || maximum !in available) return
        val session = sources ?: return
        val levels = (minimum..maximum).toImmutableSet()
        estimates.update(session, state.value.copy(selectedLevels = levels, error = null))
    }

    fun confirm() {
        val session = sources ?: return
        val current = state.value
        val settings = session.snapshot(current)
        val error = when {
            settings.name.isBlank() || settings.name.any { it.code < 32 } -> Res.string.invalid_map_name
            settings.levels.isEmpty() -> Res.string.zoom_selection_required
            !settings.elevationDataset.supportsTileRequest(settings.bounds, settings.levels) -> Res.string.elevation_area_unsupported
            settings.sizeEstimate?.estimatedPackageBytes == null -> Res.string.selection_estimate_unavailable
            else -> null
        }
        mutableState.value = current.copy(error = error)
        if (error == null) eventChannel.trySend(settings)
    }
}

internal fun defaultMapName(): String {
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    fun Int.two() = toString().padStart(2, '0')
    return "${now.year}-${now.month.number.two()}-${now.day.two()}_${now.hour.two()}:${now.minute.two()}"
}
