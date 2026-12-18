/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.exp

/**
 * Advances one center axis by [delta] in world units. Motion past [min] or [max] meets
 * increasing resistance up to [limit] world units. Reverse motion is immediate.
 * Use zero for a hard edge. Supply the previously displayed [origin] on each update.
 */
fun elasticAxis(origin: Double, delta: Double, min: Double, max: Double, limit: Double): Double {
    require(origin.isFinite() && delta.isFinite() && min.isFinite() && max.isFinite() && min <= max)
    require(limit.isFinite() && limit >= 0.0)
    val next = origin + delta
    if (limit == 0.0 || next in min..max) return next.coerceIn(min, max)
    val edge = if (next < min) min else max
    val direction = if (next < min) -1.0 else 1.0
    val distance = (next - edge) * direction
    val previous = ((origin - edge) * direction).coerceAtLeast(0.0)
    if (distance <= previous) return edge + direction * minOf(distance, limit)
    val remaining = (limit - previous).coerceAtLeast(0.0)
    return edge + direction * (limit - remaining * exp(-.5 * (distance - previous) / limit))
}

/** Clamps the camera center to this closed rectangle at any scale and orientation. */
fun SceneBounds.centerInside(camera: Camera): Camera = camera.copy(
    centerX = camera.centerX.coerceIn(left, right),
    centerY = camera.centerY.coerceIn(top, bottom),
)
