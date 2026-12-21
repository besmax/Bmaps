/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import bes.max.mir.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

/**
 * Draws [frame] centered and uniformly fitted to the available space. The custom content and
 * picking use the same projected geometry as the bitmap renderer.
 *
 * @param modifier Modifier applied to the viewport container.
 * @param onPick Optional tap callback receiving the topmost item ID, or null on empty space.
 * Picking uses the frame’s image masks even when a custom composable draws a marker.
 * @param background Content laid out behind all drawables with the frame’s viewport bounds.
 * @param isCustomMarker Selects which markers use [markerContent] when it is supplied. Defaults to all markers.
 * @param markerContent Optional replacement for a marker bitmap at its original depth. The
 * parent applies the marker’s size, rotation and opacity.
 */
@Composable
fun MirSceneCanvas(
    frame: SceneFrame,
    modifier: Modifier = Modifier,
    onPick: ((String?) -> Unit)? = null,
    background: @Composable () -> Unit = {},
    isCustomMarker: (MarkerItem) -> Boolean = { true },
    markerContent: (@Composable (MarkerItem) -> Unit)? = null,
) {
    val slots = MarkerSlots(isCustomMarker = isCustomMarker, markerContent = markerContent)
    SceneCanvas(frame, modifier, onPick, sceneRuns(frame.items, null) { slots }, background)
}

@Composable
internal fun SceneCanvas(
    frame: SceneFrame,
    modifier: Modifier,
    onPick: ((String?) -> Unit)?,
    runs: List<SceneRun>,
    background: @Composable () -> Unit = {},
) {
    val currentFrame by rememberUpdatedState(frame)
    val currentPick by rememberUpdatedState(onPick)
    val taps = if (onPick == null) Modifier else Modifier.pointerInput(Unit) {
        detectTapGestures { pixel ->
            currentPick?.invoke(currentFrame.pick(ScenePoint(pixel.x.toDouble(), pixel.y.toDouble())))
        }
    }
    val items = frame.items
    val groups = frame.groups.filter { it.first < it.end }
    require(groups.isEmpty() || runs.all { it is CanvasRun }) {
        "Isolated scenes require a single canvas without custom markers or callouts"
    }
    val masks = groups.mapNotNull { it.composition.mask }.distinct().associateWith { mask ->
        key(mask) { remember(mask) { mask.coverage.toSceneBitmap() } }
    }
    val images = rememberSceneBitmaps(items, runs)
    Box(modifier.clipToBounds().fitScene(frame.viewport).clipToBounds().then(taps)) {
        Box(Modifier.matchParentSize(), propagateMinConstraints = true) { background() }
        KeyedRuns(runs) { run ->
            when (run) {
                is CanvasRun -> Canvas(Modifier.matchParentSize()) {
                    val stack = ArrayDeque<OverlayGroup>()
                    val canvas = drawContext.canvas
                    val bounds = Rect(Offset.Zero, size)
                    var next = 0
                    for (i in run.start until run.end) {
                        while (next < groups.size && groups[next].first == i) {
                            val group = groups[next++]
                            stack.addLast(group)
                            canvas.saveLayer(bounds, Paint().apply {
                                alpha = group.composition.opacity.toFloat()
                                blendMode = when (group.composition.blend) {
                                    LayerBlend.Normal -> BlendMode.SrcOver
                                    LayerBlend.Multiply -> BlendMode.Multiply
                                    LayerBlend.Screen -> BlendMode.Screen
                                }
                            })
                        }
                        val item = items[i]
                        if (item.opacity > 0.0) when (item) {
                            is ImageItem -> drawSceneImage(item, images)
                            is PathItem -> drawScenePath(item)
                            is MarkerItem -> drawSceneMarker(item, images)
                        }
                        while (stack.lastOrNull()?.end == i + 1) {
                            stack.removeLast().composition.mask?.let { mask ->
                                canvas.saveLayer(bounds, Paint().apply { blendMode = BlendMode.DstIn })
                                val (left, top) = mask.bounds
                                drawImage(masks.getValue(mask), Offset(left.toFloat(), top.toFloat()))
                                canvas.restore()
                            }
                            canvas.restore()
                        }
                    }
                }
                is CustomMarker -> Box(Modifier.matchParentSize().placeMarker(run.item), propagateMinConstraints = true) {
                    run.content(run.item)
                }
                is MarkerCallout -> Box(Modifier.matchParentSize().placeCallout(run.item)) {
                    run.content(run.item)
                }
            }
        }
    }
}

