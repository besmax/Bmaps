/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import bes.max.bmaps.core.mapengine.integration.MapView
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.tiles.TileConstraint
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.feature.viewer.lab.presentation.VectorLabCategory
import bes.max.bmaps.feature.viewer.lab.presentation.toLabDetails
import bes.max.bmaps.feature.viewer.lab.presentation.vectorLabCategories
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Opens diagnostics for the current vector map and releases inspection when its screen leaves composition. */
@Composable
fun VectorLabControls(renderer: MapRenderer) {
    var panel by remember(renderer) { mutableStateOf(VectorLabPanel.Closed) }
    FilledTonalIconButton(onClick = { panel = VectorLabPanel.Settings }) {
        Icon(painterResource(Res.drawable.ic_info), stringResource(Res.string.lab_vector_diagnostics))
    }
    if (panel == VectorLabPanel.Closed) return
    var city by remember(renderer) { mutableStateOf(false) }
    var pitch by remember(renderer) { mutableIntStateOf(42) }
    if (city) VectorCityPreview(renderer,pitch)
    DisposableEffect(renderer) {
        renderer.setVectorInspection(true)
        onDispose { renderer.setVectorInspection(false) }
    }
    when (panel) {
        VectorLabPanel.Settings -> VectorLabSettings(renderer, city, pitch, { city = it }, { pitch = it },
            onClose = { panel = VectorLabPanel.Inspecting }, onExit = { panel = VectorLabPanel.Closed })
        VectorLabPanel.Inspecting -> SelectedVectorDetails(renderer)
        VectorLabPanel.Closed -> Unit
    }
}

private enum class VectorLabPanel { Closed, Settings, Inspecting }

@Composable
private fun VectorLabSettings(renderer: MapRenderer, city: Boolean, pitch: Int,
    setCity: (Boolean) -> Unit, setPitch: (Int) -> Unit, onClose: () -> Unit, onExit: () -> Unit) {
    val path by renderer.vectorPath.collectAsStateWithLifecycle()
    val available by renderer.vectorCategories.collectAsStateWithLifecycle()
    val hidden by renderer.hiddenVectorCategories.collectAsStateWithLifecycle()
    val categories = remember(available, hidden) { vectorLabCategories(available, hidden) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(Res.string.lab_vector_diagnostics)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                VectorPathOptions(path, renderer::setVectorPath)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.lab_graphics_city), Modifier.weight(1f))
                    Switch(city, setCity)
                }
                if (city) {
                    Text("$pitch°")
                    Slider(pitch.toFloat(), { setPitch(it.toInt()) }, valueRange = 0f..55f)
                }
                InertiaOption(renderer)
                TileTrials(renderer)
                VectorCategoryList(categories, renderer::setVectorCategoryVisible)
                HorizontalDivider()
                VectorLabMetrics(renderer)
                Text(stringResource(Res.string.lab_vector_inspect), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.lab_done)) } },
        dismissButton = { TextButton(onClick = onExit) { Text(stringResource(Res.string.lab_vector_exit)) } },
    )
}

@Composable
private fun TileTrials(renderer: MapRenderer) {
    val selected by renderer.tileTrial.collectAsStateWithLifecycle()
    val painters by renderer.appliedPainters.collectAsStateWithLifecycle()
    val requests by renderer.appliedRequests.collectAsStateWithLifecycle()
    val busy by renderer.trialBusy.collectAsStateWithLifecycle()
    val pool by renderer.poolLimit.collectAsStateWithLifecycle()
    val constraint by renderer.tileConstraint.collectAsStateWithLifecycle()
    Text(stringResource(Res.string.lab_trial_effective, minOf(pool, painters), requests))
    val reason = when (constraint) {
        TileConstraint.Heat -> Res.string.lab_limit_heat
        TileConstraint.Memory -> Res.string.lab_limit_memory
        TileConstraint.Upload -> Res.string.lab_limit_upload
        TileConstraint.Power -> Res.string.lab_limit_power
        TileConstraint.Output -> Res.string.lab_limit_output
        null -> if (pool < painters) Res.string.lab_limit_shared else null
    }
    if (reason != null) Text(stringResource(reason))
    if (busy) Text(stringResource(Res.string.lab_trial_busy))
    Column(Modifier.selectableGroup()) {
        for (trial in TileTrial.entries) TileTrialOption(trial, trial == selected, renderer::setTileTrial)
    }
}

@Composable
private fun TileTrialOption(trial: TileTrial, selected: Boolean, change: (TileTrial) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = { change(trial) }),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null)
        Text(when (trial) {
            TileTrial.Standard -> stringResource(Res.string.lab_trial_standard)
            TileTrial.Feedback -> stringResource(Res.string.lab_trial_feedback)
            TileTrial.Adaptive -> stringResource(Res.string.lab_trial_adaptive)
            else -> stringResource(Res.string.lab_trial_fixed, trial.cpu, trial.outer)
        })
    }
}

@Composable
private fun InertiaOption(renderer: MapRenderer) {
    val adaptive by renderer.adaptiveInertia.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(adaptive, role = Role.Switch, onValueChange = renderer::setAdaptiveInertia),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Switch(checked = adaptive, onCheckedChange = null)
        Text(stringResource(Res.string.lab_adaptive_inertia))
    }
}

@Composable
private fun VectorPathOptions(selected: MapVectorPath, choose: (MapVectorPath) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (path in MapVectorPath.entries) VectorPathOption(path, path == selected) { choose(path) }
    }
}

