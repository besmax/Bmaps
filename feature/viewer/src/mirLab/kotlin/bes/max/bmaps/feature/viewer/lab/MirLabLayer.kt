/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.mir.ClusterLod
import bes.max.mir.ClusterExpansionMode
import bes.max.mir.ClusterLodPolicy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clipToBounds
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.TransformOrigin
import bmaps.feature.viewer.generated.resources.lab_cluster_error
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerIcon
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.overlay.MapMarkerStats
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapStroke
import bes.max.mir.graphics.ScreenStroke
import androidx.compose.runtime.collectAsState
import bmaps.feature.viewer.generated.resources.lab_adaptive
import bmaps.feature.viewer.generated.resources.lab_fallback
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.integration.MapView
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.lab_admission_badge_fallback
import bmaps.feature.viewer.generated.resources.lab_admission_candidates
import bmaps.feature.viewer.generated.resources.lab_admission_renderer_cap
import bmaps.feature.viewer.generated.resources.lab_admission_scene_cap
import bmaps.feature.viewer.generated.resources.lab_pane_mode
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal data class LabOptions(
    val preset: MirLabPreset = MirLabPreset.SHOWCASE,
    val density: MirLabDensity = MirLabDensity.N1K,
    val mode: MapMarkerMode = MapMarkerMode.Hybrid,
    val motion: MirLabMotionPreset = MirLabMotionPreset.PULSE,
    val animated: Boolean = true,
    val cluster: Boolean = false,
    val stats: Boolean = false,
    val vectors: Boolean = false,
    val composition: Boolean = false,
    val graphics: MapGraphicsMode = MapGraphicsMode.Off,
    val pitch: Int = 42,
    val azimuth: Int = 315,
    val tiltEnabled: Boolean = false,
    val immersive: Boolean = false,
    val gradient: Boolean = false,
    val dashes: Boolean = false,
    val simplify: Boolean = true,
    val stressMarkers: Boolean = false,
    val trackSize: LabTrackSize = LabTrackSize.ORIGINAL,
    val expansion: ClusterExpansionMode = ClusterExpansionMode.AUTO,
    val lod: ClusterLod? = null,
)

internal fun LabOptions.showVectors(bundled: Boolean) = bundled && vectors

internal fun LabOptions.withStressMarkers(enabled: Boolean) = copy(stressMarkers = enabled, cluster = false)

/** Without a preview track, build the full catalog for standalone scene queries. */
internal fun LabOptions.liveScene(track: LabTrack? = null) = MirLabScene(
    41, preset, density, track?.points ?: MirLabScene.DEFAULT_ROUTE, animatePositions = false,
    sourceGeometry = track?.geometry?.takeIf { preset == MirLabPreset.TRACK },
    cursorOnly = track != null && !stressMarkers,
)

internal fun LabOptions.useBulk() = mode != MapMarkerMode.Compose && !cluster &&
    (preset == MirLabPreset.DENSE_POINTS || preset == MirLabPreset.SHOWCASE)

internal fun LabOptions.effectiveMode(expandedId: Int?, hasComposeBadges: Boolean = false): MapMarkerMode =
    if (mode == MapMarkerMode.Native && (expandedId != null || hasComposeBadges)) MapMarkerMode.Hybrid else mode

private const val LAB_SCENE_MARKER_LIMIT = 160

internal enum class LabLayerAdmission(val markerLimit: Int? = null) {
    None, Renderer, Viewport(LAB_SCENE_MARKER_LIMIT),
}

internal fun labLayerAdmission(preset: MirLabPreset, bulk: Boolean, editing: Boolean): LabLayerAdmission = when {
    editing || preset == MirLabPreset.RASTER_ONLY -> LabLayerAdmission.None
    bulk -> LabLayerAdmission.Renderer
    else -> LabLayerAdmission.Viewport
}

internal fun labLayerQueryScene(scene: MirLabScene, admission: LabLayerAdmission): MirLabScene =
    if (admission.markerLimit == null || scene.objectCount <= MirLabDensity.N1K.count) scene
    // Both panes reuse the same deterministic ID prefix, including through a pause or camera move.
    else MirLabScene(scene.seed, scene.preset, MirLabDensity.N1K, scene.route, scene.animatePositions, sourceGeometry = scene.sourceGeometry)

