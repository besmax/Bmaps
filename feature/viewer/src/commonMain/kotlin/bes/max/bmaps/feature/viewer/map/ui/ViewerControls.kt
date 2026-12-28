/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import kotlinx.coroutines.flow.StateFlow
import bes.max.bmaps.feature.viewer.map.presentation.ViewerControlsState
import bes.max.bmaps.feature.viewer.position.presentation.PositionReadout
import bes.max.bmaps.feature.viewer.position.ui.MapPositionOverlay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import bes.max.bmaps.core.ui.components.MapIconButton
import bes.max.bmaps.core.ui.components.MapIcons
import org.jetbrains.compose.resources.StringResource

@Composable
internal fun ViewerBottomContent(
    positionState: PositionReadout,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    showPosition: Boolean = true,
    editor: @Composable () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().safeDrawingPadding().padding(
            horizontal = 80.dp,
            vertical = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        editor()
        if (showPosition) MapPositionOverlay(positionState, singleLine = singleLine)
    }
}

@Composable
internal fun BoxScope.ViewerMapControls(
    controls: ViewerControlsState,
    camera: StateFlow<MapCameraSnapshot?>,
    cancelExpansion: () -> Unit,
    showLayers: () -> Unit,
    zoomIn: () -> Unit,
    zoomOut: () -> Unit,
    showAttribution: () -> Unit,
    onBack: () -> Unit,
    onNorth: () -> Unit,
    landscape: Boolean,
    onLocation: () -> Unit = {},
    locationUnavailable: Boolean = false,
    locationDescription: String? = null,
    onInteraction: () -> Unit = {},
    rotationEnabled: Boolean = false,
    tiltEnabled: Boolean = false,
    onTiltChange: ((Boolean) -> Unit)? = null,
    onRotationChange: ((Boolean) -> Unit)? = null,
    onAddObject: (() -> Unit)? = null,
) {
    MapIconButton(
        onClick = onBack,
        iconResId = MapIcons.back,
        contentDescription = stringResource(Res.string.viewer_back),
        modifier = Modifier.safeDrawingPadding().padding(16.dp).align(Alignment.TopStart)
    )

    val layers: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (controls.layersVisible) MapIconButton(
                onClick = { onInteraction(); showLayers() },
                iconResId = MapIcons.layers,
                contentDescription = stringResource(Res.string.layers_title),
                enabled = controls.layersEnabled,
            )
            if (onRotationChange != null && controls.layersEnabled) {
                ViewerRotationControls(camera, rotationEnabled, onNorth, onRotationChange, tiltEnabled, onTiltChange) {
                    onInteraction()
                    cancelExpansion()
                }
            }
        }
    }
    val zoom: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MapIconButton(
                onClick = { onInteraction(); cancelExpansion(); zoomIn() },
                iconResId = MapIcons.zoomIn,
                contentDescription = stringResource(Res.string.viewer_zoom_in),
            )
            MapIconButton(
                onClick = { onInteraction(); cancelExpansion(); zoomOut() },
                iconResId = MapIcons.zoomOut,
                contentDescription = stringResource(Res.string.viewer_zoom_out),
            )
        }
    }
    val other: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onAddObject != null) {
                MapIconButton(
                    onClick = {
                        onInteraction()
                        cancelExpansion()
                        onAddObject()
                    },
                    iconResId = Res.drawable.ic_add_object,
                    contentDescription = stringResource(Res.string.add_map_object),
                )
            }
            MapIconButton(
                onClick = { cancelExpansion(); onLocation() },
                iconResId = if (locationUnavailable) MapIcons.myLocationOff else MapIcons.myLocation,
                iconTint = if (locationUnavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                contentDescription = locationDescription ?: stringResource(Res.string.my_location),
                enabled = controls.locationEnabled,
            )
            if (controls.hasAttribution) {
                MapIconButton(
                    onClick = showAttribution,
                    iconResId = Res.drawable.ic_info,
                    contentDescription = stringResource(Res.string.viewer_attribution),
                )
            }
        }
    }
    val rail = Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(16.dp).width(48.dp)
    BoxWithConstraints(rail.fillMaxHeight()) {
        if (landscape || maxHeight < 448.dp) {
            Column(
                Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                layers()
                zoom()
                other()
            }
        } else {
            Box(Modifier.align(Alignment.TopCenter)) { layers() }
            Box(Modifier.align(Alignment.Center)) { zoom() }
            Box(Modifier.align(Alignment.BottomCenter)) { other() }
        }
    }
}

@Composable
internal fun ViewerError(
    error: StringResource,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.safeDrawingPadding().padding(16.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(error))
            TextButton(onClick = onRetry) { Text(stringResource(Res.string.viewer_retry)) }
        }
    }
}
