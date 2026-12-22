/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.mir.ScenePoint
import kotlin.math.*

/** Ground pixels before bearing. The visible polygon stays convex for every supported pitch. */
internal class TiltFootprint(camera: MapCameraSnapshot) {
    private val view = requireNotNull(camera.perspective)
    private val rotation = MirGestureRotation(camera.viewport.rotation)
    private val cx = view.width * .5
    private val cy = view.height * .5
    private val corners = listOf(ground(0.0, 0.0), ground(cx*2, 0.0), ground(cx*2, cy*2), ground(0.0, cy*2))
    private val left = corners.minOf { it.x }
    private val top = corners.minOf { it.y }
    private val right = corners.maxOf { it.x }
    private val bottom = corners.maxOf { it.y }

    private fun ground(x: Double, y: Double): ScenePoint {
        val p = checkNotNull(view.ground(ScenePoint(x, y)))
        return ScenePoint(cx + rotation.inverseX(p.x-cx, p.y-cy), cy + rotation.inverseY(p.x-cx, p.y-cy))
    }

    /** Test both sets of separating axes before charging a whole tile to the frame. */
    fun intersects(x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        if (x1 <= left || x0 >= right || y1 <= top || y0 >= bottom) return false
        var a = corners.last()
        for (b in corners) {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val x = if (dy > 0) x0 else x1
            val y = if (dx > 0) y1 else y0
            if (dx * (y - a.y) <= dy * (x - a.x)) return false
            a = b
        }
        return true
    }

    private class Upgrade(val index: Int, val factor: Int, val score: Double)

    /** One unit buys four child tiles. Upgrading that page to sixteen costs three more. */
    fun pages(draws: List<MirGraphicsQuad>, capacity: Int, allowTwo: Boolean, allowFour: Boolean): Map<Int, Int> {
        val upgrades = mutableListOf<Upgrade>()
        for ((index, draw) in draws.withIndex()) {
            val xy = draw.xy
            val polygon = corners.clip { it.x - xy[0] }.clip { xy[4] - it.x }
                .clip { it.y - xy[1] }.clip { xy[5] - it.y }
            if (polygon.size < 3) continue
            val screen = polygon.map { p ->
                val x = p.x - cx
                val y = p.y - cy
                checkNotNull(view.project(ScenePoint(cx + rotation.c*x - rotation.s*y, cy + rotation.s*x + rotation.c*y)))
            }
            var previous = screen.last()
            var area = 0.0
            for (p in screen) {
                area += previous.x * p.y - p.x * previous.y
                previous = p
            }
            if (area < 2.0) continue
            val near = screen.maxOf { it.y }
            val span = ground(0.0, near)
            val end = ground(cx*2, near)
            val scale = cx*2 / hypot(end.x-span.x, end.y-span.y)
            val demand = (xy[2] - xy[0]) * scale / draw.image.width
            if (allowTwo && demand > 1.0) upgrades += Upgrade(index, 2, area * min(1.0, demand - 1))
            if (allowFour && demand > 2.0 && draw.image.opaque)
                upgrades += Upgrade(index, 4, area * min(1.0, demand*.5 - 1) / 3)
        }
        val selected = linkedMapOf<Int, Int>()
        var remaining = capacity
        for (upgrade in upgrades.sortedByDescending { it.score }) {
            val cost = if (upgrade.factor == 2) 1 else if (allowTwo) 3 else 4
            if (cost > remaining) continue
            selected[upgrade.index] = upgrade.factor
            remaining -= cost
            if (remaining == 0) break
        }
        return selected
    }
}

private inline fun List<ScenePoint>.clip(distance: (ScenePoint) -> Double): List<ScenePoint> {
    var previous = lastOrNull() ?: return this
    var before = distance(previous)
    val result = ArrayList<ScenePoint>(size + 1)
    for (p in this) {
        val after = distance(p)
        if ((before < 0) != (after < 0)) {
            val t = before / (before - after)
            result += ScenePoint(previous.x + (p.x-previous.x)*t, previous.y + (p.y-previous.y)*t)
        }
        if (after >= 0) result += p
        previous = p
        before = after
    }
    return result
}
