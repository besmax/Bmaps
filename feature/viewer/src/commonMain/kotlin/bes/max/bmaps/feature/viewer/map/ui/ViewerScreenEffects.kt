/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorViewModel
import bes.max.bmaps.feature.viewer.position.presentation.MapPositionViewModel
import bes.max.bmaps.feature.viewer.map.presentation.ViewerViewModel
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import bes.max.bmaps.core.mapengine.RasterMapRenderer
import bes.max.bmaps.core.mapengine.MapEvent
import bes.max.bmaps.core.mapengine.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import org.jetbrains.compose.resources.getString

@Composable
internal fun ViewerScreenEffects(
    packageId: PackageId?,
    model: ViewerViewModel,
    renderer: RasterMapRenderer,
    ordinaryOffline: Boolean,
    position: MapPositionViewModel,
    annotations: AnnotationEditorViewModel,
    pyramid: TilePyramid?,
    camera: MapCameraSnapshot?,
    snackbar: SnackbarHostState,
    onMapTap: (bes.max.bmaps.core.mapengine.MapPoint) -> Boolean = { false },
) {
    val mapTap by rememberUpdatedState(onMapTap)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    var cameraOwner by remember(annotations) { mutableStateOf(renderer) }
    LaunchedEffect(annotations, renderer, pyramid, camera, density) {
        val switching = cameraOwner !== renderer
        val current = camera?.takeIf { it.generation == renderer.camera.value?.generation }
        annotations.cameraChanged(pyramid, current, density, switchingRenderer = switching)
        if (current != null) cameraOwner = renderer
    }
    LaunchedEffect(annotations, renderer) {
        renderer.controller.results.collect {
            annotations.cameraResult(it)
            model.locationCameraResult(it)
        }
    }
    DisposableEffect(annotations, renderer) {
        onDispose {
            annotations.cancelExpansion()
            renderer.controller.cancelMove()
        }
    }

    LaunchedEffect(packageId, position, model) { packageId?.let { position.open(it, model.camera) } }
    LaunchedEffect(packageId, model, annotations, ordinaryOffline) {
        if (packageId == null) model.openActivityMap()
        else {
            annotations.open(packageId)
            if (ordinaryOffline) model.openOfflineViewer(packageId) else model.open(packageId)
        }
    }
    LaunchedEffect(model, annotations) {
        model.annotationEvents.collect { (pyramid, event) ->
            if (event is MapEvent.Tap && mapTap(event.position)) return@collect
            if (event !is MapEvent.Tap || !model.state.value.immersive) {
                annotations.mapEvent(pyramid, event)
            }
        }
    }
    LaunchedEffect(annotations, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            annotations.events.collect {
                if (!model.state.value.immersive) snackbar.showSnackbar(getString(it))
            }
        }
    }

    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.events.collect {
                if (!model.state.value.immersive) snackbar.showSnackbar(getString(it))
            }
        }
    }
}
