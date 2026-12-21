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

/** World-space content registered in a [SceneLayer] and projected by [MirScene.frame]. */
sealed interface SceneObject {
    /** Stable nonblank identifier, unique across all objects in the scene. */
    val id: String
    /** Fractional object opacity multiplied by the opacity of its containing layer. */
    val opacity: Double
}

/**
 * Image anchored by its center at a world-space point.
 * @property id Stable scene-wide object ID.
 * @property point Anchor in world units.
 * @property image Base artwork, also used when the chosen detail has no override.
 * @property sizePx Positive length of the image’s longest side in physical pixels.
 * @property rotation Clockwise image rotation in degrees in the projected frame.
 * @property opacity Object opacity from zero to one, before layer opacity.
 * @property clusterGroup Optional key for grouping nearby markers within this layer. Null keeps the marker separate.
 * @property detail Optional explicit artwork level passed to [ClusterLodPolicy.resolve].
 * @property images Per-level artwork overrides, indexed by the resolved level.
 */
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

/**
 * An ordered polyline or filled polygon in the world plane.
 * @property id Stable scene-wide object ID.
 * @property points World-space vertices. Open paths require two or more, closed paths three or more.
 * @property colorArgb Packed ARGB color for the outline and, for a closed path, the fill.
 * @property widthPx Positive finite stroke width in physical pixels.
 * @property closed Connects the last point to the first and enables even-odd filling.
 * @property opacity Object opacity from zero to one, before layer opacity.
 */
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

/**
 * Ordered scene content sharing visibility and opacity.
 * @property id Stable nonblank layer ID, unique within the scene.
 * @property objects Objects in back-to-front drawing order.
 * @property visible False omits the layer from the frame and picking.
 * @property opacity Layer-wide multiplier from zero to one.
 */
data class SceneLayer(
    val id: String,
    val objects: List<SceneObject>,
    val visible: Boolean = true,
    val opacity: Double = 1.0,
)

/**
 * Single-owner display scene. Replace atomically, then render snapshots in layer order.
 * @param clusterCellPx Positive finite grid-cell width in physical pixels at the current scale.
 * @param lod Policy for resolving a marker’s artwork level across successive frames.
 */
class MirScene(
    private val clusterCellPx: Double = 56.0,
    private val lod: ClusterLodPolicy = ClusterLodPolicy(),
) {
    init { require(clusterCellPx.isFinite() && clusterCellPx > 0.0) }

    private var boundaries = emptyList<IsolationBoundary>()
    private var layers = emptyList<PaintLayer>()
    private var details = emptyMap<String, ClusterLod>()

    /**
     * Replaces all layers with snapshots of [next] and its object collections. Layer IDs must be
     * unique and object IDs unique scene-wide. The prefix `@mir:group:` is reserved for generated IDs.
     * Blank or duplicate IDs and opacities outside 0..1 throw [IllegalArgumentException] before publication.
     */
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
    fun replaceLayers(layers: List<LayerNode>) = replaceLayers(layers, emptyMap())

    /**
     * Replaces [layers] atomically. Keys in [compositions] identify up to eight groups.
     * Each group receives its ancestor opacity once after flattening.
     */
    fun replaceComposedLayers(layers: List<LayerNode>, compositions: Map<String, LayerComposition>) {
        require(compositions.size <= 8)
        val snapshot = LayerSnapshot()
        snapshot.append(layers, compositions.mapValues { it.value.opacity })
        for ((i, event) in snapshot.boundaries.withIndex()) {
            snapshot.boundaries[i] = event.copy(style = compositions[event.id])
        }
        install(snapshot)
    }

    internal fun replaceLayers(layers: List<LayerNode>, isolated: Map<String, Double>) {
        val snapshot = LayerSnapshot()
        snapshot.append(layers, isolated)
        install(snapshot)
    }

    private fun install(snapshot: LayerSnapshot) {
        boundaries = snapshot.boundaries
        layers = snapshot.layers
        details = details.filterKeys { it in snapshot.itemIds }
    }

    private data class Cell(val group: String, val x: Double, val y: Double)

    /**
     * Projects layers back to front through [viewport] and updates per-marker detail history.
     * [selectedId] stays outside groups. Other markers sharing a layer, group key and grid cell
     * produce a single item at their mean screen position, with sorted member IDs.
     */
    fun frame(viewport: SceneViewport, selectedId: String? = null): SceneFrame {
        val zoom = log2(viewport.camera.pixelsPerUnit)
        val cellsPerUnit = viewport.camera.pixelsPerUnit / clusterCellPx
        val next = mutableMapOf<String, ClusterLod>()
        val offsets = if (boundaries.isEmpty()) null else IntArray(layers.size + 1)
        val items = buildList<SceneItem> {
            for ((index, layer) in layers.withIndex()) {
                offsets?.set(index, size)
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
        if (offsets == null) return SceneFrame(viewport, items)
        offsets[layers.size] = items.size
        return SceneFrame(viewport, items, boundaries.map { it.copy(index = offsets[it.index]) })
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
