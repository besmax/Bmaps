/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.ui

import bes.max.bmaps.feature.constructor.map.presentation.OnlineMapViewModel
import bes.max.bmaps.feature.constructor.map.presentation.MapSourceUi
import kotlinx.collections.immutable.ImmutableList
import bmaps.feature.constructor.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun ConstructorScreen(onOpenLibrary: () -> Unit, onCredentials: (String) -> Unit, onOpenMap: (String, String) -> Unit) {
    val model = metroViewModel<OnlineMapViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = if (maxWidth < 600.dp) 16.dp else 24.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(margin), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(Res.string.constructor_subtitle), style = MaterialTheme.typography.titleMedium)
            val instructions = if (state.source?.supportsAreaSelection == false) {
                Res.string.vector_preview_instructions
            } else Res.string.choose_source_instructions
            Text(stringResource(instructions))
            Box {
                OutlinedButton(onClick = { model.sourceMenu(true) }) { Text(state.source?.let { stringResource(Res.string.map_source_label, it.providerName, it.styleName) } ?: stringResource(Res.string.choose_map_source)) }
                DropdownMenu(state.sourceMenuExpanded, onDismissRequest = { model.sourceMenu(false) }) {
                    val options = remember(state.choices) { state.sourceOptions() }
                    SourceOptions(options, model::selectSource)
                }
            }
            state.source?.let { choice ->
                TextButton(onClick = {
                    try { uri.openUri(choice.policyUrl) }
                    catch (_: Exception) { model.linkFailed() }
                }) { Text(stringResource(Res.string.source_terms)) }
                choice.credentialKey?.let {
                    OutlinedButton(onClick = { onCredentials(it) }) { Text(stringResource(Res.string.manage_api_key)) }
                }
                choice.unavailableReason?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (choice.requiresAccount) {
                    Text(stringResource(Res.string.provider_account_instructions), style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { onOpenMap(choice.providerId, choice.styleId) }, enabled = choice.unavailableReason == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Color.White)) { Text(stringResource(Res.string.open_map)) }
            }
            if (state.source == null) state.error?.let { message ->
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = model::retry) { Text(stringResource(Res.string.retry)) }
            }
            if (state.linkError) Text(stringResource(Res.string.link_unavailable), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onOpenLibrary) { Text(stringResource(Res.string.go_to_library)) }
        }
    }
}

@Composable
private fun SourceOptions(options: ImmutableList<MapSourceUi>, onSelect: (MapSourceUi) -> Unit) {
    options.forEach { option -> SourceOption(option, onSelect) }
}

@Composable
private fun SourceOption(option: MapSourceUi, onSelect: (MapSourceUi) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(Res.string.map_source_label, option.providerName, option.styleName)) },
        onClick = { onSelect(option) },
    )
}
