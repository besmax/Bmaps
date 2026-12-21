/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TilePyramid
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.coroutines.flow.MutableStateFlow

/** Holds one normalized pose whose scale is relative to the reference layout's fit. */
internal class MirLabCamera(
    pyramid: TilePyramid,
    referenceLayout: IntSize,
    initialViewport: MapViewport = MapViewport(),
    private val minScale: Double = 1.0,
    private val maxScale: Double = 64.0,
) {
    enum class Pane { Primary, Secondary }

    data class Command(val pane: Pane, val revision: Long, val viewport: MapViewport)

    init {
        require(referenceLayout.width > 0 && referenceLayout.height > 0)
        require(minScale.isFinite() && minScale > 0.0 && maxScale.isFinite() && maxScale >= minScale)
        require(initialViewport.isValid())
    }

    private val sourceLevelSpan = pyramid.levels.max - pyramid.levels.min
    private val finestTileSize = pyramid.tileSize * 2.0.pow(sourceLevelSpan)
    private val worldWidth = pyramid.columns * finestTileSize
    private val worldHeight = pyramid.rows * finestTileSize
    private val referenceFit = fit(referenceLayout)
    private val referenceWidth = worldWidth * referenceFit
    private val referenceHeight = worldHeight * referenceFit
    private val initial = initialViewport.copy(scale = initialViewport.scale.coerceIn(minScale, maxScale))
    private val state = MutableStateFlow(State(initial))

    val viewport: MapViewport get() = state.value.viewport

    /** Registers the pane's measured physical size and its renderer's fit-relative limits. */
    fun setPane(pane: Pane, layout: IntSize, minScale: Double = 1.0, maxScale: Double? = null): List<Command> {
        if (layout.width <= 0 || layout.height <= 0 || !minScale.isFinite() || minScale <= 0.0 ||
            (maxScale != null && (!maxScale.isFinite() || maxScale < minScale))) return emptyList()
        val fitRatio = fit(layout) / referenceFit
        val placement = Placement(layout, fitRatio, minScale, maxScale)
        return change { it.copy(panes = it.panes + (pane to placement)) }
    }

    fun removePane(pane: Pane): List<Command> = change { it.copy(panes = it.panes - pane) }

    fun viewportFor(pane: Pane): MapViewport? {
        val current = state.value
        return current.panes[pane]?.let { paneViewport(current.viewport, it) }
    }

    fun terrainWindow(): MapWindow {
        val pose = viewport
        val radius = minOf(referenceWidth, referenceHeight) * .48
        val a = offsetCenter(pose, -radius, -radius)
        val b = offsetCenter(pose, radius, radius)
        return MapWindow(a.x, a.y, b.x, b.y)
    }

    fun project(pane: Pane, point: MapPoint): Offset? {
        val current = state.value
        val placement = current.panes[pane] ?: return null
        if (!point.isValid) return null
        val pose = current.viewport
        val x = ((point.x - pose.center.x) * referenceWidth * pose.scale + placement.layout.width / 2.0).toFloat()
        val y = ((point.y - pose.center.y) * referenceHeight * pose.scale + placement.layout.height / 2.0).toFloat()
        return Offset(x, y).takeIf { it.isFinite }
    }

    fun setPose(viewport: MapViewport): List<Command> {
        if (!viewport.isValid()) return emptyList()
        return change { it.copy(viewport = viewport) }
    }

    fun reset(): List<Command> = setPose(initial)

    fun zoom(factor: Double): List<Command> {
        if (!factor.isFinite() || factor <= 0.0 || factor == 1.0) return emptyList()
        return change { it.copy(viewport = it.viewport.copy(scale = it.viewport.scale * factor)) }
    }

    /** Positive deltas move the camera east and south, in physical pixels. */
    fun scroll(pane: Pane, delta: Offset): List<Command> {
        if (!delta.isFinite || delta == Offset.Zero) return emptyList()
        return change { current ->
            if (pane !in current.panes) return@change null
            val pose = current.viewport
            current.copy(viewport = pose.copy(center = offsetCenter(pose, delta.x.toDouble(), delta.y.toDouble())))
        }
    }

    /** A pinch fixes the world point under the previous centroid to the current centroid where bounds allow. */
    fun gesture(pane: Pane, previous: Offset, current: Offset, zoom: Float = 1f): List<Command> {
        if (!previous.isFinite || !current.isFinite || !zoom.isFinite() || zoom <= 0f ||
            (zoom == 1f && previous == current)) return emptyList()
        return change { state ->
            val layout = state.panes[pane]?.layout ?: return@change null
            val start = state.viewport
            val scale = (start.scale * zoom).coerceIn(scaleBounds(state.panes))
            if (scale == start.scale) {
                val center = offsetCenter(start, previous.x.toDouble() - current.x, previous.y.toDouble() - current.y)
                return@change state.copy(viewport = start.copy(center = center))
            }
            val halfX = layout.width / 2.0
            val halfY = layout.height / 2.0
            val focal = offsetCenter(start, previous.x - halfX, previous.y - halfY)
            val target = MapViewport(focal, scale)
            state.copy(viewport = target.copy(center = offsetCenter(target, halfX - current.x, halfY - current.y)))
        }
    }

    fun replay(from: MapViewport, to: MapViewport, fraction: Double): List<Command> {
        if (!from.isValid() || !to.isValid() || !fraction.isFinite()) return emptyList()
        if (fraction <= 0.0) return setPose(from)
        if (fraction >= 1.0) return setPose(to)
        return setPose(MapViewport(
            MapPoint(
                from.center.x + (to.center.x - from.center.x) * fraction,
                from.center.y + (to.center.y - from.center.y) * fraction,
            ),
            exp(ln(from.scale) + (ln(to.scale) - ln(from.scale)) * fraction),
        ))
    }

    /** Scene zoom is measured above the pyramid's bottom source level. */
    fun replay(pose: MirLabPose): List<Command> {
        if (!pose.center.isValid || !pose.zoom.isFinite()) return emptyList()
        val scale = 2.0.pow(pose.zoom - sourceLevelSpan) / referenceFit
        return change { it.copy(viewport = MapViewport(pose.center, scale)) }
    }

    fun isCurrent(command: Command): Boolean {
        val current = state.value
        return command.revision == current.revision && command.pane in current.awaiting
    }

    /** Acknowledgments retire completed commands without changing the shared pose. */
    fun acknowledge(pane: Pane, revision: Long): Boolean {
        while (true) {
            val current = state.value
            if (revision != current.revision || pane !in current.awaiting) return false
            if (state.compareAndSet(current, current.copy(awaiting = current.awaiting - pane))) return true
        }
    }

    private fun change(transform: (State) -> State?): List<Command> {
        while (true) {
            val current = state.value
            val candidate = transform(current) ?: return emptyList()
            val pose = constrained(candidate.viewport, candidate.panes) ?: return emptyList()
            if (pose == current.viewport && candidate.panes == current.panes) return emptyList()
            val next = State(pose, candidate.panes, current.revision + 1, candidate.panes.keys)
            if (state.compareAndSet(current, next)) {
                return next.panes.map { (pane, placement) -> Command(pane, next.revision, paneViewport(pose, placement)) }
            }
        }
    }

    private fun constrained(pose: MapViewport, panes: Map<Pane, Placement>): MapViewport? {
        val limits = scaleBounds(panes)
        if (limits.isEmpty() || pose.center.x.isNaN() || pose.center.y.isNaN()) return null
        val scale = pose.scale.coerceIn(limits)
        var marginX = 0.0
        var marginY = 0.0
        for (pane in panes.values) {
            marginX = maxOf(marginX, centerMargin(pane.layout.width / (referenceWidth * scale)))
            marginY = maxOf(marginY, centerMargin(pane.layout.height / (referenceHeight * scale)))
        }
        return MapViewport(MapPoint(
            pose.center.x.coerceIn(marginX, 1.0 - marginX),
            pose.center.y.coerceIn(marginY, 1.0 - marginY),
        ), scale)
    }

    private fun scaleBounds(panes: Map<Pane, Placement>): ClosedFloatingPointRange<Double> {
        var lower = minScale
        var upper = maxScale
        for (pane in panes.values) {
            lower = maxOf(lower, pane.minScale * pane.fitRatio)
            pane.maxScale?.let { upper = minOf(upper, it * pane.fitRatio) }
        }
        return lower..upper
    }

    private fun fit(layout: IntSize): Double = minOf(layout.width / worldWidth, layout.height / worldHeight)

    private fun paneViewport(pose: MapViewport, pane: Placement) =
        pose.copy(scale = (pose.scale / pane.fitRatio).coerceIn(pane.minScale, pane.maxScale ?: Double.MAX_VALUE))

    private fun offsetCenter(pose: MapViewport, dx: Double, dy: Double) = MapPoint(
        pose.center.x + dx / (referenceWidth * pose.scale),
        pose.center.y + dy / (referenceHeight * pose.scale),
    )

    private data class Placement(val layout: IntSize, val fitRatio: Double, val minScale: Double, val maxScale: Double?)

    private data class State(
        val viewport: MapViewport,
        val panes: Map<Pane, Placement> = emptyMap(),
        val revision: Long = 0,
        val awaiting: Set<Pane> = emptySet(),
    )
}

// The smaller extent slides inside the larger one on each unrotated axis.
private fun centerMargin(span: Double): Double = minOf(span / 2.0, 1.0 - span / 2.0).coerceAtLeast(0.0)

private fun MapViewport.isValid(): Boolean = center.isValid && scale.isFinite() && scale > 0.0