@Composable
internal inline fun KeyedRuns(runs: List<SceneRun>, content: @Composable (SceneRun) -> Unit) {
    for (run in runs) {
        val marker = (run as? MarkerRun)?.item
        key(marker?.layerId, marker?.id ?: run, run is MarkerCallout) {
            content(run)
        }
    }
}

internal sealed interface SceneRun
internal data class CanvasRun(val start: Int, val end: Int) : SceneRun
internal sealed interface MarkerRun : SceneRun {
    val item: MarkerItem
    val content: MarkerContent
}
internal class CustomMarker(override val item: MarkerItem, override val content: MarkerContent) : MarkerRun
internal class MarkerCallout(override val item: MarkerItem, override val content: MarkerContent) : MarkerRun

internal fun sceneRuns(
    items: List<SceneItem>,
    selectedId: String?,
    slots: (String) -> MarkerSlots,
): List<SceneRun> = buildList {
    var start = 0
    items.forEachIndexed { index, item ->
        if (item !is MarkerItem || item.opacity <= 0.0 || item.sizePx <= 0.0) return@forEachIndexed
        val style = slots(item.layerId)
        val selected = item.id == selectedId
        val replacement = style.replacement(item, selected)
        val callout = if (selected) style.callout else null
        if (replacement == null && callout == null) return@forEachIndexed
        // A callout alone leaves its anchor in the preceding canvas run.
        val end = if (replacement == null) index + 1 else index
        if (start < end) add(CanvasRun(start, end))
        if (replacement != null) add(CustomMarker(item, replacement))
        if (callout != null) add(MarkerCallout(item, callout))
        start = index + 1
    }
    if (start < items.size) add(CanvasRun(start, items.size))
}

private fun Modifier.fitScene(viewport: SceneViewport) = layout { measurable, constraints ->
    val width = constraints.constrainWidth(viewport.width)
    val height = constraints.constrainHeight(viewport.height)
    val child = measurable.measure(Constraints.fixed(viewport.width, viewport.height))
    val scale = minOf(width.toFloat() / viewport.width, height.toFloat() / viewport.height)
    layout(width, height) {
        child.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = (width - child.width * scale) / 2f
            translationY = (height - child.height * scale) / 2f
            scaleX = scale
            scaleY = scale
        }
    }
}

internal fun markerSize(sizePx: Double, image: SceneImage): Size {
    val unit = sizePx / maxOf(image.width, image.height)
    return Size((image.width * unit).toFloat(), (image.height * unit).toFloat())
}

private fun Modifier.placeMarker(item: MarkerItem) = layout { measurable, constraints ->
    val size = markerSize(item.sizePx, item.image)
    val child = measurable.measure(Constraints.fixed(size.width.roundToInt().coerceAtLeast(1),
        size.height.roundToInt().coerceAtLeast(1)))
    layout(constraints.maxWidth, constraints.maxHeight) {
        child.placeWithLayer(0, 0) {
            translationX = item.center.x.toFloat() - child.width * .5f
            translationY = item.center.y.toFloat() - child.height * .5f
            scaleX = size.width / child.width
            scaleY = size.height / child.height
            rotationZ = item.rotation.toFloat()
            alpha = item.opacity.toFloat()
        }
    }
}

private fun Modifier.placeCallout(item: MarkerItem) = layout { measurable, constraints ->
    val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val size = markerSize(item.sizePx, item.image)
    val angle = (item.rotation % 360.0) * PI / 180.0
    val halfHeight = (size.width * abs(sin(angle)) + size.height * abs(cos(angle))) * .5
    layout(constraints.maxWidth, constraints.maxHeight) {
        child.placeWithLayer(0, 0) {
            translationX = item.center.x.toFloat() - child.width * .5f
            translationY = (item.center.y - halfHeight - child.height).toFloat()
            alpha = item.opacity.toFloat()
        }
    }
}