@Composable
private fun VectorPathOption(path: MapVectorPath, selected: Boolean, choose: () -> Unit) {
    val label = when (path) {
        MapVectorPath.Cpu -> Res.string.lab_vector_cpu
        MapVectorPath.Indexed -> Res.string.lab_vector_indexed
        MapVectorPath.Split -> Res.string.lab_vector_split
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = choose),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null)
        Text(stringResource(label))
    }
}

@Composable
private fun VectorCategoryList(categories: ImmutableList<VectorLabCategory>, change: (String, Boolean) -> Unit) {
    Text(stringResource(Res.string.lab_vector_categories), style = MaterialTheme.typography.titleSmall)
    if (categories.isEmpty()) Text(stringResource(Res.string.lab_vector_no_categories))
    categories.forEach { VectorCategoryItem(it, change) }
}

@Composable
private fun VectorCategoryItem(category: VectorLabCategory, change: (String, Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(category.visible, role = Role.Checkbox,
        onValueChange = { change(category.id, it) }), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(category.visible, onCheckedChange = null)
        val label = when (category.id) {
            "food" -> Res.string.lab_vector_food
            "lodging" -> Res.string.lab_vector_lodging
            "transport" -> Res.string.lab_vector_transport
            "health" -> Res.string.lab_vector_health
            "outdoors" -> Res.string.lab_vector_outdoors
            "shopping" -> Res.string.lab_vector_shopping
            "culture" -> Res.string.lab_vector_culture
            "other" -> Res.string.lab_vector_other
            else -> null
        }
        Text(label?.let { stringResource(it) } ?: category.id)
    }
}

@Composable
private fun VectorLabMetrics(renderer: MapRenderer) {
    val visibility by renderer.vectorVisibility.collectAsStateWithLifecycle()
    val stats by renderer.vectorStats.collectAsStateWithLifecycle()
    val unavailable = stringResource(Res.string.lab_diag_unknown_count)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        visibility?.let {
            Text(stringResource(Res.string.lab_vector_visibility, it.zoom?.toString() ?: unavailable,
                it.pitch, it.inspected, it.evicted, it.candidates, it.icons, it.labelStrips, it.rejected))
        }
        Text(stringResource(Res.string.lab_vector_cpu_time, labMillis(stats.cpuNanos, unavailable)))
        Text(stringResource(Res.string.lab_vector_gpu_time, labMillis(stats.gpuNanos, unavailable)))
        Text(stringResource(Res.string.lab_vector_pacing, labMillis(stats.presentIntervalNanos, unavailable)))
        Text(stringResource(Res.string.lab_vector_memory, stats.residentBytes?.toString() ?: unavailable))
        Text(stringResource(Res.string.lab_vector_uploaded, stats.uploadedBytes?.toString() ?: unavailable))
        Text(stringResource(Res.string.lab_vector_indexed_tiles, stats.indexedTiles?.toString() ?: unavailable))
        Text(stringResource(Res.string.lab_vector_fallback_tiles, stats.fallbackTiles?.toString() ?: unavailable))
    }
}

@Composable
private fun labMillis(nanos: Long?, unavailable: String): String {
    if (nanos == null) return unavailable
    return stringResource(Res.string.lab_diag_decimal, nanos / 1_000_000, nanos / 100_000 % 10)
}

@Composable
internal fun VectorPairButton(renderer: MapRenderer) {
    if (renderer.supportsPairedMaps) {
        FilledTonalButton(onClick = { renderer.compareMaps(true) }) { Text("A / B") }
    }
}

@Composable
internal fun VectorPairScreen(renderer: MapRenderer, rotation: Boolean) {
    DisposableEffect(renderer) {
        onDispose { renderer.compareMaps(false) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        MapView(renderer, Modifier.fillMaxSize(), rotationEnabled = rotation)
        val divider = if (landscape) Modifier.fillMaxHeight().width(2.dp) else Modifier.fillMaxWidth().height(2.dp)
        Box(divider.align(Alignment.Center).background(MaterialTheme.colorScheme.outline))
        PaneLabel("A", Modifier.align(Alignment.TopStart).safeDrawingPadding())
        PaneLabel("B", Modifier.align(if (landscape) Alignment.TopCenter else Alignment.CenterStart)
            .safeDrawingPadding().offset(x = if (landscape) 20.dp else 0.dp, y = if (landscape) 0.dp else 20.dp))
        FilledTonalButton(onClick = { renderer.compareMaps(false) },
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) {
            Text(stringResource(Res.string.lab_done))
        }
    }
}

@Composable
private fun PaneLabel(text: String, modifier: Modifier) {
    Surface(modifier.padding(12.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = .9f)) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun LabPoiPanel(renderer: MapRenderer, modifier: Modifier) {
    var open by remember(renderer) { mutableStateOf(false) }
    FilledTonalButton(onClick = { open = true }, modifier = modifier) {
        Text(stringResource(Res.string.lab_poi))
    }
    if (!open) {
        SelectedVectorDetails(renderer)
        return
    }
    val available by renderer.vectorCategories.collectAsStateWithLifecycle()
    val hidden by renderer.hiddenVectorCategories.collectAsStateWithLifecycle()
    val categories = remember(available, hidden) { vectorLabCategories(available, hidden) }
    AlertDialog(
        onDismissRequest = { open = false },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                VectorCategoryList(categories, renderer::setVectorCategoryVisible)
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(Res.string.lab_done)) } },
    )
}

@Composable
private fun SelectedVectorDetails(renderer: MapRenderer) {
    val selected by renderer.selectedVectorFeature.collectAsStateWithLifecycle()
    val details = remember(selected) { selected?.toLabDetails() }
    details?.let { VectorFeatureDetails(it, renderer::clearVectorFeature) }
}
