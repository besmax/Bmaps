/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import bes.max.mir.compose.vector.vectorNameTexture

internal data class MapVectorName(val text: String, val point: MapPoint, val opacity: Float,
    val dx: Double = 0.0, val dy: Double = 0.0)

internal fun nameSizeSp(level: Double): Int = when {
    level < 8 -> 16
    level < 13 -> 15
    else -> 14
}

@Composable
internal fun projectedVectorNames(names: List<MapVectorName>, camera: MapCameraSnapshot): List<MirGraphicsQuad> {
    val measurer = rememberTextMeasurer()
    val level = camera.pyramid.levels.max + kotlin.math.log2(camera.fitScale * camera.viewport.scale)
    val size = with(LocalDensity.current) { nameSizeSp(level).sp.toPx().coerceIn(12f, 64f) }
    val cache = remember(measurer, size) { NameTextures { vectorNameTexture(measurer, it, size) } }
    val atlas = remember(cache) { NameAtlas() }
    val previous = remember(camera.generation) { mutableListOf<MapVectorName>() }
    if (names.isEmpty()) return emptyList()
    val (draws, visible) = remember(names, camera, cache) {
        val placed = mutableListOf<MapVectorName>()
        atlas.pack(vectorNameDraws(names, camera, previous, placed::add, cache::get)) to placed
    }
    SideEffect {
        previous.clear()
        previous.addAll(visible)
    }
    return draws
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

internal fun vectorNameDraws(
    names: List<MapVectorName>,
    camera: MapCameraSnapshot,
    previous: List<MapVectorName> = emptyList(),
    placed: (MapVectorName) -> Unit = {},
    texture: (String) -> MirPixels?,
): List<MirGraphicsQuad> {
    val boxes = mutableListOf<Rect>()
    val draws = mutableListOf<MirGraphicsQuad>()
    val view = Rect(0f, 0f, camera.layout.width.toFloat(), camera.layout.height.toFloat())
    val roads = mutableSetOf<String>()
    var measured = 0
    var bytes = 0
    val retained = previous.mapNotNull { old ->
        val anchor = camera.screenPosition(old.point)
        names.firstOrNull {
            it.text == old.text && (camera.screenPosition(it.point) - anchor).getDistanceSquared() <= 16f
        }
    }
    for (name in retained.asSequence() + names.asSequence()) {
        if (draws.size == 12 || measured == 32) break
        val center = camera.screenPosition(name.point)
        if (!view.contains(center) || boxes.any { it.contains(center) }) continue
        val line = name.dx != 0.0 || name.dy != 0.0
        if (line && name.text in roads) continue
        measured++
        val image = texture(name.text) ?: continue
        val xy = if (line) {
            val end = camera.screenPosition(MapPoint(name.point.x + name.dx, name.point.y + name.dy))
            val axis = end - center
            val length = axis.getDistance()
            if (!length.isFinite() || length < image.width + 8f) continue
            val reverse = if (kotlin.math.abs(axis.x) < length * 0.001f) axis.y > 0 else axis.x < 0
            val direction = axis / (if (reverse) -length else length)
            val u = direction * (image.width / 2f)
            val v = androidx.compose.ui.geometry.Offset(-direction.y, direction.x) * (image.height / 2f)
            val corners = listOf(center-u-v, center+u-v, center+u+v, center-u+v)
            FloatArray(8) { if (it % 2 == 0) corners[it/2].x else corners[it/2].y }
        } else {
            val x = center.x - image.width / 2f
            val y = center.y - image.height / 2f
            floatArrayOf(x, y, x+image.width, y, x+image.width, y+image.height, x, y+image.height)
        }
        val content = camera.pyramid.contentBounds
        if (content != null && (0..6 step 2).any { i ->
                camera.contentPoint(xy[i].toDouble(), xy[i+1].toDouble()) == null
            }) continue
        val bounds = Rect(minOf(xy[0], xy[2], xy[4], xy[6]), minOf(xy[1], xy[3], xy[5], xy[7]),
            maxOf(xy[0], xy[2], xy[4], xy[6]), maxOf(xy[1], xy[3], xy[5], xy[7])).inflate(4f)
        if (boxes.any { it.overlaps(bounds) } || bytes + image.rgba.size > 1024 * 1024) continue
        bytes += image.rgba.size
        boxes.add(bounds)
        placed(name)
        if (line) roads.add(name.text)
        draws.add(MirGraphicsQuad(image, xy, name.opacity))
    }
    return draws
}
