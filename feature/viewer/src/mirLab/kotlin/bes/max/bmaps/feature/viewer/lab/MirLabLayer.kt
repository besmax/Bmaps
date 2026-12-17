/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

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

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

internal data class LabOptions(
    val preset: MirLabPreset = MirLabPreset.HYBRID_SELECTION,
    val density: MirLabDensity = MirLabDensity.N100,
    val mode: MapMarkerMode = MapMarkerMode.Hybrid,
    val motion: MirLabMotionPreset = MirLabMotionPreset.PULSE,
    val animated: Boolean = true,
    val cluster: Boolean = false,
)

@Composable
internal fun LabLayer(
    renderer: RasterMapRenderer, scene: MirLabScene, artwork: MirLabNativeArt?, options: LabOptions,
    time: MirLabPlayback, select: (Int) -> Unit,
) {
    val camera by renderer.camera.collectAsStateWithLifecycle()
    val window = camera?.visibleWindow
    val unit = LocalDensity.current.density
    val layer = remember(renderer) { MapMarkerLayer((80 * unit).roundToInt()) }
    val elapsed = if (options.animated && scene.preset !in listOf(MirLabPreset.DENSE_POINTS, MirLabPreset.RASTER_ONLY))
        time.elapsedMillis else 0L
    val objects = remember(scene, window, elapsed) {
        if (window == null) emptyList() else scene.query(window!!, elapsed).take(100)
    }
    val markers = remember(objects, time.selectedId, artwork, unit, options, elapsed) {
        objects.map { item ->
            val icon = when (item.kind) {
                MirLabKind.CARD -> "card"
                MirLabKind.PHOTO -> "photo"
                MirLabKind.TRACK_CURSOR -> "gps"
                MirLabKind.HYBRID -> "hybrid"
                else -> "pin"
            }
            val art = when (item.kind) {
                MirLabKind.PHOTO -> artwork?.photoMarker(item.id, unit * 52f)
                MirLabKind.HYBRID -> artwork?.animate(options.motion,
                    if (options.animated) (elapsed % 2400) / 2400f else 1f, 38f * unit)
                MirLabKind.TRACK_CURSOR -> artwork?.icon(MapMarkerIcon.ARROW, 32f * unit)
                else -> null
            }
            val native = options.mode != MapMarkerMode.Compose && item.kind != MirLabKind.CARD
            MapMarker(item.id.toString(), item.position, icon, Color(0xff00a890), "", MapMarkerAnchor.CENTER,
                gpu = native, artwork = art).withSelection(time)
        }
    }
    val previous = remember(layer) { mutableSetOf<String>() }
    SideEffect {
        val ids = markers.mapTo(mutableSetOf()) { it.id }
        layer.apply(markers, previous - ids)
        previous.clear()
        previous.addAll(ids)
    }
    val paths = remember(scene) {
        if (scene.preset == MirLabPreset.TRACK || scene.preset == MirLabPreset.EDITING)
            listOf(MapPath("route", scene.route, Color(0xffffb536), clickable = false)) else emptyList()
    }
    RasterMap(renderer, layer, Modifier.fillMaxSize(), paths = paths,
        onOverlayClick = { id, _ -> id.toIntOrNull()?.let(select) }) { marker ->
        MirLabArtwork(marker, marker.id.toIntOrNull() == time.selectedId, elapsed) {
            marker.id.toIntOrNull()?.let(select)
        }
    }
}
