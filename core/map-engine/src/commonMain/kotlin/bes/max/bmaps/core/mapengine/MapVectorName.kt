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

internal data class MapVectorName(val text: String, val point: MapPoint, val opacity: Float)

@Composable
internal fun projectedVectorNames(names: List<MapVectorName>, camera: MapCameraSnapshot): List<MirGraphicsQuad> {
    val measurer = rememberTextMeasurer()
    val size = with(LocalDensity.current) { 14.sp.toPx().coerceIn(12f, 64f) }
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
        measured++
        val image = texture(name.text) ?: continue
        val x = center.x - image.width / 2f
        val y = center.y - image.height / 2f
        val right = x + image.width
        val bottom = y + image.height
        val bounds = Rect(x, y, right, bottom).inflate(4f)
        if (boxes.any { it.overlaps(bounds) } || bytes + image.rgba.size > 1024 * 1024) continue
        bytes += image.rgba.size
        boxes.add(bounds)
        placed(name)
        val xy = floatArrayOf(x, y, right, y, right, bottom, x, bottom)
        draws.add(MirGraphicsQuad(image, xy, name.opacity))
    }
    return draws
}
