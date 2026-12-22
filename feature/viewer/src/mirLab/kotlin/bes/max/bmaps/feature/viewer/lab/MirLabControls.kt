/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.diagnostics.tilted
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.mir.ClusterLod
import bes.max.mir.ClusterExpansionMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import org.jetbrains.compose.resources.StringResource

internal data class LabClocks(val camera: MirLabPlayback, val animationMillis: Long) {
    fun advance(delta: Long, animate: Boolean) = LabClocks(
        camera.advanceBy(delta),
        if (animate) (animationMillis + delta) % MirLabScene.PERIOD_MILLIS else animationMillis,
    )
}

internal fun LabOptions.toggleTilt() = copy(
    tiltEnabled = !tiltEnabled, immersive = false, composition = false,
    graphics = if (graphics == MapGraphicsMode.Off) MapGraphicsMode.Perspective else graphics,
    pitch = if (graphics == MapGraphicsMode.Off || tiltEnabled) 0 else pitch,
)

internal fun LabOptions.choose(value: MirLabPreset) = copy(
    graphics = MapGraphicsMode.Off, tiltEnabled = false, immersive = false,
    preset = value, stressMarkers = false, cluster = value == MirLabPreset.CLUSTERS,
    mode = if (value == MirLabPreset.SHOWCASE) MapMarkerMode.Hybrid else mode,
    animated = value in setOf(MirLabPreset.CLUSTERS, MirLabPreset.SHOWCASE, MirLabPreset.HYBRID_SELECTION, MirLabPreset.ANIMATED_CARDS, MirLabPreset.TRACK),
)

private val labels = mapOf(
    MirLabPreset.SHOWCASE to Res.string.lab_showcase,
    MirLabPreset.RASTER_ONLY to Res.string.lab_raster,
    MirLabPreset.DENSE_POINTS to Res.string.lab_points,
    MirLabPreset.ANIMATED_CARDS to Res.string.lab_cards,
    MirLabPreset.HYBRID_SELECTION to Res.string.lab_hybrid,
    MirLabPreset.PHOTOS to Res.string.lab_photos,
    MirLabPreset.CLUSTERS to Res.string.lab_clusters,
    MirLabPreset.TRACK to Res.string.lab_track,
    MirLabPreset.EDITING to Res.string.lab_edit,
)

internal fun labModeLabel(mode: MapMarkerMode): StringResource = when (mode) {
    MapMarkerMode.Native -> Res.string.lab_mode_native
    MapMarkerMode.Compose -> Res.string.lab_mode_compose
    MapMarkerMode.Hybrid -> Res.string.lab_mode_hybrid
}

internal fun surfaceModes(demo: Boolean, field: Boolean, buildings: Boolean, route: Boolean) =
    MapGraphicsMode.entries.filter {
        demo || when (it) {
            MapGraphicsMode.Terrain -> field
            MapGraphicsMode.City -> buildings
            MapGraphicsMode.Flight -> route
            else -> true
        }
    }

