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
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.MapRendererEvent
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ViewerViewModel(packages: PackageRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ViewerState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<StringResource>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private val scene = ViewerScene(mutableState)
    private val session = ViewerPackageSession(viewModelScope, packages, mutableState, channel, scene)
    private val edits = ViewerEdits(viewModelScope, packages, mutableState, channel, session)
    private val motion = ViewerCameraMotion(viewModelScope, scene, state, channel, ::selectRegion)
    val annotationEvents = scene.annotationEvents
    val renderer: MapRenderer get() = scene.renderer
    internal val activeRenderer = scene.activeRenderer
    internal val camera = scene.camera
    internal val rendererConfig get() = scene.rendererConfig
    internal val generation get() = scene.generation

    init {
        scene.observe(viewModelScope, motion::applyPendingLocation)
    }

    fun open(id: PackageId) {
        if (session.packageId == id) return
        edits.detach()
        motion.reset()
        mutableState.value = ViewerState()
        session.open(id)
    }

    fun openActivityMap(force: Boolean = false) {
        if (state.value.vectorOnly && !force) return
        edits.detach()
        motion.reset()
        scene.activityMap()
        session.openActivityMap()
    }

    fun retry() {
        if (scene.retryStopped()) return
        if (state.value.vectorOnly) openActivityMap(force = true) else session.reopen()
    }

    fun selectLevel(level: Int?) {
        if (level != null && level !in state.value.levels) return
        if (level == state.value.selectedLevel && state.value.error == null) return
        session.configure(level)
    }

    fun selectRegion(region: Int) {
        if (region !in 0 until state.value.regionCount || region == state.value.region) return
        mutableState.update { it.copy(region = region, annotationPyramid = null) }
        session.configure(state.value.selectedLevel)
    }

    fun fitCoordinates(coordinates: List<GeographicCoordinate>) = motion.fitCoordinates(coordinates)

    fun centerLocation(coordinate: GeographicCoordinate) = motion.centerLocation(coordinate)

    fun followActivityLocation(coordinate: GeographicCoordinate, force: Boolean = false) =
        motion.followActivityLocation(coordinate, force)

    fun cancelLocationMove() = motion.cancelLocationMove()

    fun toggleImmersive() { mutableState.update { it.copy(immersive = !it.immersive) } }

    fun showReliefSettings() {
        if (state.value.busy || state.value.manifest?.elevation == null) return
        dismissLayers()
        mutableState.update { it.copy(reliefDialogVisible = true) }
    }

    fun dismissReliefSettings() { mutableState.update { it.copy(reliefDialogVisible = false) } }

    fun refreshRelief() {
        mutableState.update { it.copy(layersVisible = false, layerDraft = emptyList()) }
        session.reopen()
    }

    fun showLayers() = edits.showLayers()

    fun layerAppearance(id: LayerId, visible: Boolean, opacity: Double) = edits.layerAppearance(id, visible, opacity)

    fun previewLayers() = edits.previewLayers()

    fun moveLayer(id: LayerId, offset: Int) = edits.moveLayer(id, offset)

    fun dismissLayers() = edits.dismissLayers()

    fun saveLayers() = edits.saveLayers()

    fun favourite() = edits.favourite()

    fun avatar(value: MapAvatar) = edits.avatar(value)

    fun openLink(url: String, open: (String) -> Unit) {
        try { open(url) }
        catch (_: Exception) { channel.trySend(Res.string.viewer_link_error) }
    }

    fun showAttribution(show: Boolean) { mutableState.update { it.copy(attributionVisible = show) } }

    fun showDetails(show: Boolean) { mutableState.update { it.copy(details = show) } }

    internal fun focusActivityPreview(lines: List<TrackLine>) = motion.focusActivityPreview(lines)

    internal fun locationCameraResult(result: CameraMoveResult) = motion.locationCameraResult(result)

    internal suspend fun resetNorth(locked: Boolean) = motion.resetNorth(locked)

    internal fun handleEvent(owner: MapRenderer, tagged: MapRendererEvent) = scene.handleEvent(owner, tagged)
}
