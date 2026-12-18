/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import bes.max.mir.LayerNode
import bes.max.mir.MarkerItem
import bes.max.mir.MarkerLayerState
import bes.max.mir.MirScene
import bes.max.mir.SceneFrame
import bes.max.mir.SceneViewport

/**
 * Fits [viewport] uniformly inside [modifier] and draws [layers] from back to front.
 * Supply a new immutable list for edits. The host retains its own [MirScene] for detail hysteresis.
 * Invalid layers, duplicate IDs and invalid opacity cause an [IllegalArgumentException].
 *
 * [selectedId] keeps a marker out of clusters. [onPick] receives the frontmost ID or null on
 * an empty tap. Omit it to disable tap handling. The caller owns camera and selection changes.
 *
 * [mode] defaults to [MarkerMode.Hybrid]. [selectedContent] and [clusterContent] replace
 * the selected marker and cluster artwork respectively. [markerContent] replaces the rest in
 * Compose mode or where [isCustomMarker] returns true in hybrid mode. Absent slots keep
 * the bitmap. Native mode retains all bitmaps. Inspect [MarkerItem.layerId] to identify a layer.
 *
 * Replacements inherit the image bounds, rotation and opacity in viewport pixels. [callout]
 * is upright, measured within the viewport and centered above the selected marker at its depth.
 * Slots are visual. Leave tap handling to [onPick] to use the frame's original image masks.
 */
@Composable
fun MirMap(
    viewport: SceneViewport,
    layers: List<LayerNode>,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
    onPick: ((String?) -> Unit)? = null,
    mode: MarkerMode = MarkerMode.Hybrid,
    isCustomMarker: (MarkerItem) -> Boolean = { false },
    selectedContent: (@Composable (MarkerItem) -> Unit)? = null,
    clusterContent: (@Composable (MarkerItem) -> Unit)? = null,
    callout: (@Composable (MarkerItem) -> Unit)? = null,
    markerContent: (@Composable (MarkerItem) -> Unit)? = null,
) {
    val slots = MarkerSlots(mode, isCustomMarker, selectedContent, clusterContent, callout, markerContent)
    MapContent(viewport, MapModel(layers, selectedId), modifier, onPick) { slots }
}

/**
 * Declares ordered layers and their own marker slots in [content]. The host uniformly fits
 * [viewport] to [modifier]. The caller owns the viewport, marker states and selection.
 * [onPick] receives the topmost object ID or null on empty taps. By default taps are ignored.
 *
 * The map has one selected ID. A non-null [selectedId] overrides layer state, otherwise the
 * last visible state layer with a selection supplies it. Hidden groups retain their state.
 * Removed layers stop collecting revisions. Invalid layers throw [IllegalArgumentException].
 * Slot placement and picking follow the list overload of [MirMap].
 */
@Composable
fun MirMap(
    viewport: SceneViewport,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
    onPick: ((String?) -> Unit)? = null,
    content: MapScope.() -> Unit,
) {
    val scope = MapScope().apply(content)
    MapContent(viewport, scope.observeLayers(selectedId), modifier, onPick, scope::slots)
}

@Composable
internal fun MapScope.observeLayers(selectedId: String?): MapModel {
    val captures = mutableMapOf<MarkerLayerState, StateLayer>()
    for (state in states) {
        captures[state] = key(state) {
            val revision by state.revisions.collectAsState()
            remember(state, revision) { state.captureLayer() }
        }
    }
    return resolve(captures, selectedId)
}

internal class MapModel(val layers: List<LayerNode>, val selectedId: String?) {
    fun frame(viewport: SceneViewport, projection: MapProjection = MapProjection()): SceneFrame =
        projection.frame(layers, viewport, selectedId)
}

internal class MapProjection {
    private val scene = MirScene()
    private var previous: List<LayerNode>? = null

    fun frame(layers: List<LayerNode>, viewport: SceneViewport, selectedId: String?): SceneFrame {
        if (previous != layers) {
            scene.replaceLayers(layers)
            previous = layers
        }
        return scene.frame(viewport, selectedId)
    }
}

@Composable
private fun MapContent(
    viewport: SceneViewport,
    model: MapModel,
    modifier: Modifier,
    onPick: ((String?) -> Unit)?,
    slots: (String) -> MarkerSlots,
) {
    val projection = remember { MapProjection() }
    val frame = remember(model.layers, viewport, model.selectedId) { model.frame(viewport, projection) }
    SceneCanvas(frame, modifier, onPick, sceneRuns(frame.items, model.selectedId, slots))
}
