/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MirPresentation
import bes.max.bmaps.core.mapengine.TileKey
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsHandle
import bes.max.bmaps.core.mapengine.diagnostics.tilePixel
import bes.max.bmaps.core.mapengine.render.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.MirPixels
import bes.max.bmaps.core.mapengine.terrain.BuildingSource
import bes.max.bmaps.core.mapengine.terrain.parentWindow
import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import bes.max.mir.graphics.StandardPoi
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

internal fun <T, K : Any> trimSharedInspections(
    items: Iterable<T>, budget: Long, parent: (T) -> K?, cost: (K) -> Int, drop: (T) -> Unit,
) {
    val groups = linkedMapOf<K, MutableList<T>>()
    for (item in items) {
        val key = parent(item) ?: continue
        val group = groups.remove(key) ?: mutableListOf()
        group.add(item)
        groups[key] = group
    }
    trimInspections(groups.keys, budget, cost) { key -> groups.getValue(key).forEach(drop) }
}

internal fun inspectionImages(image: MirPixels, highlight: MirPixels?) =
    setOfNotNull(image, image.preview, highlight)

internal class VectorInspection(
    val source: VectorFeatures, val drawing: VectorDrawing, val detail: VectorDetail,
)

internal data class InspectedTile(
    val image: MirPixels, val inspection: VectorInspection,
    private val column: Long, private val row: Long,
    private val columns: Double, private val rows: Double, val opacity: Float, private val layer: String,
) {
    fun buildingSource() = BuildingSource(parentWindow(column,row,columns,rows,inspection.detail), inspection.source, layer)

    fun forEachPoi(hidden: Set<String>, zoom: Int, offer: (MapVectorPoi) -> Unit) {
        if (opacity !in 0f..1f || opacity == 0f) return
        val detail = inspection.detail
        for (feature in inspection.source.features) {
            if (feature.kind != VectorKind.POINT || feature.layer !in poiLayers) continue
            val primary = (feature.properties["class"] as? VectorValue.Text)?.value
            val subtype = (feature.properties["subclass"] as? VectorValue.Text)?.value
            val icon = sourcePoiIcon(feature.layer, primary, subtype)
            val category = mapPoiCategory(icon)
            if (category in hidden || !StandardPoi.visible(icon, zoom, includeOther = "other" !in hidden)) continue
            feature.forEachPath { start, count ->
                repeat(count) { i ->
                    val x = feature.x(start+i) * detail.factor - detail.x
                    val y = feature.y(start+i) * detail.factor - detail.y
                    if (x >= 0 && x < 1 && y >= 0 && y < 1) {
                        val point = MapPoint((column + x.toDouble()) / columns, (row + y.toDouble()) / rows)
                        offer(MapVectorPoi(category, point, opacity, feature, icon))
                    }
                }
            }
        }
    }

    private companion object {
        val poiLayers = setOf("poi", "poi_label", "mountain_peak", "aerodrome_label")
    }
}

internal class InspectionGroup(val key: TileKey, val detail: VectorDetail)

// Keep the display level for style-dependent names, but share the decode across siblings.
internal fun inspectionGroup(key: TileKey, maximum: Int): InspectionGroup {
    val factor = 1 shl (key.level - maximum).coerceIn(0,VectorDetailSource.EXTRA_LEVELS)
    return InspectionGroup(TileKey(key.level,key.column/factor,key.row/factor),
        VectorDetail(factor,(key.column%factor).toInt(),(key.row%factor).toInt()))
}

internal class InspectedSources {
    private val mutex = Mutex()
    private val entries = linkedMapOf<TileKey, VectorFeatures>()
    private val decoders by lazy { List(16) { Mutex() } }
    private var generation = 0L
    private var bytes = 0L

    suspend fun clear() = mutex.withLock {
        generation++
        entries.clear()
        bytes = 0L
    }

    suspend fun get(key: TileKey): VectorFeatures? = mutex.withLock {
        entries.remove(key)?.also { entries[key] = it }
    }

    suspend fun decode(key: TileKey, load: suspend () -> VectorFeatures?): VectorFeatures? {
        val epoch = mutex.withLock { generation }
        return decoders[key.hashCode() and 15].withLock {
            get(key) ?: load()?.also { put(key, it, epoch) }
        }
    }

    private suspend fun put(key: TileKey, value: VectorFeatures, epoch: Long) = mutex.withLock {
        if (epoch != generation) return@withLock
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        bytes -= entries.remove(key)?.estimatedBytes ?: 0
        entries[key] = value
        bytes += value.estimatedBytes
        while (bytes > 24L * 1024 * 1024 || entries.size > 24) {
            val first = entries.keys.first()
            bytes -= entries.remove(first)!!.estimatedBytes
        }
    }
}

internal class VectorHit(val feature: VectorFeature, val tile: InspectedTile?) {
    var highlight: MirPixels? = null
}

internal fun queryDisplayed(
    scene: MirPresentation, frame: MirGraphicsFrame, point: MapPoint, pois: List<PlacedVectorPoi>, previous: VectorHit?,
    graphics: MapGraphicsHandle?,
): VectorHit? {
    val pixel = scene.camera.screenPosition(point)
    for (poi in pois.asReversed()) {
        if (poi.contains(pixel.x, pixel.y) && frame.draws.any { it === poi.draw }) {
            poi.poi.feature?.let { return VectorHit(it, null) }
        }
    }
    val ground = graphics.tilePixel(pixel) ?: return null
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
        val feature = presentation.query(1L, ground.x, ground.y).firstOrNull()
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