@Composable
internal fun LabLayer(
    renderer: MapRenderer, scene: MirLabScene, stroke: ScreenStroke?, artwork: MirLabNativeArt?, options: LabOptions,
    time: MirLabPlayback, draft: MirLabEdit?, tiles: Int, select: (Int) -> Unit, expand: (LabGroup) -> Unit,
    gestures: Modifier, canvasPreview: Boolean, vectorTiles: List<bes.max.bmaps.core.mapengine.vector.MapVectorTile>,
) {
    val camera by renderer.camera.collectAsStateWithLifecycle()
    val unit = LocalDensity.current.density
    val layer = remember(renderer, unit) { MapMarkerLayer((80 * unit).roundToInt()) }
    val targets = remember(layer) { LabClusterTargets() }
    val currentSelect by rememberUpdatedState(select)
    val currentExpand by rememberUpdatedState(expand)
    val publisher = remember(layer) { LabLayerMarkerPublisher { upserts, removals -> layer.apply(upserts, removals) } }
    val style = remember(artwork, unit) { LabLayerMarkerStyle(artwork, unit) }
    val elapsed = labLayerElapsed(scene.preset, time)
    val vertices = draft?.vertices
    val bulk = options.useBulk() && vertices == null
    val positionTime = if (scene.preset == MirLabPreset.TRACK) elapsed else 0L
    val textureTime = if (scene.preset == MirLabPreset.HYBRID_SELECTION) elapsed else 0L
    val admission = labLayerAdmission(scene.preset, bulk, editing = vertices != null)
    val cursorOnly = !options.stressMarkers && scene.preset == MirLabPreset.TRACK && vertices == null
    val cluster = !cursorOnly && options.cluster && admission == LabLayerAdmission.Viewport
    val queryScene = remember(scene, admission, cluster) {
        if (cluster) scene else labLayerQueryScene(scene, admission)
    }
    val markerLimit = admission.markerLimit
    val window = if (markerLimit != null) camera?.visibleWindow else null
    val size = if (window == null) IntSize.Zero else camera?.layout ?: IntSize.Zero
    val retained = remember(queryScene, cluster, admission, size) { mutableSetOf<Int>() }
    var clusterFailed by remember(scene, cluster) { mutableStateOf(false) }
    val stationary = if (cluster) {
        val track = scene.preset == MirLabPreset.TRACK
        clusteredObjects(scene, window, size, time.selectedId, (56 * unit).roundToInt(),
            LAB_SCENE_MARKER_LIMIT - if (track) 1 else 0) { clusterFailed = true }
    } else remember(queryScene, vertices, window, size, bulk, positionTime, cursorOnly) {
        when {
            cursorOnly -> scene.cursorFrame(positionTime, window)
            vertices != null -> MirLabVisible(vertices.map {
                MirLabObject(it.id, it.position, MirLabKind.EDIT_HANDLE, 0.0, null, null)
            }, emptyMap(), vertices.size, 0)
            bulk -> MirLabVisible(queryScene.query(MapWindow(0.0, 0.0, 1.0, 1.0), 0), emptyMap(), queryScene.objectCount, 0)
            window != null && markerLimit != null -> queryScene.visibleObjects(
                window, size, positionTime, false, markerLimit, retained,
            )
            else -> MirLabVisible(emptyList(), emptyMap(), 0, 0)
        }
    }
    val visible = remember(stationary, positionTime, window) {
        val cursor = if (cluster && scene.preset == MirLabPreset.TRACK) scene.objectById(0, positionTime) else null
        if (cursor != null && window != null && cursor.position.x in window.left..window.right &&
            cursor.position.y in window.top..window.bottom) stationary.withCursor(cursor) else stationary
    }
    val mode = if (bulk && scene.preset == MirLabPreset.DENSE_POINTS) MapMarkerMode.Native else options.mode
    val motion = if (scene.preset == MirLabPreset.HYBRID_SELECTION) options.motion else MirLabMotionPreset.PULSE
    val editSelection = draft?.selectedId
    val policy = remember { ClusterLodPolicy(1.0, 3.0, .12) }
    var previous by remember(scene, options.lod) { mutableStateOf<ClusterLod?>(null) }
    val detail = policy.resolve(kotlin.math.log2(camera?.viewport?.scale ?: 1.0), previous, override = options.lod)
    SideEffect { previous = detail }
    val markers = remember(visible, style, mode, motion, textureTime, editSelection, detail, options.lod) {
        visible.objects.map { item ->
            style.marker(item, visible.clusterCounts[item.id], mode, motion, textureTime, editSelection,
                showcase = scene.preset == MirLabPreset.SHOWCASE, overrideIcon = item.detailIcon(detail, options.lod == null))
        }
    }
    val level = LabDetail(detail, options.lod == null)
    val motionFrame = remember(stationary, level, bulk) {
        if (bulk) stationary.bulkMotionFrame(camera?.visibleWindow) else stationary
    }
    val transition = remember(layer, scene, cluster, bulk) { LabMarkerMotion() }
    var running by remember(transition) { mutableStateOf(false) }
    var millis by remember(transition) { mutableLongStateOf(0L) }
    val tick = millis
    val reduced = !options.animated || time.paused || draft != null
    LaunchedEffect(transition, running, reduced) {
        if (!running || reduced) return@LaunchedEffect
        val origin = millis
        val start = withFrameNanos { it }
        while (running) millis = origin + (withFrameNanos { it } - start) / 1_000_000L
    }
    val expandedId = time.expandedId.takeIf { draft == null }
    val hasComposeBadges = visible.clusterCounts.isNotEmpty()
    val nextPresentation = LabLayerPresentation(options.effectiveMode(expandedId, hasComposeBadges),
        if (draft == null) expandedId ?: time.selectedId else editSelection)
    var presentation by remember(layer) { mutableStateOf(nextPresentation) }
    // Commit the promotion and its renderer mode together so a native marker has one owner.
    SideEffect {
        if (markerLimit != null && !cluster) {
            retained.clear()
            visible.objects.mapTo(retained) { it.id }
        }
        transition.retarget(motionFrame, level, tick, reduced, bulk)
        val poses = transition.sample(tick)
        running = transition.isRunning
        publisher.publish(markers, expandedId, poses)
        targets.publish(visible)
        presentation = nextPresentation.copy(poses = poses)
    }
    val measured = remember(scene, stroke, options.simplify) {
        stroke?.let { MapStroke(it, scene.route, options.simplify) }
    }
    val offset = options.dashOffset(elapsed)
    val paths = remember(scene, vertices, measured, offset) {
        if (scene.preset == MirLabPreset.TRACK || scene.preset == MirLabPreset.EDITING)
            listOf(MapPath("route", vertices?.map { it.position } ?: scene.route, Color(0xffffb536),
                clickable = false, stroke = measured, dashOffsetPx = offset)) else emptyList()
    }
    var stats by remember(layer) { mutableStateOf(MapMarkerStats(0, 0, 0, 0, 0, false)) }
    val activate: (Int) -> Unit = remember(targets) {
        { id ->
            if (publisher.contains(id)) {
                val group = targets.group(id)
                if (group == null) currentSelect(id) else currentExpand(group)
            }
        }
    }
    MapView(renderer, layer, Modifier.fillMaxSize().then(gestures), paths = paths,
        canvasPreview = canvasPreview, vectorTiles = vectorTiles, markerMode = presentation.mode,
        onMarkerStats = { stats = it },
        onOverlayClick = { id, _ -> id.toIntOrNull()?.let(activate) }) { marker ->
        val id = marker.id.toIntOrNull()
        val selected = id != null && id == presentation.activeId
        if (!selected || draft != null) {
            LabPosedArtwork(presentation.poses[id]) {
                MirLabArtwork(marker, selected, elapsed) { id?.let(activate) }
            }
        }
    }
    if (draft == null) {
        val callout = labCalloutMarker(scene, time, elapsed)
        val snapshot = camera
        if (callout != null && snapshot != null) {
            LabSelectionOverlay(callout, snapshot) { select(callout.id.toInt()) }
        }
    }
    if (options.immersive) return
    val reportBadgeFallback = options.mode == MapMarkerMode.Native && hasComposeBadges
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(color = Color(0xDB11272C), shape = MaterialTheme.shapes.medium) {
            Text(stringResource(Res.string.lab_pane_mode, stringResource(labModeLabel(presentation.mode))) +
                if (canvasPreview) " · Canvas" else " · GPU",
                Modifier.padding(10.dp, 5.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        if (measured != null && stroke != null) {
            val info by measured.diagnostics.collectAsState()
            if (info.fallback || info.reduced || options.stats) {
                val label = when {
                    info.fallback -> stringResource(Res.string.lab_fallback)
                    info.reduced -> stringResource(Res.string.lab_adaptive)
                    else -> ""
                }
                Surface(color = Color(0xDB11272C), shape = MaterialTheme.shapes.medium) {
                    Text("${stroke.path.geometry.vertexCount} → ${info.edges} · ${info.micros} μs $label",
                        Modifier.padding(8.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (clusterFailed) Text(stringResource(Res.string.lab_cluster_error), color = MaterialTheme.colorScheme.error)
        if (!cursorOnly && (admission != LabLayerAdmission.None || reportBadgeFallback)) {
            LabLayerAdmissionLabel(admission, stats, visible.omitted, queryScene.objectCount, scene.objectCount, reportBadgeFallback)
        }
        if (options.stats) {
            MirLabDiagnostics(labLayerDiagnosticStats(stats, if (cursorOnly) 1 else queryScene.objectCount, visible.visibleCount, bulk, vertices?.size),
                visible.omitted, tiles, renderer = renderer)
        }
    }
}

@Composable
private fun LabLayerAdmissionLabel(
    admission: LabLayerAdmission,
    stats: MapMarkerStats,
    omitted: Int,
    candidates: Int,
    requested: Int,
    badgeFallback: Boolean,
) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            val style = MaterialTheme.typography.labelSmall
            when (admission) {
                LabLayerAdmission.Renderer -> Text(stringResource(Res.string.lab_admission_renderer_cap,
                    stats.nativeDrawn + stats.composeMarkers, stats.visible), style = style)
                LabLayerAdmission.Viewport -> Text(stringResource(Res.string.lab_admission_scene_cap,
                    LAB_SCENE_MARKER_LIMIT, omitted), style = style)
                LabLayerAdmission.None -> Unit
            }
            if (candidates < requested) Text(stringResource(Res.string.lab_admission_candidates, candidates, requested), style = style)
            if (badgeFallback) Text(stringResource(Res.string.lab_admission_badge_fallback), style = style)
        }
    }
}

private data class LabLayerPresentation(
    val mode: MapMarkerMode, val activeId: Int?, val poses: Map<Int, LabMarkerPose> = emptyMap(),
)

// Match the measured hit rectangle to the displayed artwork without restarting its own animation.
@Composable
private fun LabPosedArtwork(pose: LabMarkerPose?, content: @Composable () -> Unit) {
    Layout(content) { children, constraints ->
        val child = children.single().measure(constraints)
        val scale = pose?.scale ?: 1f
        layout((child.width * scale).roundToInt(), (child.height * scale).roundToInt()) {
            if (pose == null) child.place(0, 0) else child.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                alpha = pose.opacity
            }
        }
    }
}

internal fun labLayerElapsed(preset: MirLabPreset, time: MirLabPlayback): Long = when (preset) {
    MirLabPreset.RASTER_ONLY, MirLabPreset.DENSE_POINTS, MirLabPreset.EDITING -> 0L
    // The host supplies the same frozen animation timestamp to both panes while paused.
    else -> time.elapsedMillis
}

internal fun labLayerDiagnosticStats(
    stats: MapMarkerStats, sceneCount: Int, sceneVisible: Int, bulk: Boolean, draftCount: Int?,
): MapMarkerStats = stats.copy(
    loaded = draftCount ?: sceneCount,
    visible = if (bulk || draftCount != null) stats.visible else sceneVisible,
)

internal class LabLayerMarkerStyle(private val artwork: MirLabNativeArt?, private val unit: Float) {
    private val pin = artwork?.icon(MapMarkerIcon.PIN, 34f * unit)
    private val star = artwork?.icon(MapMarkerIcon.STAR, 36f * unit)
    private val flag = artwork?.icon(MapMarkerIcon.FLAG, 36f * unit)
    private val arrow = artwork?.icon(MapMarkerIcon.ARROW, 32f * unit)

    fun marker(
        item: MirLabObject,
        count: Int?,
        mode: MapMarkerMode,
        motion: MirLabMotionPreset = MirLabMotionPreset.PULSE,
        elapsed: Long = 0L,
        editSelection: Int? = null,
        showcase: Boolean = false,
        overrideIcon: String? = null,
    ): MapMarker {
        val icon = if (count != null) "cluster" else overrideIcon ?: when (item.kind) {
            MirLabKind.CARD -> "card"
            MirLabKind.PHOTO -> "photo"
            MirLabKind.TRACK_CURSOR -> "gps"
            MirLabKind.HYBRID -> "hybrid"
            else -> "pin"
        }
        val native = count == null && (mode == MapMarkerMode.Native ||
            (mode == MapMarkerMode.Hybrid && item.kind != MirLabKind.CARD))
        val editStar = item.kind == MirLabKind.EDIT_HANDLE && item.id == editSelection && star != null && native
        val art = if (!native || icon == "dot") null else if (overrideIcon == "pin") pin else when (item.kind) {
            MirLabKind.EDIT_HANDLE -> if (editStar) star else pin
            MirLabKind.PHOTO -> artwork?.photoMarker(item.photoIndex ?: item.id, 52f * unit)
            MirLabKind.HYBRID -> artwork?.animate(motion, mirLabArtworkPhase(elapsed), 38f * unit)
            MirLabKind.TRACK_CURSOR -> arrow
            MirLabKind.CARD -> flag
            else -> pin
        }
        val anchor = if (icon == "dot" || icon == "cluster" || icon == "photo" || icon == "gps" || editStar) MapMarkerAnchor.CENTER
            else MapMarkerAnchor.BOTTOM_CENTER
        return MapMarker(item.id.toString(), item.position, icon, Color(0xff00a890), count?.toString().orEmpty(), anchor,
            zIndex = when {
                item.kind == MirLabKind.TRACK_CURSOR -> 10f
                showcase && item.kind != MirLabKind.POINT -> 5f
                else -> 0f
            }, gpu = native, artwork = art)
    }
}

// A retained marker click can outlive several zoom levels with the same anchor ID.
internal class LabClusterTargets {
    private var frame: MirLabVisible? = null

    fun publish(visible: MirLabVisible) {
        frame = visible.takeIf { it.clusterCounts.isNotEmpty() }
    }

    fun group(id: Int) = frame?.group(id)
}

internal class LabLayerMarkerPublisher(private val apply: (List<MapMarker>, Set<String>) -> Unit) {
    private var base: List<MapMarker>? = null
    private var byId = emptyMap<String, MapMarker>()
    private var expandedId: Int? = null
    private var previousPoses = emptyMap<Int, LabMarkerPose>()

    fun contains(id: Int) = id.toString() in byId

    fun publish(markers: List<MapMarker>, expandedId: Int?, poses: Map<Int, LabMarkerPose> = emptyMap()) {
        if (base === markers && this.expandedId == expandedId && previousPoses === poses) return
        val selected = expandedId?.toString()
        fun display(marker: MapMarker): MapMarker {
            if (marker.id == selected) return marker.copy(gpu = false, icon = "hybrid", artwork = null, zIndex = 100f)
            if (poses.isEmpty()) return marker
            val pose = poses[marker.id.toIntOrNull()] ?: return marker
            val art = marker.artwork
            return marker.copy(
                position = pose.position,
                color = if (marker.gpu) marker.color.copy(alpha = marker.color.alpha * pose.opacity) else marker.color,
                artwork = art?.copy(pose = art.pose.copy(scale = art.pose.scale * pose.scale)),
            )
        }
        if (base !== markers) {
            val next = markers.associateBy(MapMarker::id)
            val upserts = if (selected == null && poses.isEmpty()) markers else markers.map(::display)
            apply(upserts, byId.keys - next.keys)
            base = markers
            byId = next
        } else {
            val ids = buildSet {
                previousPoses.keys.mapTo(this) { it.toString() }
                poses.keys.mapTo(this) { it.toString() }
                this@LabLayerMarkerPublisher.expandedId?.let { add(it.toString()) }
                selected?.let { add(it) }
            }
            val changed = ids.mapNotNull { byId[it]?.let(::display) }
            if (changed.isNotEmpty()) apply(changed, emptySet())
        }
        previousPoses = poses
        this.expandedId = expandedId
    }
}

internal fun labCalloutMarker(scene: MirLabScene, playback: MirLabPlayback, elapsed: Long): MapMarker? {
    val id = playback.expandedId ?: return null
    val item = scene.objectById(id, elapsed) ?: return null
    return LabLayerMarkerStyle(null, 1f).marker(item, null, MapMarkerMode.Compose).withSelection(playback)
}

@Composable
private fun LabSelectionOverlay(marker: MapMarker, camera: MapCameraSnapshot, close: () -> Unit) {
    Layout(content = { LabCallout(marker, close) }, modifier = Modifier.fillMaxSize().clipToBounds()) { items, constraints ->
        val card = items.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val window = camera.visibleWindow
            val x = (marker.position.x - window.left) / (window.right - window.left)
            val y = (marker.position.y - window.top) / (window.bottom - window.top)
            if (x in 0.0..1.0 && y in 0.0..1.0) {
                val left = (x * constraints.maxWidth).roundToInt() - card.width / 2
                val top = (y * constraints.maxHeight).roundToInt() - card.height
                card.place(left.coerceIn(0, constraints.maxWidth - card.width), top.coerceAtLeast(0))
            }
        }
    }
}