@Composable
internal fun LabControls(options: LabOptions, bundled: Boolean, modes: List<MapGraphicsMode>, update: (LabOptions) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        LabToggle(Res.string.lab_composition, options.composition) {
            update(options.copy(composition = !options.composition, graphics = MapGraphicsMode.Off, tiltEnabled = false))
        }
        if (bundled) LabToggle(Res.string.lab_vectors, options.vectors) {
            update(options.copy(vectors = !options.vectors))
        }
        LabPicker(options.preset, MirLabPreset.entries, { stringResource(labels.getValue(it)) }) {
            update(options.choose(it))
        }
        if (options.preset == MirLabPreset.RASTER_ONLY) {
            LabPicker(options.graphics, modes, { mode ->
                stringResource(when (mode) {
                    MapGraphicsMode.Off -> Res.string.lab_graphics_off
                    MapGraphicsMode.Glow -> Res.string.lab_graphics_glow
                    MapGraphicsMode.Heatmap -> Res.string.lab_graphics_heatmap
                    MapGraphicsMode.Divider -> Res.string.lab_graphics_divider
                    MapGraphicsMode.Lens -> Res.string.lab_graphics_lens
                    MapGraphicsMode.Perspective -> Res.string.lab_graphics_perspective
                    MapGraphicsMode.Terrain -> Res.string.lab_graphics_terrain
                    MapGraphicsMode.City -> Res.string.lab_graphics_city
                    MapGraphicsMode.Flight -> Res.string.lab_graphics_flight
                    MapGraphicsMode.Relief -> Res.string.lab_graphics_relief
                })
            }) { update(options.copy(graphics = it, composition = false, tiltEnabled = false)) }
        }
        if (bes.max.bmaps.core.mapengine.render.supportsMapTilt && options.preset == MirLabPreset.RASTER_ONLY &&
            (options.graphics == MapGraphicsMode.Off || options.graphics.tilted)) {
            LabToggle(Res.string.lab_tilt, options.tiltEnabled) {
                update(options.toggleTilt())
            }
        }
        if (options.graphics.tilted) {
            Text("${options.pitch}°")
            Slider(options.pitch.toFloat(), { update(options.copy(pitch = it.toInt())) },
                Modifier.width(144.dp), valueRange = 0f..55f)
            if (!bundled && MapGraphicsMode.Terrain in modes && options.graphics != MapGraphicsMode.Perspective) {
                Text(stringResource(Res.string.lab_sun) + " ${options.azimuth}°")
                Slider(options.azimuth.toFloat(), { update(options.copy(azimuth = it.toInt())) },
                    Modifier.width(144.dp), valueRange = 0f..360f)
            }
        }
        if (options.preset == MirLabPreset.TRACK) {
            LabToggle(Res.string.lab_gradient, options.gradient) {
                update(options.copy(gradient = !options.gradient))
            }
            LabToggle(Res.string.lab_dashes, options.dashes) { update(options.copy(dashes = !options.dashes)) }
            LabToggle(Res.string.lab_adaptive, options.simplify) { update(options.copy(simplify = !options.simplify)) }
            LabPicker(options.trackSize, LabTrackSize.entries, {
                stringResource(Res.string.lab_track_vertices, it.vertices)
            }) { update(options.copy(trackSize = it)) }
            LabToggle(Res.string.lab_stress_markers, options.stressMarkers) {
                update(options.withStressMarkers(!options.stressMarkers))
            }
        }
        val showMarkers = options.preset != MirLabPreset.TRACK || options.stressMarkers
        if (showMarkers) {
            LabPicker(options.density, MirLabDensity.entries, {
                if (options.preset == MirLabPreset.TRACK) stringResource(Res.string.lab_track_markers, it.count - 1)
                else it.count.toString()
            }) { update(options.copy(density = it)) }
        }
        LabPicker(options.mode, MapMarkerMode.entries, { stringResource(labModeLabel(it)) }) {
            update(options.copy(mode = it))
        }
        LabPicker(options.lod, listOf(null) + ClusterLod.entries, { level ->
            stringResource(when (level) {
                null -> Res.string.lab_lod_auto
                ClusterLod.DOT -> Res.string.lab_lod_dot
                ClusterLod.ICON -> Res.string.lab_lod_icon
                ClusterLod.DETAIL -> Res.string.lab_lod_detail
            })
        }) { update(options.copy(lod = it)) }
        LabToggle(Res.string.lab_stats, options.stats) { update(options.copy(stats = !options.stats)) }
        LabToggle(Res.string.lab_motion, options.animated) { update(options.copy(animated = !options.animated)) }
        if (options.preset == MirLabPreset.HYBRID_SELECTION) {
            LabPicker(options.motion, MirLabMotionPreset.entries, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
                update(options.copy(motion = it, animated = true))
            }
        }
        if (showMarkers) LabToggle(Res.string.lab_clusters, options.cluster) { update(options.copy(cluster = !options.cluster)) }
        if (options.cluster) {
            LabPicker(options.expansion, ClusterExpansionMode.entries, { mode ->
                stringResource(when (mode) {
                    ClusterExpansionMode.AUTO -> Res.string.lab_group_auto
                    ClusterExpansionMode.ZOOM -> Res.string.lab_group_zoom
                    ClusterExpansionMode.SPIDER -> Res.string.lab_group_spider
                    ClusterExpansionMode.LIST -> Res.string.lab_group_list
                })
            }) { update(options.copy(expansion = it)) }
        }
    }
}

@Composable
private fun LabToggle(label: StringResource, active: Boolean, toggle: () -> Unit) {
    FilterChip(active, toggle, { Text(stringResource(label)) })
}

@Composable
private fun <T> LabPicker(value: T, entries: List<T>, label: @Composable (T) -> String, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AssistChip({ expanded = true }, { Text(label(value) + " ▾") })
        DropdownMenu(expanded, { expanded = false }) {
            entries.forEach { item -> LabChoice(label(item)) { expanded = false; choose(item) } }
        }
    }
}

@Composable
private fun LabChoice(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = onClick)
}
