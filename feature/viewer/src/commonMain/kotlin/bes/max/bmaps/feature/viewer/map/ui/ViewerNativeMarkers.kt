/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapPath
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit
import bes.max.bmaps.feature.viewer.annotations.presentation.clusterOverlayId
import bes.max.bmaps.feature.viewer.annotations.ui.AnnotationClusterBadge
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.sqrt

internal sealed interface ViewerMarkerStyle {
    data class Place(val tint: Color) : ViewerMarkerStyle
    data class Cluster(val count: Int) : ViewerMarkerStyle
    data class Photo(val image: MapMarkerImage, val selected: Boolean) : ViewerMarkerStyle
}

internal fun AnnotationEditorState.openClusterId(): String? =
    clusterMembers.takeIf { it.isNotEmpty() }?.let { members -> clusterOverlayId(members.map { it.id }) }

internal fun viewerMarkerStyle(
    marker: MapMarker, target: AnnotationHit?, state: AnnotationEditorState, openCluster: String? = state.openClusterId(),
    photos: Map<String, ViewerPhotoPreview> = emptyMap(),
): ViewerMarkerStyle? {
    if (marker.anchor != MapMarkerAnchor.CENTER) return null
    return when (target) {
        is AnnotationHit.Cluster -> if (marker.id == openCluster) null else ViewerMarkerStyle.Cluster(target.ids.size)
        is AnnotationHit.Object -> {
            val ui = state.objectUi(target.id)
            if (state.draft?.id == target.id || ui?.moving == true || ui?.deleteConfirmation == true) return null
            photos[target.id]?.let { return ViewerMarkerStyle.Photo(it.image, ui?.calloutOpen == true) }
            val definition = MarkerIcons.entries.firstOrNull { it.id == marker.icon } ?: MarkerIcons.entries.first()
            if (ui?.calloutOpen == true || definition.id != "place") null
            else ViewerMarkerStyle.Place(marker.color.copy(alpha = 1f))
        }
        else -> null
    }
}

internal fun viewerNativeMarker(marker: MapMarker, style: ViewerMarkerStyle?, art: MapMarkerArtwork?): MapMarker {
    if (style == null || art == null) return marker
    return marker.copy(gpu = true, artwork = art, color = if (style is ViewerMarkerStyle.Place) marker.color else Color.White)
}

internal fun viewerArtworkRequests(markers: List<MapMarker>, styles: List<ViewerMarkerStyle?>): List<ViewerMarkerStyle> {
    // A live node also owns the stack above it, regardless of the catalog iteration order.
    val requests = linkedSetOf<ViewerMarkerStyle>()
    for (index in markers.indices.sortedBy { markers[it].zIndex }) {
        requests.add(styles[index] ?: break)
    }
    return requests.toList()
}

internal fun viewerMarkerOwners(
    markers: List<MapMarker>, styles: List<ViewerMarkerStyle?>, prepared: Map<ViewerMarkerStyle, MapMarkerArtwork>,
): List<MapMarker> {
    // All live nodes draw above the native surface. Keep their original stacking order across the boundary.
    val firstLive = markers.indices.asSequence().filter { styles[it]?.let(prepared::get) == null }
        .minByOrNull { markers[it].zIndex }
    return markers.mapIndexed { i, marker ->
        if (firstLive != null && (marker.zIndex > markers[firstLive].zIndex ||
                marker.zIndex == markers[firstLive].zIndex && i >= firstLive)) marker
        else viewerNativeMarker(marker, styles[i], styles[i]?.let(prepared::get))
    }
}

internal fun viewerPlaceArtwork(image: MapMarkerImage, side: Float, viewport: Float, tipY: Float) =
    MapMarkerArtwork(image, side, MapMarkerPose(offsetY = (viewport * .5f - tipY) * side / viewport))

