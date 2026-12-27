/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

internal class ViewerEdits(
    private val scope: CoroutineScope,
    private val packages: PackageRepository,
    private val mutableState: MutableStateFlow<ViewerState>,
    private val channel: Channel<StringResource>,
    private val session: ViewerPackageSession,
) {
    private var saving: Job? = null

    fun detach() {
        saving?.cancel()
        saving = null
    }

    fun reopen() = session.reopen(afterSave = saving)

    fun showLayers() {
        if (!session.isOpen || mutableState.value.busy) return
        val manifest = mutableState.value.manifest ?: return
        mutableState.update { it.copy(layersVisible = true, layerDraft = manifest.layers.sortedBy { layer -> layer.renderOrder }) }
    }

    fun layerAppearance(id: LayerId, visible: Boolean, opacity: Double) {
        if (mutableState.value.busy || !opacity.isFinite() || opacity !in 0.0..1.0) return
        mutableState.update { state ->
            val layers = state.layerDraft.map { layer ->
                if (layer.id == id) layer.copy(visible = visible, opacity = opacity) else layer
            }
            state.copy(layerDraft = layers)
        }
    }

    fun previewLayers() { session.configure(mutableState.value.selectedLevel) }

    fun moveLayer(id: LayerId, offset: Int) {
        if (mutableState.value.busy) return
        val layers = mutableState.value.layerDraft.toMutableList()
        val index = layers.indexOfFirst { it.id == id }
        if (index < 0 || index + offset !in layers.indices) return
        val layer = layers.removeAt(index)
        layers.add(index + offset, layer)
        mutableState.update { it.copy(layerDraft = layers) }
        previewLayers()
    }

    fun dismissLayers() {
        if (mutableState.value.busy) return
        mutableState.update { it.copy(layersVisible = false, layerDraft = emptyList()) }
        session.configure(mutableState.value.selectedLevel)
    }

    fun saveLayers() {
        if (!session.isOpen || !mutableState.value.layersVisible || mutableState.value.busy) return
        val layers = mutableState.value.layerDraft.mapIndexed { index, layer -> layer.copy(renderOrder = index) }
        if (!alignedLayers(layers)) {
            channel.trySend(Res.string.layer_alignment_error)
            return
        }
        val presentation = layers.map { LayerPresentation(it.id, it.visible, it.opacity, it.renderOrder) }
        change(onSaved = { applyLayers(presentation) }) { packages.setLayerPresentation(it, presentation) }
    }

    fun favourite() = change { packages.setFavourite(it, !(mutableState.value.summary?.favourite ?: false)) }

    fun avatar(value: MapAvatar) = change { packages.setAvatar(it, value) }

    private fun applyLayers(layers: List<LayerPresentation>) {
        if (!session.isOpen) return
        val byId = layers.associateBy { it.id }
        mutableState.update { current ->
            val manifest = current.manifest ?: return@update current
            current.copy(
                layersVisible = false,
                layerDraft = emptyList(),
                manifest = manifest.copy(layers = manifest.layers.map { layer ->
                    val saved = byId.getValue(layer.id)
                    layer.copy(visible = saved.visible, opacity = saved.opacity, renderOrder = saved.order)
                })
            )
        }
        previewLayers()
    }

    private fun change(
        onSaved: () -> Unit = {},
        action: suspend (PackageId) -> PackageResult<Unit>,
    ) {
        val id = session.packageId ?: return
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true) }
        saving = scope.launch {
            try {
                val result = action(id)
                ensureActive()
                when (result) {
                    is PackageResult.Success -> onSaved()
                    is PackageResult.Failure -> channel.trySend(Res.string.viewer_save_error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                channel.trySend(Res.string.viewer_save_error)
            } finally {
                if (isActive) mutableState.update { it.copy(busy = false) }
            }
        }
    }
}
