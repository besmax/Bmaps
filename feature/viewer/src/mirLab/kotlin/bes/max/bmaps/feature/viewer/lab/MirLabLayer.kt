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
    val stats: Boolean = false,
)

@Composable
internal fun LabLayer(
    renderer: RasterMapRenderer, scene: MirLabScene, artwork: MirLabNativeArt?, options: LabOptions,
    time: MirLabPlayback, draft: MirLabEdit?, tiles: Int, select: (Int) -> Unit,
) {
    val camera by renderer.camera.collectAsStateWithLifecycle()
    val window = camera?.visibleWindow
    val unit = LocalDensity.current.density
    val layer = remember(renderer) { MapMarkerLayer((80 * unit).roundToInt()) }
    val elapsed = if (options.animated && scene.preset !in listOf(MirLabPreset.DENSE_POINTS, MirLabPreset.RASTER_ONLY))
        time.elapsedMillis else 0L
    val bulk = renderer.usesMir && options.mode != MapMarkerMode.Compose &&
        scene.preset == MirLabPreset.DENSE_POINTS && !options.cluster
    val size = camera?.layout ?: IntSize.Zero
    val visible = remember(scene, draft, if (bulk) null else window, size, options.cluster, bulk, elapsed) {
        when {
            draft != null -> MirLabVisible(draft.vertices.map {
                MirLabObject(it.id, it.position, MirLabKind.EDIT_HANDLE, 0.0, null, null)
            }, emptyMap(), draft.vertices.size, 0)
            bulk -> MirLabVisible(scene.query(MapWindow(0.0, 0.0, 1.0, 1.0), 0), emptyMap(), scene.objectCount, 0)
            window == null -> MirLabVisible(emptyList(), emptyMap(), 0, 0)
            else -> scene.visibleObjects(window, size, elapsed, options.cluster, 160)
        }
    }
    val markers = remember(visible, draft, time.selectedId, artwork, unit, options, elapsed) {
        visible.objects.map { item ->
            val count = visible.clusterCounts[item.id]
            val icon = if (count != null) "cluster" else when (item.kind) {
                MirLabKind.CARD -> "card"
                MirLabKind.PHOTO -> "photo"
                MirLabKind.TRACK_CURSOR -> "gps"
                MirLabKind.HYBRID -> "hybrid"
                else -> "pin"
            }
            val art = when (item.kind) {
                MirLabKind.EDIT_HANDLE -> artwork?.icon(if (draft?.selectedId == item.id) MapMarkerIcon.STAR else MapMarkerIcon.PIN, 36f * unit)
                MirLabKind.PHOTO -> artwork?.photoMarker(item.id, unit * 52f)
                MirLabKind.HYBRID -> artwork?.animate(options.motion,
                    if (options.animated) (elapsed % 2400) / 2400f else 1f, 38f * unit)
                MirLabKind.TRACK_CURSOR -> artwork?.icon(MapMarkerIcon.ARROW, 32f * unit)
                else -> null
            }
            val native = count == null && options.mode != MapMarkerMode.Compose && item.kind != MirLabKind.CARD
            MapMarker(item.id.toString(), item.position, icon, Color(0xff00a890), count?.toString().orEmpty(), MapMarkerAnchor.CENTER,
                gpu = native, artwork = art).withSelection(time)
        }
    }
    val previous = remember(layer) { mutableSetOf<String>() }
    LaunchedEffect(layer, markers) {
        val ids = markers.mapTo(mutableSetOf()) { it.id }
        layer.apply(markers, previous - ids)
        previous.clear()
        previous.addAll(ids)
    }
    val paths = remember(scene, draft) {
        if (scene.preset == MirLabPreset.TRACK || scene.preset == MirLabPreset.EDITING)
            listOf(MapPath("route", draft?.vertices?.map { it.position } ?: scene.route, Color(0xffffb536), clickable = false)) else emptyList()
    }
    var stats by remember { mutableStateOf(MapMarkerStats(0,0,0,0,0,false)) }
    RasterMap(renderer, layer, Modifier.fillMaxSize(), paths = paths,
        markerMode = if (options.mode == MapMarkerMode.Compose) MapMarkerMode.Compose else MapMarkerMode.Hybrid,
        onMarkerStats = { stats = it },
        onOverlayClick = { id, _ -> id.toIntOrNull()?.let(select) }) { marker ->
        MirLabArtwork(marker, marker.id.toIntOrNull() == time.selectedId, elapsed) {
            marker.id.toIntOrNull()?.let(select)
        }
    }
    if (options.stats) {
        MirLabDiagnostics(stats.copy(loaded = scene.objectCount, visible = if (bulk) stats.visible else visible.visibleCount),
            visible.omitted, tiles, Modifier.padding(top = 42.dp, start = 8.dp))
    }
}
