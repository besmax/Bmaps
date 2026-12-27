/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.StringResource

internal class ViewerPackageSession(
    private val scope: CoroutineScope,
    private val packages: PackageRepository,
    private val mutableState: MutableStateFlow<ViewerState>,
    private val channel: Channel<StringResource>,
    private val scene: ViewerScene,
) {
    // A cancelled intermediate retry must not break the chain of pending closes.
    private val lifetime = Mutex()
    private var opening: Job? = null
    private var observation: Job? = null
    private var opened: OpenedPackage? = null
    var packageId: PackageId? = null
        private set

    val isOpen: Boolean get() = opened != null

    fun open(id: PackageId) {
        packageId = id
        observation?.cancel()
        observation = scope.launch {
            packages.observe(id).collect { result ->
                ensureActive()
                when (result) {
                    is PackageResult.Success -> mutableState.update { it.copy(summary = result.value) }
                    is PackageResult.Failure -> report(failureText(result.reason))
                }
            }
        }
        reopen()
    }

    fun openActivityMap() {
        observation?.cancel()
        packageId = null
        replace { scene.runRenderers() }
    }

    fun reopen(afterSave: Job? = null) {
        val id = packageId ?: return
        scene.resetScene()
        mutableState.update {
            it.copy(loading = true, error = null, tileWarning = null, layersVisible = false, layerDraft = emptyList())
        }
        replace {
            afterSave?.join()
            runPackage(id)
        }
    }

    fun configure(level: Int?) {
        opened?.let { scene.configure(it, level) }
    }

    private fun replace(run: suspend () -> Unit) {
        opening?.cancel()
        opened = null
        opening = scope.launch {
            lifetime.withLock {
                ensureActive()
                run()
            }
        }
    }

    private suspend fun runPackage(id: PackageId) {
        var handle: OpenedPackage? = null
        try {
            val result = packages.open(id)
            if (result is PackageResult.Success) handle = result.value
            currentCoroutineContext().ensureActive()
            when (result) {
                is PackageResult.Failure -> report(failureText(result.reason))
                is PackageResult.Success -> display(result.value)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            report(Res.string.viewer_open_error)
        } finally {
            opened = null
            withContext(NonCancellable) {
                try {
                    handle?.close()
                } catch (_: Exception) {
                    channel.trySend(Res.string.viewer_close_error)
                }
            }
        }
    }

    private suspend fun display(session: OpenedPackage) {
        val manifest = session.manifest
        val layer = manifest.layers.firstOrNull() ?: return report(Res.string.viewer_empty)
        if (!alignedLayers(manifest.layers)) return report(Res.string.layer_alignment_error)
        val levels = layer.zoomLevels.ifEmpty { (layer.zoomRange.min..layer.zoomRange.max).toSet() }.sorted()
        val regions = WebMercator.splitBounds(layer.bounds).orEmpty()
        opened = session
        mutableState.update { it.copy(manifest = manifest, levels = levels, regionCount = regions.size) }
        configure(mutableState.value.selectedLevel?.takeIf { it in levels })
        scene.runRenderers()
    }

    private fun report(message: StringResource) {
        mutableState.update { it.copy(loading = false, error = message) }
    }
}

private fun failureText(failure: PackageFailure): StringResource = when (failure) {
    PackageFailure.NotFound -> Res.string.viewer_not_found
    PackageFailure.NotReady -> Res.string.viewer_not_ready
    PackageFailure.CorruptData -> Res.string.viewer_corrupt
    is PackageFailure.UnsupportedVersion, PackageFailure.UnsupportedContent, PackageFailure.UnsupportedCoordinateSystem -> Res.string.viewer_unsupported
    else -> Res.string.viewer_open_error
}
