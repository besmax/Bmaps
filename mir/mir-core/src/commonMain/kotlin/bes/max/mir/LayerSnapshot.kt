/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal class PaintLayer(
    val id: String,
    val opacity: Double,
    val objects: List<SceneObject> = emptyList(),
    val tile: SceneTile? = null,
)

/** Validates the complete update before the scene takes ownership of any of its contents. */
internal class LayerSnapshot {
    private val layerIds = mutableSetOf<String>()
    val itemIds = mutableSetOf<String>()
    val layers = mutableListOf<PaintLayer>()

    fun append(layer: SceneLayer) {
        validateLayer(layer.id, layer.opacity)
        objects(layer.id, if (layer.visible) layer.opacity else 0.0, layer.objects)
    }

    fun append(nodes: List<LayerNode>) {
        val pending = ArrayDeque<Pair<LayerNode, Double>>()
        for (node in nodes.asReversed()) pending.addLast(node to 1.0)
        while (pending.isNotEmpty()) {
            val (node, parentOpacity) = pending.removeLast()
            validateLayer(node.id, node.opacity)
            val alpha = if (node.visible) parentOpacity * node.opacity else 0.0
            when (node) {
                is LayerGroup -> for (child in node.children.asReversed()) pending.addLast(child to alpha)
                is MarkerLayer -> objects(node.id, alpha, node.markers)
                is PathLayer -> objects(node.id, alpha, node.paths)
                is PolygonLayer -> objects(node.id, alpha, node.polygons, close = true)
                is ImageLayer -> image(node.id, alpha, SceneTile(node.image, node.bounds))
                is RasterLayer -> raster(node, alpha)
            }
        }
    }

    private fun validateLayer(id: String, opacity: Double) {
        require(id.isNotBlank() && layerIds.add(id) && opacity in 0.0..1.0)
    }

    private fun validateItem(id: String) {
        require(id.isNotBlank() && !id.startsWith(GROUP_PREFIX) && itemIds.add(id))
    }

    private fun objects(id: String, alpha: Double, source: List<SceneObject>, close: Boolean = false) {
        val owned = source.map { item ->
            validateItem(item.id)
            require(item.opacity in 0.0..1.0)
            when (item) {
                is ScenePath -> item.copy(points = item.points.toList(), closed = close || item.closed)
                is SceneMarker -> item.copy(images = item.images.toMap())
            }
        }
        if (alpha > 0) layers.add(PaintLayer(id, alpha, owned))
    }

    private fun image(id: String, alpha: Double, tile: SceneTile) {
        validateItem(id)
        if (alpha > 0) layers.add(PaintLayer(id, alpha, tile = tile))
    }

    private fun raster(layer: RasterLayer, alpha: Double) {
        val occurrences = mutableMapOf<SceneBounds, Int>()
        val prefix = "@mir:tile:${layer.id.length}:${layer.id}:"
        for (tile in layer.tiles) {
            val bounds = tile.bounds
            val index = occurrences[bounds] ?: 0
            occurrences[bounds] = index + 1
            val (left, top, right, bottom) = bounds
            val id = "$prefix${left.toBits()}:${top.toBits()}:${right.toBits()}:${bottom.toBits()}:$index"
            image(id, alpha, tile)
        }
    }
}

internal const val GROUP_PREFIX = "@mir:group:"
