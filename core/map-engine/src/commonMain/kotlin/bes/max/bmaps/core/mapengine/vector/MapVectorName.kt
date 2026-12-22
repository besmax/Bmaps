/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.diagnostics.texture
import bes.max.bmaps.core.mapengine.render.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.render.MirPixels
import bes.max.bmaps.core.mapengine.render.contentPoint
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
import bes.max.mir.VectorName
import bes.max.mir.compose.vector.curvedVectorName
import bes.max.mir.compose.vector.vectorNameTexture
import kotlin.time.TimeSource

internal data class MapVectorName(
    val text: String,
    val point: MapPoint,
    val opacity: Float,
    val dx: Double = 0.0,
    val dy: Double = 0.0,
    val path: List<MapPoint> = emptyList(),
    val source: String = "",
    val priority: Int = if (path.isEmpty() && dx == 0.0 && dy == 0.0) 2 else 1,
) {
    val road get() = path.isNotEmpty() || dx != 0.0 || dy != 0.0
}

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
internal class NameHistory {
    private var camera: MapCameraSnapshot? = null
    private var prior = emptyList<MapVectorName>()
    private var visible = emptyList<MapVectorName>()

    fun anchors(next: MapCameraSnapshot): List<MapVectorName> {
        val old = camera ?: return emptyList()
        if (old.session != next.session || old.generation != next.generation ||
            old.vectorNight != next.vectorNight || old.vectorEconomy != next.vectorEconomy) return emptyList()
        return if (old.viewport == next.viewport && old.visibleWindow == next.visibleWindow) prior else visible
    }

    fun present(next: MapCameraSnapshot, names: List<MapVectorName>) {
        prior = anchors(next)
        camera = next
        visible = names
    }
}

private data class VisibleName(val name: MapVectorName, val since: Long, val count: Int)

@Composable
internal fun projectedVectorNames(
    names: List<MapVectorName>,
    camera: MapCameraSnapshot,
    obstacles: List<Rect> = emptyList(),
): List<MirGraphicsQuad> {
    val measurer = rememberTextMeasurer()
    val level = camera.pyramid.levels.max + kotlin.math.log2(camera.fitScale * camera.viewport.scale)
    val size = with(LocalDensity.current) { nameSizeSp(level).sp.toPx().coerceIn(12f, 64f) }
    val cache = remember(measurer, size) { NameTextures { vectorNameTexture(measurer, it, size) } }
    val atlas = remember(cache) { NameAtlas() }
    val history = remember { NameHistory() }
    val previous = remember(camera.session, camera.generation) { mutableListOf<VisibleName>() }
    val clock = remember { TimeSource.Monotonic.markNow() }
    val (draws, visible) = remember(names, camera, cache, obstacles) {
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

private fun MapVectorName.containsAnchor(anchor: Offset, camera: MapCameraSnapshot): Boolean {
    var start = camera.screenPosition(path.first())
    for (index in 1 until path.size) {
        val end = camera.screenPosition(path[index])
        val segment = end - start
        val lengthSquared = segment.getDistanceSquared()
        if (lengthSquared > .0001f) {
            val delta = anchor - start
            val t = ((delta.x * segment.x + delta.y * segment.y) / lengthSquared).coerceIn(0f, 1f)
            if ((anchor - (start + segment * t)).getDistanceSquared() <= 16f) return true
        }
        start = end
    }
    return false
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
    val boxes = obstacles.toMutableList()
    val draws = mutableListOf<MirGraphicsQuad>()
    val view = Rect(0f, 0f, camera.layout.width.toFloat(), camera.layout.height.toFloat())
    val roads = mutableSetOf<String>()
    var measured = 0
    var bytes = 0
    var count = 0
    val candidates = connectedNames(names, camera).map { name ->
        val old = previous.firstOrNull {
            if (name.path.isEmpty()) name.matches(it, camera)
            else it.road && it.text == name.text && it.source == name.source &&
                name.containsAnchor(camera.screenPosition(it.point), camera)
        }
        name to old
    }.sortedWith(compareByDescending<Pair<MapVectorName, MapVectorName?>> { it.first.priority }
        .thenByDescending { it.second != null }.thenByDescending { it.first.opacity })
    for ((name, old) in candidates) {
        if (count == 12 || measured == 32) break
        if (name.road && name.text in roads) continue
        val center = camera.screenPosition(name.point)
        if (name.path.isEmpty() && (!view.contains(center) || boxes.any { it.contains(center) })) continue
        val projected = name.path.map(camera::screenPosition)
        if (projected.isNotEmpty() && (projected.all { it.x < view.left } || projected.all { it.x >= view.right } ||
            projected.all { it.y < view.top } || projected.all { it.y >= view.bottom })) continue
        measured++
        val image = texture(name.text) ?: continue
        if (bytes + image.rgba.size > 1024 * 1024) continue
        val visible: MapVectorName
        val strips: List<MirGraphicsQuad>
        if (name.road) {
            val path = if (projected.isNotEmpty()) projected else {
                val axis = camera.screenPosition(MapPoint(name.point.x + name.dx, name.point.y + name.dy)) - center
                listOf(center - axis/2f, center + axis/2f)
            }
            val run = curvedVectorName(image, path, old?.let { camera.screenPosition(it.point) }, name.opacity) ?: continue
            if (!view.contains(run.center)) continue
            val point = camera.contentPoint(run.center.x.toDouble(), run.center.y.toDouble()) ?: continue
            visible = name.copy(point = point)
            strips = run.draws
        } else {
            visible = name
            val x = center.x - image.width / 2f
            val y = center.y - image.height / 2f
            val xy = floatArrayOf(x, y, x+image.width, y, x+image.width, y+image.height, x, y+image.height)
            strips = listOf(MirGraphicsQuad(image, xy, name.opacity))
        }
        val bounds = strips.map { it.bounds() }
        if (bounds.any { box -> boxes.any { it.overlaps(box) } }) continue
        if (camera.pyramid.contentBounds != null && strips.any { draw ->
                (0..6 step 2).any { camera.contentPoint(draw.xy[it].toDouble(), draw.xy[it+1].toDouble()) == null }
            }) continue
        count++
        bytes += image.rgba.size
        boxes.addAll(bounds)
        placed(visible)
        accepted(visible, strips.size)
        if (name.road) roads.add(name.text)
        draws.addAll(strips)
    }
    return draws
}

private fun MirGraphicsQuad.bounds() = Rect(
    minOf(xy[0], xy[2], xy[4], xy[6]), minOf(xy[1], xy[3], xy[5], xy[7]),
    maxOf(xy[0], xy[2], xy[4], xy[6]), maxOf(xy[1], xy[3], xy[5], xy[7]),
).inflate(4f)
