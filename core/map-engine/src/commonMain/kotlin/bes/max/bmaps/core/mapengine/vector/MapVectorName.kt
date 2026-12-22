/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.camera.surfaceHeight
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.camera.contentPoint
import bes.max.bmaps.core.mapengine.graphics.texture
import bes.max.mir.VectorName
import bes.max.mir.compose.vector.LabelCandidate
import bes.max.mir.compose.vector.LabelHistory
import bes.max.mir.compose.vector.VectorLabelLayout
import bes.max.mir.compose.vector.vectorNameTexture
import kotlin.time.TimeSource

internal typealias MapVectorName = LabelCandidate<MapPoint>

internal fun VectorName.projectedName(point: MapPoint, opacity: Float, columns: Double, rows: Double, source: String) =
    MapVectorName(text, point, opacity, dx / columns, dy / rows, path.map {
        MapPoint(point.x + (it.x - x) / columns, point.y + (it.y - y) / rows)
    }, "$source\u0000${layer.orEmpty()}")

internal fun nameSizeSp(level: Double): Int = when {
    level < 8 -> 16
    level < 13 -> 15
    else -> 14
}

internal fun labelFade(elapsedMillis: Long): Float = (elapsedMillis / 96f).coerceIn(0f, 1f)

/** Freeze priority during one camera pose so partial arrivals cannot choose the final labels. */
internal class NameHistory(private val night: Boolean = false, private val economy: Boolean = false) {
    private data class Source(val session: Long, val generation: Int, val night: Boolean, val economy: Boolean)
    private val history = LabelHistory<Source, Pair<MapViewport, MapWindow>, MapPoint>()

    private fun MapCameraSnapshot.source() = Source(session, generation, night, economy)

    fun anchors(next: MapCameraSnapshot) = history.anchors(next.source(), next.viewport to next.visibleWindow)

    fun present(next: MapCameraSnapshot, names: List<MapVectorName>) {
        history.present(next.source(), next.viewport to next.visibleWindow, names)
    }
}

private data class VisibleName(val name: MapVectorName, val since: Long, val count: Int)

@Composable
internal fun projectedVectorNames(
    names: List<MapVectorName>,
    camera: MapCameraSnapshot,
    obstacles: List<Rect> = emptyList(),
    options: VectorOptions = VectorOptions(),
): List<MirGraphicsQuad> {
    val measurer = rememberTextMeasurer()
    val level = camera.pyramid.levels.max + kotlin.math.log2(camera.fitScale * camera.viewport.scale)
    val size = with(LocalDensity.current) { nameSizeSp(level).sp.toPx().coerceIn(12f, 64f) }
    val cache = remember(measurer, size) { NameTextures { vectorNameTexture(measurer, it, size) } }
    val atlas = remember(cache) { NameAtlas() }
    val history = remember(options.night, options.economy) { NameHistory(options.night, options.economy) }
    val previous = remember(camera.session, camera.generation) { mutableListOf<VisibleName>() }
    val clock = remember { TimeSource.Monotonic.markNow() }
    val (draws, visible) = remember(names, camera, cache, obstacles, history) {
        val placed = mutableListOf<VisibleName>()
        val now = clock.elapsedNow().inWholeMilliseconds
        val quads = vectorNameDraws(names, camera, history.anchors(camera), obstacles = obstacles,
            accepted = { name, count ->
                val prior = previous.firstOrNull { name.matches(it.name, camera) }
                placed.add(VisibleName(name, prior?.since ?: now, count))
            }, texture = cache::get)
        atlas.pack(quads) to placed
    }
    SideEffect {
        history.present(camera, visible.map { it.name })
        previous.clear()
        previous.addAll(visible)
    }
    val latest = visible.maxOfOrNull { it.since } ?: return emptyList()
    val tick = remember(latest) { mutableLongStateOf(clock.elapsedNow().inWholeMilliseconds) }
    LaunchedEffect(latest) {
        while (tick.longValue - latest < 96) {
            withFrameNanos { tick.longValue = clock.elapsedNow().inWholeMilliseconds }
        }
    }
    val now = tick.longValue
    if (now - latest >= 96) return draws
    return buildList {
        for (entry in visible) {
            val alpha = labelFade(now - entry.since)
            repeat(entry.count) {
                val draw = draws[this.size]
                add(draw.copy(opacity = draw.opacity * alpha))
            }
        }
    }
}

internal class NameTextures(private val create: (String) -> MirPixels?) {
    private val images = linkedMapOf<String, MirPixels?>()
    private var bytes = 0

    fun get(text: String): MirPixels? {
        if (text in images) return images.remove(text).also { images[text] = it }
        val image = create(text)
        val cost = image?.rgba?.size ?: 0
        if (cost > 2 * 1024 * 1024) return null
        while (images.size >= 64 || bytes + cost > 2 * 1024 * 1024) {
            bytes -= images.remove(images.keys.first())?.rgba?.size ?: 0
        }
        images[text] = image
        bytes += cost
        return image
    }
}

private fun MapVectorName.matches(old: MapVectorName, camera: MapCameraSnapshot): Boolean =
    source == old.source && text == old.text && road == old.road &&
        (camera.screenPosition(old.point) - camera.screenPosition(point)).getDistanceSquared() <= 16f

internal fun vectorNameDraws(
    names: List<MapVectorName>,
    camera: MapCameraSnapshot,
    previous: List<MapVectorName> = emptyList(),
    placed: (MapVectorName) -> Unit = {},
    obstacles: List<Rect> = emptyList(),
    accepted: (MapVectorName, Int) -> Unit = { _, _ -> },
    texture: (String) -> MirPixels?,
): List<MirGraphicsQuad> {
    fun project(point: MapPoint): Offset {
        val pixel = camera.projection?.project(point.x, point.y, camera.surfaceHeight(point)) ?: return Offset.Unspecified
        return Offset(pixel.x.toFloat(), pixel.y.toFloat())
    }
    val layout = VectorLabelLayout(camera.layout.width, camera.layout.height, ::project,
        { camera.contentPoint(it.x.toDouble(), it.y.toDouble()) },
        axis = { name ->
            project(MapPoint(name.point.x + name.dx, name.point.y + name.dy)) - project(name.point)
        }, clip = camera.pyramid.contentBounds != null)
    return layout.place(names, previous, obstacles, { name, count ->
        placed(name)
        accepted(name, count)
    }, texture)
}
