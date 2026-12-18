/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.floor
import kotlin.math.log2

sealed interface SceneObject {
    val id: String
    val opacity: Double
}

data class SceneMarker(
    override val id: String,
    val point: ScenePoint,
    val image: SceneImage,
    val sizePx: Double,
    val rotation: Double = 0.0,
    override val opacity: Double = 1.0,
    val clusterGroup: String? = null,
    val detail: ClusterLod? = null,
    val images: Map<ClusterLod, SceneImage> = emptyMap(),
) : SceneObject {
    init { require(rotation.isFinite() && sizePx.isFinite() && sizePx > 0) }
}

data class ScenePath(
    override val id: String,
    val points: List<ScenePoint>,
    val colorArgb: Int,
    val widthPx: Double,
    val closed: Boolean = false,
    override val opacity: Double = 1.0,
) : SceneObject {
    init { require(widthPx.isFinite() && widthPx > 0 && points.size >= if (closed) 3 else 2) }
}

data class SceneLayer(
    val id: String,
    val objects: List<SceneObject>,
    val visible: Boolean = true,
    val opacity: Double = 1.0,
)

/** Single-owner display scene. Replace atomically, then render immutable snapshots in layer order. */
class MirScene(
    private val clusterCellPx: Double = 56.0,
    private val lod: ClusterLodPolicy = ClusterLodPolicy(),
) {
    init { require(clusterCellPx.isFinite() && clusterCellPx > 0.0) }

    private var layers = emptyList<PaintLayer>()
    private var details = emptyMap<String, ClusterLod>()

    fun replace(next: List<SceneLayer>) {
        val snapshot = LayerSnapshot()
        next.forEach(snapshot::append)
        install(snapshot)
    }

    /**
     * Replaces the scene atomically in depth-first paint order. Lists and marker image maps are copied.
     * Layer IDs are unique across the tree. Object IDs and image layer IDs share a separate namespace
     * with generated tile IDs. The prefix `@mir:group:` is reserved for clusters.
     * Invalid IDs, opacity or geometry throw [IllegalArgumentException] and leave the scene unchanged.
     */
    fun replaceLayers(layers: List<LayerNode>) {
        val snapshot = LayerSnapshot()
        snapshot.append(layers)
        install(snapshot)
    }

    private fun install(snapshot: LayerSnapshot) {
        layers = snapshot.layers
        details = details.filterKeys { it in snapshot.itemIds }
    }

    private data class Cell(val group: String, val x: Double, val y: Double)

    fun frame(viewport: SceneViewport, selectedId: String? = null): SceneFrame {
        val zoom = log2(viewport.camera.pixelsPerUnit)
        val cellsPerUnit = viewport.camera.pixelsPerUnit / clusterCellPx
        val next = mutableMapOf<String, ClusterLod>()
        val items = buildList<SceneItem> {
            for (layer in layers) {
                val tile = layer.tile
                if (tile != null) {
                    add(tile.project(viewport, layer.id, layer.opacity))
                    continue
                }
                val groups = mutableMapOf<Cell, MutableList<MarkerItem>>()
                val slots = mutableListOf<Pair<Int, List<MarkerItem>>>()
                for (obj in layer.objects) {
                    val alpha = layer.opacity * obj.opacity
                    if (alpha == 0.0) continue
                    when (obj) {
                        is ScenePath -> add(PathItem(obj.id, obj.points.map(viewport::project), obj.colorArgb,
                            obj.widthPx, obj.closed, alpha))
                        is SceneMarker -> {
                            val selected = selectedId == obj.id
                            val level = lod.resolve(zoom, details[obj.id], selected, override = obj.detail)
                            next[obj.id] = level
                            val center = viewport.project(obj.point)
                            val marker = MarkerItem(obj.id, center, obj.images[level] ?: obj.image,
                                obj.sizePx, obj.rotation, alpha, level, listOf(obj.id), layerId = layer.id)
                            if (selected || obj.clusterGroup == null) {
                                add(marker)
                                continue
                            }
                            val cell = Cell(obj.clusterGroup, floor(obj.point.x * cellsPerUnit), floor(obj.point.y * cellsPerUnit))
                            val members = groups.getOrPut(cell) {
                                mutableListOf<MarkerItem>().also {
                                    slots.add(size to it)
                                    add(marker)
                                }
                            }
                            members.add(marker)
                        }
                    }
                }
                for ((index, group) in slots) if (group.size > 1) set(index, group.cluster())
            }
        }
        details = next
        return SceneFrame(viewport, items)
    }

    private fun List<MarkerItem>.cluster(): MarkerItem {
        val ids = map { it.id }.sorted()
        val key = ids.joinToString("", prefix = GROUP_PREFIX) { "${it.length}:$it" }
        val center = ScenePoint(sumOf { it.center.x / size }, sumOf { it.center.y / size })
        return first().copy(id = key, members = ids, center = center)
    }
}

private fun SceneTile.project(viewport: SceneViewport, id: String, opacity: Double): ImageItem {
    val width = bounds.right - bounds.left
    val height = bounds.bottom - bounds.top
    val center = ScenePoint(bounds.left + width * .5, bounds.top + height * .5)
    val camera = viewport.camera
    return ImageItem(id, opacity, image, viewport.project(center),
        width * camera.pixelsPerUnit, height * camera.pixelsPerUnit, camera.clockwiseDegrees)
}
