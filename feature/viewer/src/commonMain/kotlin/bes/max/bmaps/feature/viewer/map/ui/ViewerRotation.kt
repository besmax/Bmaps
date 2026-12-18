/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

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
import bes.max.bmaps.feature.viewer.map.presentation.ViewerViewModel
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ViewerNorthReset(model: ViewerViewModel, enabled: Boolean?) {
    if (enabled == false) {
        LaunchedEffect(model) {
            model.camera.map { camera -> camera?.let { it.generation to it.session } }
                .distinctUntilChanged().collectLatest { session ->
                    if (session != null) model.resetNorth(locked = true)
                }
        }
    }
}

@Composable
internal fun ViewerRotationControls(
    model: ViewerViewModel,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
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
        val camera by model.camera.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        MapIconButton(
            onClick = {
                onInteraction()
                scope.launch { model.resetNorth(locked = false) }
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
    if (settings) RotationSheet(enabled, onChange) { settings = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RotationSheet(enabled: Boolean, onChange: (Boolean) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.offline_map_settings), style = MaterialTheme.typography.titleLarge)
            Row(
                Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = onChange)
                    .padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.offline_map_rotation), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(Res.string.offline_map_rotation_hint),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = null)
            }
        }
    }
}
