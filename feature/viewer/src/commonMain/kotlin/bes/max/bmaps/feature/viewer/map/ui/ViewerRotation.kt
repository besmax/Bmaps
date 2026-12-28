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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.ui.components.MapIconButton
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ViewerNorthReset(camera: StateFlow<MapCameraSnapshot?>, enabled: Boolean?, reset: suspend () -> Unit) {
    if (enabled == false) {
        val currentReset by rememberUpdatedState(reset)
        LaunchedEffect(camera) {
            camera.map { camera -> camera?.let { Triple(it.generation, it.session, it.viewport.rotation != 0.0) } }
                .distinctUntilChanged().collectLatest { session ->
                    if (session?.third == true) currentReset()
                }
        }
    }
}

@Composable
internal fun ViewerRotationControls(
    cameraState: StateFlow<MapCameraSnapshot?>,
    enabled: Boolean,
    onNorth: () -> Unit,
    onChange: (Boolean) -> Unit,
    tiltEnabled: Boolean,
    onTiltChange: ((Boolean) -> Unit)?,
    onInteraction: () -> Unit,
) {
    var settings by remember { mutableStateOf(false) }
    MapIconButton(
        onClick = {
            onInteraction()
            settings = true
        },
        iconResId = Res.drawable.ic_map_settings,
        contentDescription = stringResource(Res.string.offline_map_settings),
    )
    if (enabled) {
        val camera by cameraState.collectAsStateWithLifecycle()
        MapIconButton(
            onClick = {
                onInteraction()
                onNorth()
            },
            iconResId = Res.drawable.ic_map_north,
            contentDescription = stringResource(Res.string.offline_map_north),
            iconTint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.graphicsLayer {
                rotationZ = camera?.viewport?.rotation?.toFloat() ?: 0f
                alpha = if (rotationZ == 0f) 0.65f else 1f
            },
        )
    }
    if (settings) RotationSheet(enabled, onChange, tiltEnabled, onTiltChange) { settings = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RotationSheet(enabled: Boolean, onChange: (Boolean) -> Unit,
    tiltEnabled: Boolean, onTiltChange: ((Boolean) -> Unit)?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.offline_map_settings), style = MaterialTheme.typography.titleLarge)
            MapGestureSwitch(stringResource(Res.string.offline_map_rotation),
                stringResource(Res.string.offline_map_rotation_hint), enabled, onChange)
            if (onTiltChange != null) MapGestureSwitch(stringResource(Res.string.offline_map_tilt),
                stringResource(Res.string.offline_map_tilt_hint), tiltEnabled, onTiltChange)
        }
    }
}

@Composable
private fun MapGestureSwitch(title: String, hint: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = enabled, onCheckedChange = null)
    }
}