internal fun sceneImages(items: List<SceneItem>, runs: List<SceneRun>): Set<SceneImage> = buildSet {
    for (run in runs) {
        if (run !is CanvasRun) continue
        for (index in run.start until run.end) {
            val item = items[index]
            if (item.opacity <= 0.0) continue
            when (item) {
                is ImageItem -> if (item.widthPx > 0 && item.heightPx > 0) add(item.image)
                is MarkerItem -> if (item.sizePx > 0.0) {
                    if (item.imageMix > 0) add(item.image)
                    if (item.imageMix < 1) item.previousImage?.let { add(it) }
                }
                is PathItem -> Unit
            }
        }
    }
}

@Composable
private fun rememberSceneBitmaps(items: List<SceneItem>, runs: List<SceneRun>): Map<SceneImage, ImageBitmap> {
    val images = mutableMapOf<SceneImage, ImageBitmap>()
    for (image in sceneImages(items, runs)) {
        images[image] = key(image) { remember(image) { image.toSceneBitmap() } }
    }
    return images
}

internal expect fun SceneImage.toSceneBitmap(): ImageBitmap

internal fun ByteArray.toArgbPixels(): IntArray = IntArray(size / 4) { index ->
    val base = index * 4
    (this[base + 3].toInt() shl 24) or ((this[base].toInt() and 255) shl 16) or
        ((this[base + 1].toInt() and 255) shl 8) or (this[base + 2].toInt() and 255)
}

private fun DrawScope.drawScenePath(item: PathItem) {
    if (item.points.size < 2) return
    val path = Path().apply {
        fillType = PathFillType.EvenOdd
        val first = item.points.first()
        moveTo(first.x.toFloat(), first.y.toFloat())
        for (i in 1 until item.points.size) {
            val point = item.points[i]
            lineTo(point.x.toFloat(), point.y.toFloat())
        }
        if (item.closed) close()
    }
    val color = Color(item.colorArgb)
    val alpha = item.opacity.toFloat()
    if (item.closed) drawPath(path, color, alpha)
    if (item.widthPx > 0.0) drawPath(path, color, alpha,
        style = Stroke(item.widthPx.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawSceneImage(item: ImageItem, images: Map<SceneImage, ImageBitmap>) {
    if (item.widthPx <= 0.0 || item.heightPx <= 0.0) return
    val bitmap = images.getValue(item.image)
    withTransform({
        translate(item.center.x.toFloat(), item.center.y.toFloat())
        rotate((item.rotation % 360.0).toFloat(), Offset.Zero)
        scale((item.widthPx / bitmap.width).toFloat(), (item.heightPx / bitmap.height).toFloat(), Offset.Zero)
    }) {
        drawImage(bitmap, Offset(-bitmap.width * .5f, -bitmap.height * .5f), item.opacity.toFloat())
    }
}

private fun DrawScope.drawSceneMarker(item: MarkerItem, images: Map<SceneImage, ImageBitmap>) {
    if (item.sizePx <= 0.0) return
    withTransform({
        translate(item.center.x.toFloat(), item.center.y.toFloat())
        rotate(item.rotation.toFloat(), Offset.Zero)
    }) {
        val previous = item.previousImage
        val alpha = item.opacity.toFloat()
        val mix = item.imageMix.toFloat()
        when {
            mix >= 1f -> drawBitmap(images.getValue(item.image), item.sizePx, alpha)
            mix <= 0f -> if (previous != null) drawBitmap(images.getValue(previous), item.sizePx, alpha)
            previous == null -> drawBitmap(images.getValue(item.image), item.sizePx, alpha * mix)
            else -> {
                // Add weighted premultiplied samples in isolation so the background never bleeds through opaque pixels.
                val half = item.sizePx.toFloat() * .5f
                drawContext.canvas.withSaveLayer(Rect(-half, -half, half, half), Paint()) {
                    drawBitmap(images.getValue(previous), item.sizePx, alpha * (1f - mix))
                    drawBitmap(images.getValue(item.image), item.sizePx, alpha * mix, BlendMode.Plus)
                }
            }
        }
    }
}

private fun DrawScope.drawBitmap(bitmap: ImageBitmap, side: Double, alpha: Float, blend: BlendMode = BlendMode.SrcOver) {
    val scale = (side / maxOf(bitmap.width, bitmap.height)).toFloat()
    withTransform({ scale(scale, scale, Offset.Zero) }) {
        drawImage(bitmap, Offset(-bitmap.width * .5f, -bitmap.height * .5f), alpha, blendMode = blend)
    }
}
