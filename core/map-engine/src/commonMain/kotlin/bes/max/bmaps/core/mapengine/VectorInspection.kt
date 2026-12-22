/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import bes.max.mir.VectorDrawing
import bes.max.mir.VectorFeature
import bes.max.mir.VectorFeatures
import bes.max.mir.VectorKind
import bes.max.mir.VectorPlacement
import bes.max.mir.VectorPresentation
import bes.max.mir.VectorValue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun <T> trimInspections(items: Iterable<T>, budget: Long, cost: (T) -> Int, drop: (T) -> Unit) {
    var excess = items.sumOf { cost(it).toLong() } - budget
    for (item in items) {
        if (excess <= 0) return
        excess -= cost(item)
        drop(item)
    }
}

internal fun inspectionImages(image: MirPixels, highlight: MirPixels?) =
    setOfNotNull(image, image.preview, highlight)

internal class VectorInspection(
    val source: VectorFeatures, val drawing: VectorDrawing, val detail: VectorDetail,
)

internal class InspectedTile(
    val image: MirPixels, val inspection: VectorInspection,
    private val column: Long, private val row: Long,
    private val columns: Double, private val rows: Double, val opacity: Float, private val layer: String,
) {
    fun buildingSource() = BuildingSource(parentWindow(column,row,columns,rows,inspection.detail), inspection.source, layer)

    fun appendPois(output: MutableList<MapVectorPoi>, camera: MapCameraSnapshot, hidden: Set<String>) {
        if (opacity !in 0f..1f || opacity == 0f) return
        val detail = inspection.detail
        for (feature in inspection.source.features) {
            if (output.size >= 2048) return
            if (feature.kind != VectorKind.POINT || feature.layer !in poiLayers) continue
            val tag = feature.properties["class"] ?: feature.properties["subclass"]
            val category = mapPoiCategory((tag as? VectorValue.Text)?.value ?: feature.layer)
            if (category in hidden) continue
            feature.forEachPath { start, count ->
                repeat(count) { i ->
                    val x = feature.x(start+i) * detail.factor - detail.x
                    val y = feature.y(start+i) * detail.factor - detail.y
                    if (x >= 0 && x < 1 && y >= 0 && y < 1 && output.size < 2048) {
                        val point = MapPoint((column + x.toDouble()) / columns, (row + y.toDouble()) / rows)
                        val center = camera.screenPosition(point)
                        if (center.x >= 0 && center.x < camera.layout.width &&
                            center.y >= 0 && center.y < camera.layout.height) {
                            output += MapVectorPoi(category, point, opacity, feature)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val poiLayers = setOf("poi", "poi_label", "mountain_peak", "aerodrome_label")
    }
}

// One session has one dense source, so source addresses are sufficient within this cache.
internal class InspectedSources {
    private val mutex = Mutex()
    private val entries = linkedMapOf<TileKey, VectorInspection>()
    private var bytes = 0L

    suspend fun clear() = mutex.withLock {
        entries.clear()
        bytes = 0L
    }

    suspend fun get(key: TileKey): VectorInspection? = mutex.withLock {
        entries.remove(key)?.also { entries[key] = it }
    }

    suspend fun put(key: TileKey, value: VectorInspection) = mutex.withLock {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        bytes -= entries.remove(key)?.source?.estimatedBytes ?: 0
        entries[key] = value
        bytes += value.source.estimatedBytes
        while (bytes > 24L * 1024 * 1024 || entries.size > 24) {
            val first = entries.keys.first()
            bytes -= entries.remove(first)!!.source.estimatedBytes
        }
    }
}

internal class VectorHit(val feature: VectorFeature, val tile: InspectedTile?) {
    var highlight: MirPixels? = null
}

internal fun queryDisplayed(
    scene: MirPresentation, frame: MirGraphicsFrame, point: MapPoint, pois: List<PlacedVectorPoi>, previous: VectorHit?,
): VectorHit? {
    val pixel = scene.camera.screenPosition(point)
    for (poi in pois.asReversed()) {
        if (poi.contains(pixel.x, pixel.y) && frame.draws.any { it === poi.draw }) {
            poi.poi.feature?.let { return VectorHit(it, null) }
        }
    }
    val tiles = buildMap {
        for (tile in scene.inspected) {
            val highlight = previous?.takeIf { it.tile?.image === tile.image }?.highlight
            for (image in inspectionImages(tile.image, highlight)) put(image, tile)
        }
    }
    for (draw in frame.draws.subList(frame.rasterStart, frame.rasterEnd).asReversed()) {
        val tile = tiles[draw.image] ?: continue
        val inspection = tile.inspection
        val placement = draw.vectorTransform(inspection.detail) ?: continue
        val clip = placement.clip
        val fragment = VectorPlacement(
            inspection.drawing, placement.x, placement.y, placement.rightX, placement.rightY,
            placement.bottomX, placement.bottomY, clip.left, clip.top, clip.right, clip.bottom,
            inspection.detail.factor,
        )
        val presentation = VectorPresentation()
        if (!presentation.present(1L, listOf(fragment))) continue
        val feature = presentation.query(1L, pixel.x.toDouble(), pixel.y.toDouble()).firstOrNull()
        if (feature != null && feature.kind != VectorKind.POINT) return VectorHit(feature, tile)
    }
    return null
}

@Composable
internal fun highlightedFrame(frame: MirGraphicsFrame, hit: VectorHit?): MirGraphicsFrame {
    val tile = hit?.tile ?: return frame
    if (frame.draws.none { it.image === tile.image }) return frame
    val highlighted = key(hit) {
        produceState<MirPixels?>(null, hit) {
            value = withContext(Dispatchers.Default) {
                val detail = tile.inspection.detail
                val drawing = tile.inspection.drawing.highlight(hit.feature, 0xffff7400.toInt())
                drawing.renderRgba(detail.factor, detail.x, detail.y)?.let { MirPixels(512, 512, it) }
            }
            hit.highlight = value
        }.value
    } ?: return frame
    return remember(frame, highlighted) {
        frame.copy(draws = frame.draws.map { if (it.image === tile.image) it.copy(image = highlighted) else it })
    }
}
