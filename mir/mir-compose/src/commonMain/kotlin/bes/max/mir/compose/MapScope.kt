/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.Composable
import bes.max.mir.LayerGroup as CoreGroup
import bes.max.mir.LayerNode
import bes.max.mir.MarkerItem
import bes.max.mir.MarkerLayer as CoreMarkers
import bes.max.mir.MarkerLayerState
import bes.max.mir.SceneMarker

/**
 * Chooses the artwork owner for a layer. Every mode uses the displayed scene's pick mask.
 * The frame canvas draws native artwork in this host. This setting does not select a GPU backend.
 */
enum class MarkerMode {
    /** Use the frame bitmap for every marker and cluster. A selected marker can still have a callout. */
    Native,

    /** Replace each marker with the supplied Compose content, keeping its bitmap when content is absent. */
    Compose,

    /** Replace selected markers, clusters and individually opted-in markers with the supplied content. */
    Hybrid,
}

internal typealias MarkerContent = @Composable (MarkerItem) -> Unit

internal class MarkerSlots(
    val mode: MarkerMode = MarkerMode.Hybrid,
    val isCustomMarker: (MarkerItem) -> Boolean = { false },
    val selectedContent: MarkerContent? = null,
    val clusterContent: MarkerContent? = null,
    val callout: MarkerContent? = null,
    val markerContent: MarkerContent? = null,
) {
    fun replacement(item: MarkerItem, selected: Boolean): MarkerContent? {
        if (mode == MarkerMode.Native) return null
        if (selected && selectedContent != null) return selectedContent
        if (item.members.size > 1 && clusterContent != null) return clusterContent
        if (markerContent == null) return null
        return if (mode == MarkerMode.Compose || isCustomMarker(item)) markerContent else null
    }
}

internal class StateLayer(val layer: CoreMarkers, val selectedId: String?)

internal fun MarkerLayerState.captureLayer(): StateLayer =
    StateLayer(CoreMarkers(id, markers.toList(), visible, opacity), selectedId)

private typealias Captures = Map<MarkerLayerState, StateLayer>

/**
 * Declares the contents of [MirMap] from back to front. Only the map creates this scope.
 * Recomposition can repeat the declaration, so keep it free of mutations and do not retain the scope.
 * Keep node IDs unique throughout the tree and marker and path IDs unique across all layers.
 * Treat input lists and images as immutable. Use [MarkerLayerState] for edits between frames.
 */
class MapScope internal constructor() {
    private val entries = mutableListOf<(Captures) -> LayerNode>()
    private val styles = mutableMapOf<String, MarkerSlots>()
    private val defaults = MarkerSlots()
    internal val states = mutableListOf<MarkerLayerState>()

    /** Adds [node] and its descendants in place. Markers in this subtree use their frame artwork. */
    fun layer(node: LayerNode) {
        entries.add { node }
    }

    /**
     * Adds the ordered [content] under [id]. Set [visible] to false to hide the whole subtree.
     * [opacity] multiplies child alpha and must be in 0..1. Both settings default to full visibility.
     */
    fun LayerGroup(id: String, visible: Boolean = true, opacity: Double = 1.0, content: MapScope.() -> Unit) {
        val group = MapScope().apply(content)
        states.addAll(group.states)
        styles.putAll(group.styles)
        entries.add { captures -> CoreGroup(id, group.nodes(captures), visible, opacity) }
    }

    /**
     * Adds [markers] in list order under [id]. [visible] defaults to true and [opacity] to 1 in 0..1.
     * [mode] defaults to [MarkerMode.Hybrid]. In that mode [isCustomMarker] opts individual markers
     * into [markerContent]. [selectedContent] takes priority over [clusterContent] for a selected ID.
     * A missing replacement keeps the regular marker. [callout] appears above the selected anchor.
     * All slots are local to this layer. See [MirMap] for sizing and picking.
     */
    fun MarkerLayer(
        id: String,
        markers: List<SceneMarker>,
        visible: Boolean = true,
        opacity: Double = 1.0,
        mode: MarkerMode = MarkerMode.Hybrid,
        isCustomMarker: (MarkerItem) -> Boolean = { false },
        selectedContent: (@Composable (MarkerItem) -> Unit)? = null,
        clusterContent: (@Composable (MarkerItem) -> Unit)? = null,
        callout: (@Composable (MarkerItem) -> Unit)? = null,
        markerContent: (@Composable (MarkerItem) -> Unit)? = null,
    ) {
        layer(CoreMarkers(id, markers, visible, opacity))
        styles[id] = MarkerSlots(mode, isCustomMarker, selectedContent, clusterContent, callout, markerContent)
    }

    /**
     * Observes the caller-owned [state] until this declaration leaves composition. Commit edits
     * on the UI thread, outside the declaration. Each observed revision supplies a fresh snapshot.
     * Its ID, visibility, opacity and selection come from [state]. Explicit map selection wins.
     * [mode], [isCustomMarker], [selectedContent], [clusterContent], [callout] and [markerContent]
     * follow the same rules as for a fixed marker list.
     */
    fun MarkerLayer(
        state: MarkerLayerState,
        mode: MarkerMode = MarkerMode.Hybrid,
        isCustomMarker: (MarkerItem) -> Boolean = { false },
        selectedContent: (@Composable (MarkerItem) -> Unit)? = null,
        clusterContent: (@Composable (MarkerItem) -> Unit)? = null,
        callout: (@Composable (MarkerItem) -> Unit)? = null,
        markerContent: (@Composable (MarkerItem) -> Unit)? = null,
    ) {
        states.add(state)
        entries.add { it.getValue(state).layer }
        styles[state.id] = MarkerSlots(mode, isCustomMarker, selectedContent, clusterContent, callout, markerContent)
    }

    internal fun slots(layerId: String): MarkerSlots = styles[layerId] ?: defaults

    private fun nodes(captures: Captures): List<LayerNode> = entries.map { it(captures) }

    internal fun resolve(captures: Captures, selectedId: String?): MapModel {
        val layers = nodes(captures)
        if (selectedId != null || captures.isEmpty()) return MapModel(layers, selectedId)
        val selections = captures.values.associate { it.layer.id to it.selectedId }
        return MapModel(layers, layers.topSelection(selections))
    }
}

private fun List<LayerNode>.topSelection(selections: Map<String, String?>): String? {
    for (node in asReversed()) {
        if (!node.visible || node.opacity == 0.0) continue
        val id = if (node is CoreGroup) node.children.topSelection(selections) else selections[node.id]
        if (id != null) return id
    }
    return null
}
