/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** A node in a back-to-front scene tree. IDs must be unique across all nodes, including hidden ones. */
sealed interface LayerNode {
    /** Stable, nonblank layer identity. */
    val id: String

    /** Hiding a node hides its entire subtree from drawing and picking. */
    val visible: Boolean

    /** Multiplier in [0, 1], combined with ancestor and object opacity. */
    val opacity: Double
}

/** Paints [children] in list order at the group's position in its parent. */
data class LayerGroup(
    override val id: String,
    val children: List<LayerNode>,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode

/** A collection of pins. Clustering and marker customization are scoped to this layer. */
data class MarkerLayer(
    override val id: String,
    val markers: List<SceneMarker>,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode

/** Ordered paths that preserve each path's own closure setting. */
data class PathLayer(
    override val id: String,
    val paths: List<ScenePath>,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode

/** Filled polygons. Each path is closed automatically and requires at least three points. */
data class PolygonLayer(
    override val id: String,
    val polygons: List<ScenePath>,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode

/** A finite, positive-area rectangle in world coordinates with the y-axis pointing down. */
data class SceneBounds(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    init {
        require(left < right && top < bottom && (right - left).isFinite() && (bottom - top).isFinite())
    }
}

/** A nonpickable image stretched to [bounds]. Its layer ID also identifies its frame item. */
data class ImageLayer(
    override val id: String,
    val image: SceneImage,
    val bounds: SceneBounds,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode

/** A decoded raster tile and its world-space extent. */
data class SceneTile(val image: SceneImage, val bounds: SceneBounds)

/**
 * Paints nonpickable [tiles] in list order. Item identity follows the layer ID and world bounds.
 * Tiles sharing identical bounds are distinguished by their occurrence within those bounds.
 */
data class RasterLayer(
    override val id: String,
    val tiles: List<SceneTile>,
    override val visible: Boolean = true,
    override val opacity: Double = 1.0,
) : LayerNode
