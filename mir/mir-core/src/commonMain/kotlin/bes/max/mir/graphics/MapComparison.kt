/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.math.*

/** A viewport control. Retain the accepted value for hit testing until the next successful draw. */
sealed class MapComparison {
    /**
     * Vertical divider with the secondary image on the right.
     * @property x Horizontal position in physical pixels.
     */
    data class Divider(val x: Double) : MapComparison() {
        init { require(x.isFinite()) }
    }

    /**
     * Circular secondary viewport with sampling centered at the handle.
     * @property center Lens center in physical pixels.
     * @property radius Lens radius in pixels from 1 through 65535.
     * @property zoom Magnification from 1 through 16.
     */
    data class Lens(val center: ScenePoint, val radius: Double, val zoom: Double) : MapComparison() {
        init { require(radius in 1.0..65535.0 && zoom in 1.0..16.0) }
    }

    /** Tests whether [pixel] belongs to the secondary output. Geometry snaps to whole pixels. */
    fun secondary(pixel: ScenePoint): Boolean = when (this) {
        is Divider -> pixel.x >= x.roundToInt()
        is Lens -> distance(pixel) <= radius.roundToInt()
    }

    /** Returns the unscaled map position sampled at [pixel]. Test fixed controls before calling. */
    fun source(pixel: ScenePoint): ScenePoint {
        if (this !is Lens || !secondary(pixel)) return pixel
        val x = center.x.roundToInt()
        val y = center.y.roundToInt()
        val factor = (zoom*1000).roundToInt()/1000.0
        return ScenePoint(x+(pixel.x-x)/factor, y+(pixel.y-y)/factor)
    }

    /** Capture a drag starting at [pixel] within [tolerance] pixels of the line or ring. */
    fun hitHandle(pixel: ScenePoint, tolerance: Double): Boolean {
        require(tolerance.isFinite() && tolerance >= 0.0)
        return when (this) {
            is Divider -> abs(pixel.x-x.roundToInt()) <= tolerance
            is Lens -> abs(distance(pixel)-radius.roundToInt()) <= tolerance
        }
    }

    /** Moves the handle to [position] clamped to [width] by [height] pixels. Preserve grab offset upstream. */
    fun drag(position: ScenePoint, width: Int, height: Int): MapComparison {
        require(width > 0 && height > 0)
        val x = position.x.coerceIn(0.0,width.toDouble())
        val y = position.y.coerceIn(0.0,height.toDouble())
        return when (this) {
            is Divider -> Divider(x)
            is Lens -> copy(center = ScenePoint(x,y))
        }
    }
}

private fun MapComparison.Lens.distance(p: ScenePoint) =
    hypot(p.x-center.x.roundToInt(), p.y-center.y.roundToInt())

/**
 * Stages aligned [primary] and [secondary] map outputs under [control]. Include world-anchored
 * content in both inputs. [overlays] are fixed HUD elements drawn once. If staging cannot admit
 * both outputs, the returned frame contains only the primary and no handle should capture input.
 */
fun TextureSlotCache.stageComparison(
    primary: ThemeOutput, secondary: ThemeOutput, control: MapComparison, overlays: List<TexturedQuad> = emptyList(),
): ComposedFrame {
    val settings = when (control) {
        is MapComparison.Divider -> intArrayOf(-2,control.x.roundToInt(),0,0,1000)
        is MapComparison.Lens -> intArrayOf(-2,control.center.x.roundToInt(),control.center.y.roundToInt(),
            control.radius.roundToInt(),(control.zoom*1000).roundToInt())
    }
    val frame = primary.frame
    if (settings[1] !in 0..frame.width || settings[2] !in 0..frame.height) {
        require(primary.complete)
        val base = if (overlays.isEmpty()) frame else frame.copy(draws = frame.draws + overlays)
        return ComposedFrame(stageTiles(base), intArrayOf())
    }
    val result = stageTransition(primary, secondary, .5, overlays)
    val groups = result.packedGroups()
    if (groups.isEmpty()) return result
    return ComposedFrame(result.frame, groups + settings)
}