internal data class ViewerArtworkBudget(var slots: Int, private var bytes: Long) {
    fun acceptPlace(pixels: Int, remaining: Int): Int? {
        val count = minOf(slots, remaining)
        if (count <= 0 || bytes <= 0) return null
        // Share the remaining texture budget without reducing the 36 dp pin on screen.
        val side = minOf(pixels, 512, sqrt(bytes / (4.0 * count)).toInt())
        if (side < minOf(36, pixels) || !accept(side, side)) return null
        return side
    }

    fun accept(width: Int, height: Int): Boolean {
        if (width !in 1..512 || height !in 1..512 || slots <= 0) return false
        val cost = width * height * 4L
        if (cost > bytes) return false
        slots--
        bytes -= cost
        return true
    }
}

internal fun viewerArtworkBudget(paths: List<MapPath>, others: List<MapMarker>): ViewerArtworkBudget {
    val strokes = paths.mapTo(mutableSetOf()) { it.color.toArgb() and 0xffffff }
    val images = others.asSequence().filter { it.gpu }.mapNotNull { it.artwork?.image }.toSet()
    val pins = others.asSequence().filter { it.gpu && it.artwork == null }.map { it.color.toArgb() and 0xffffff }.toSet()
    // A full raster plan and the theme background can leave only 15 of the 64 slots for overlays.
    return ViewerArtworkBudget(15 - strokes.size - pins.size - images.size,
        2L * 1024 * 1024 - 4 - strokes.size * 4L - pins.size * 1024L - images.sumOf { it.width * it.height * 4L })
}

internal fun useViewerNativeMarkers(assistiveNavigation: Boolean) = !assistiveNavigation

@Composable
internal expect fun viewerAssistiveNavigation(): Boolean

@Composable
internal fun viewerNativeMarkers(
    enabled: Boolean, markers: List<MapMarker>, targets: Map<String, AnnotationHit>, editor: AnnotationEditorState,
    paths: List<MapPath>, otherMarkers: List<MapMarker>, openCluster: String?,
    photos: Map<String, ViewerPhotoPreview>,
): List<MapMarker> {
    if (!enabled || markers.isEmpty()) return markers
    val lowestLiveExternal = remember(otherMarkers) {
        otherMarkers.asSequence().filterNot { it.gpu }.minOfOrNull { it.zIndex } ?: Float.POSITIVE_INFINITY
    }
    val styles = remember(markers, targets, editor.layers, editor.draft?.id, openCluster, photos, lowestLiveExternal) {
        markers.map {
            if (it.zIndex > lowestLiveExternal) null else viewerMarkerStyle(it, targets[it.id], editor, openCluster, photos)
        }
    }
    val requests = remember(markers, styles) { viewerArtworkRequests(markers, styles) }
    val owners = if (requests.isEmpty()) markers else prepareNativeMarkers(markers, styles, requests, paths, otherMarkers)
    return viewerHybridMarkers(owners, targets)
}

@Composable
private fun prepareNativeMarkers(
    markers: List<MapMarker>, styles: List<ViewerMarkerStyle?>, requests: List<ViewerMarkerStyle>,
    paths: List<MapPath>, otherMarkers: List<MapMarker>,
): List<MapMarker> {
    val capacity = remember(paths, otherMarkers) { viewerArtworkBudget(paths, otherMarkers) }
    val budget = capacity.copy()
    val density = LocalDensity.current
    val prepared = mutableMapOf<ViewerMarkerStyle, MapMarkerArtwork>()
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    for ((index, style) in requests.withIndex()) {
        if (budget.slots <= 0) break
        val artwork = key(style, density) {
            when (style) {
                is ViewerMarkerStyle.Place -> {
                    val side = with(density) { 48.dp.roundToPx() } * .75f
                    val pixels = budget.acceptPlace(ceil(side).toInt(), requests.size - index)
                    if (pixels != null) key(pixels) { rememberPlace(style.tint, side, pixels) } else null
                }
                is ViewerMarkerStyle.Photo -> {
                    val side = with(density) { (if (style.selected) 68.dp else 52.dp).toPx() }
                    if (budget.accept(style.image.width, style.image.height)) MapMarkerArtwork(style.image, side) else null
                }
                is ViewerMarkerStyle.Cluster -> {
                    val measured = measurer.measure(style.count.toString(), labelStyle)
                    val side = with(density) {
                        maxOf(48.dp, maxOf(measured.size.width, measured.size.height).toDp() + 24.dp).roundToPx() +
                            2 * 6.dp.roundToPx()
                    }
                    if (budget.accept(side, side)) {
                        key(MaterialTheme.colorScheme, labelStyle, LocalTextStyle.current, LocalLayoutDirection.current,
                            Locale.current, measurer, side) { rememberBadge(style.count, side) }
                    } else null
                }
            }
        }
        if (artwork != null) prepared[style] = artwork
    }
    return remember(markers, styles, prepared) {
        viewerMarkerOwners(markers, styles, prepared)
    }
}

@Composable
private fun rememberPlace(tint: Color, side: Float, pixels: Int): MapMarkerArtwork? {
    val art by produceState<MapMarkerArtwork?>(null, tint, pixels, side) {
        value = withContext(Dispatchers.Default) {
            try {
                val asset = MarkerIcons.asset("place")
                val viewport = asset.vector.viewportHeight
                val path = asset.paths.single().toPath().apply { fillType = PathFillType.EvenOdd }
                val bitmap = ImageBitmap(pixels, pixels)
                val canvas = Canvas(bitmap)
                canvas.scale(pixels / viewport, pixels / viewport)
                canvas.drawPath(path, Paint().apply { color = tint })
                bitmap.markerImage()?.let { viewerPlaceArtwork(it, side, viewport, path.getBounds().bottom) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
        }
    }
    return art
}

@Composable
private fun rememberBadge(count: Int, side: Int): MapMarkerArtwork? {
    var artwork by remember { mutableStateOf<MapMarkerArtwork?>(null) }
    var finished by remember { mutableStateOf(false) }
    if (finished) return artwork
    val layer = rememberGraphicsLayer()
    var recorded by remember { mutableStateOf(false) }
    Box(Modifier.clearAndSetSemantics {}.layout { measurable, constraints ->
        val badge = measurable.measure(Constraints.fixed(side, side))
        layout(constraints.minWidth, constraints.minHeight) { badge.place(0, 0) }
    }.drawWithContent {
        layer.record(size = androidx.compose.ui.unit.IntSize(side, side)) { this@drawWithContent.drawContent() }
        recorded = true
    }.padding(6.dp)) {
        AnnotationClusterBadge(count) {}
    }
    LaunchedEffect(recorded) {
        if (recorded) {
            try {
                val bitmap = layer.toImageBitmap()
                artwork = withContext(Dispatchers.Default) { bitmap.markerImage()?.let { MapMarkerArtwork(it, side.toFloat()) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A host without layer readback keeps its live badge.
            }
            finished = true
        }
    }
    return artwork
}

private fun ImageBitmap.markerImage(): MapMarkerImage? {
    val pixels = IntArray(width * height)
    readPixels(pixels)
    if (pixels.none { it ushr 24 != 0 }) return null
    return MapMarkerImage.rgba(width, height, viewerMarkerRgba(pixels))
}

internal fun viewerMarkerRgba(argb: IntArray): ByteArray {
    val rgba = ByteArray(argb.size * 4)
    argb.forEachIndexed { index, color ->
        val alpha = color ushr 24
        val base = index * 4
        for (channel in 0..2) {
            val value = color ushr (16 - 8 * channel) and 255
            rgba[base + channel] = ((value * alpha + 127) / 255).toByte()
        }
        rgba[base + 3] = alpha.toByte()
    }
    return rgba
}
